package pe.aioo.openmoa

import android.app.KeyguardManager
import android.content.ClipboardManager
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class ClipboardHistory(context: Context) {
    private val store = context.getSharedPreferences("clipboard_history", Context.MODE_PRIVATE)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    val manager: ClipboardManager = context.getSystemService(ClipboardManager::class.java)
    var enabled: Boolean
        get() = store.getBoolean("enabled", false)
        set(on) { store.edit().putBoolean("enabled", on).apply() }

    private data class Entry(val text: String, val time: Long)

    private fun entries(): List<Entry> {
        val array = JSONArray(store.getString("items", "[]"))
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        val items = (0 until array.length()).map {
            val item = array.getJSONObject(it)
            Entry(item.getString("text"), item.getLong("time"))
        }
        val recent = items.filter { it.time >= cutoff }
        if (recent.size != items.size) save(recent)
        return recent
    }

    private fun save(items: List<Entry>, seen: Long? = null) {
        val array = JSONArray()
        items.forEach { array.put(JSONObject().put("text", it.text).put("time", it.time)) }
        store.edit().apply {
            putString("items", array.toString())
            if (seen != null) putLong("seen", seen)
        }.apply()
    }

    fun capture(allow: Boolean): Boolean {
        if (!enabled || keyguard.isDeviceLocked) return false
        return try {
            val desc = manager.primaryClipDescription ?: return false
            val stamp = desc.timestamp
            if (stamp <= store.getLong("seen", 0)) return false
            if (!allow || desc.extras?.getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE) == true) {
                store.edit().putLong("seen", stamp).apply()
                return false
            }
            if (!desc.hasMimeType("text/*")) return false
            val clip = manager.primaryClip ?: return false
            if (clip.description.timestamp != stamp || clip.itemCount == 0) return false
            val value = clip.getItemAt(0).text ?: return false
            if (value.isBlank() || value.length > 16384 ||
                System.currentTimeMillis() - stamp >= 24 * 60 * 60 * 1000L) return false
            val text = value.toString()
            save(listOf(Entry(text, stamp)) + entries().filter { it.text != text }.take(29), stamp)
            true
        } catch (_: SecurityException) { false }
    }

    fun list() = entries().map { it.text }
    fun remove(text: String): (() -> Unit)? {
        val current = entries()
        val removed = current.find { it.text == text } ?: return null
        save(current - removed)
        return {
            val recent = entries()
            if (System.currentTimeMillis() - removed.time < 24 * 60 * 60 * 1000L && recent.none { it.text == text })
                save((recent + removed).sortedByDescending { it.time }.take(30))
        }
    }
    fun clear() = save(emptyList())
}
