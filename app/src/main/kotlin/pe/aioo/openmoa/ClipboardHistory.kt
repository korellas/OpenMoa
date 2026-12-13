package pe.aioo.openmoa

import android.app.KeyguardManager
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

class ClipboardHistory(context: Context) {
    private val app = context.applicationContext
    private val store = app.getSharedPreferences("clipboard_history", Context.MODE_PRIVATE)
    private val keyguard = app.getSystemService(KeyguardManager::class.java)
    val manager: ClipboardManager = app.getSystemService(ClipboardManager::class.java)
    private val folder = File(app.cacheDir, "clipboard-images")
    private val pinnedImages = File(app.filesDir, "pinned-clipboard-images")
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Long? = null

    var enabled: Boolean
        get() = store.getBoolean("enabled", false)
        set(on) { store.edit().putBoolean("enabled", on).apply() }

    data class Clip(val time: Long, val text: String? = null, val image: Uri? = null, val mime: String? = null, val pinned: Boolean = false)

    fun current(textOnly: Boolean = false): Clip? {
        if (keyguard.isDeviceLocked) return null
        return try {
            val data = manager.primaryClip ?: return null
            if (data.itemCount == 0 || data.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true) return null
            val item = data.getItemAt(0)
            val time = data.description.timestamp
            if (textOnly) {
                if (item.uri != null || !data.description.hasMimeType("text/*")) return null
                return item.text?.takeIf { it.length in 1..16384 }?.toString()?.takeIf { it.isNotBlank() }
                    ?.let { Clip(time, text = it) }
            }
            val uri = item.uri?.takeIf { it.scheme == "content" }
            if (uri != null) {
                val mime = (0 until data.description.mimeTypeCount).map(data.description::getMimeType)
                    .firstOrNull { it.startsWith("image/") && '*' !in it }
                    ?: runCatching { app.contentResolver.getType(uri) }.getOrNull()
                if (mime?.startsWith("image/") == true) return Clip(time, image=uri, mime=mime)
            }
            val html = item.htmlText
            val text = item.text?.toString()?.takeIf { it.isNotBlank() && it != "\uFFFC" }
                ?: html ?: item.uri?.takeIf { it.scheme in listOf("http", "https") }?.toString()
            text?.let { Clip(time, text = it) }
        } catch (_: SecurityException) { null }
    }

    private fun imageFile(name: String): File =
        File(pinnedImages, name).takeIf { it.exists() } ?: File(folder, name)

    private fun entries(): List<JSONObject> {
        val array = JSONArray(store.getString("items","[]"))
        val all = (0 until array.length()).map(array::getJSONObject)
        val available = all.filter { !it.has("file") || imageFile(it.getString("file")).exists() }
        if (available.size != all.size ||
            (available.size > MAX_ITEMS && available.any { !it.optBoolean("pinned") })) {
            return save(available, all)
        }
        return available
    }

    private fun save(items: List<JSONObject>, old: List<JSONObject>): List<JSONObject> {
        val (pins, recent) = items.sortedByDescending { it.getLong("time") }.partition { it.optBoolean("pinned") }
        val retained = pins + recent.take((MAX_ITEMS - pins.size).coerceAtLeast(0))
        store.edit().putString("items",JSONArray(retained).toString()).apply()
        val keep = retained.map { it.optString("file") }.toSet()
        for (entry in (old + items).distinct()) if (entry.has("file") && entry.getString("file") !in keep) {
            File(folder,entry.getString("file")).delete()
            File(pinnedImages,entry.getString("file")).delete()
        }
        return retained
    }

    fun list(): List<Clip> = entries().map { entry ->
        val time = entry.getLong("time")
        if (entry.has("file")) Clip(time, image=FileProvider.getUriForFile(app,app.packageName+".clips",imageFile(entry.getString("file"))),
            mime=entry.getString("mime"), pinned=entry.optBoolean("pinned"))
        else Clip(time,text=entry.getString("text"), pinned=entry.optBoolean("pinned"))
    }

    fun setPinned(time: Long, pinned: Boolean, done: (Boolean) -> Unit) {
        fun update(copy: File? = null) {
            val items = entries()
            val entry = items.firstOrNull { it.getLong("time") == time }
            if (entry == null || (copy != null && !copy.renameTo(File(pinnedImages, entry.getString("file"))))) {
                copy?.delete()
                done(false)
                return
            }
            entry.put("pinned", pinned)
            save(items, items)
            done(true)
        }
        val entry = entries().firstOrNull { it.getLong("time") == time } ?: return done(false)
        val name = entry.optString("file")
        if (!pinned || name.isEmpty() || File(pinnedImages, name).exists()) return update()
        io.execute {
            var copy: File? = null
            val ok = runCatching {
                pinnedImages.mkdirs()
                val temp = File.createTempFile("pin-", ".tmp", pinnedImages)
                copy = temp
                File(folder, name).copyTo(temp, overwrite = true)
            }.isSuccess
            handler.post {
                if (ok) update(copy) else {
                    copy?.delete()
                    done(false)
                }
            }
        }
    }

    fun capture(allow: Boolean, onImageSaved: () -> Unit) {
        if (!enabled || keyguard.isDeviceLocked) return
        val desc = try { manager.primaryClipDescription } catch (_: SecurityException) { null } ?: return
        val stamp = desc.timestamp
        if (stamp <= store.getLong("seen",0) || pending == stamp) return
        if (!allow || desc.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true) {
            store.edit().putLong("seen",stamp).apply()
            return
        }
        val clip = current()?.takeIf { it.time == stamp } ?: return
        fun add(entry: JSONObject) {
            val old = entries()
            val rest = old.filter { it.getLong("time") != stamp && (clip.text == null || it.optString("text") != clip.text) }
            if (clip.text != null && old.any { it.optBoolean("pinned") && it.optString("text") == clip.text })
                entry.put("pinned", true)
            save(rest + entry.put("time", stamp), old)
            store.edit().putLong("seen",maxOf(stamp,store.getLong("seen",0))).apply()
        }
        if (clip.text != null) {
            if (clip.text.length <= 16384) add(JSONObject().put("text",clip.text))
            return
        }
        val uri = clip.image ?: return
        if (uri.authority == app.packageName + ".clips" && list().any { it.image == uri }) {
            store.edit().putLong("seen", stamp).apply()
            return
        }
        val generation = store.getLong("cleared",0)
        pending = stamp
        io.execute {
            var file: File? = null
            val ok = runCatching {
                folder.mkdirs()
                val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(clip.mime) ?: "img"
                val target = File.createTempFile("clip-", ".$ext",folder)
                file = target
                requireNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(32768)
                        var size = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            size += n
                            require(size <= 16L*1024*1024)
                            output.write(buffer,0,n)
                        }
                        require(size > 0)
                    }
                }
            }.isSuccess
            handler.post {
                if (pending == stamp) pending = null
                val target = file ?: return@post
                if (ok && enabled && store.getLong("cleared",0) == generation) {
                    add(JSONObject().put("file",target.name).put("mime",clip.mime))
                    onImageSaved()
                } else target.delete()
            }
        }
    }

    fun remove(time: Long) {
        val old = entries()
        save(old.filter { it.getLong("time") != time }, old)
    }

    fun clear() {
        val old = entries()
        store.edit().putLong("cleared",store.getLong("cleared",0)+1).apply()
        save(emptyList(),old)
    }

    private companion object {
        const val MAX_ITEMS = 200
        val io = Executors.newSingleThreadExecutor()
    }
}
