package pe.aioo.openmoa.view

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import pe.aioo.openmoa.config.keyboardPreferences
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.ClipboardHistory
import pe.aioo.openmoa.R
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class InsertPanel(
    context: Context, private val history: ClipboardHistory, private val images: Boolean,
    private val imageTypes: List<String>, private val insertImage: (Uri, String) -> Boolean,
    private val capture: () -> Unit, private val insert: (String) -> Unit,
    private val pasteCurrent: () -> Unit, close: () -> Unit
) : LinearLayout(context) {
    private val worker = Executors.newSingleThreadExecutor()
    private val cache = LruCache<String, Bitmap>(24)
    private val body = LinearLayout(context).apply { orientation = VERTICAL }
    private val labelColor = MaterialColors.getColor(context, R.attr.keyForeground, -1)
    private val header = LinearLayout(context)
    private var request = 0
    private var deleteConfirm = false
    private var undoDelete: (() -> Unit)? = null
    private val headerActions = LinearLayout(context)
    private var busy = false
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()

    private val surfaceColor = MaterialColors.getColor(context, R.attr.keyBackground, 0)
    private val accent = MaterialColors.getColor(context, R.attr.keyForegroundLocked, labelColor)
    private fun surface(fill: Int, radius: Int = 12) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(MaterialColors.getColor(context, R.attr.keyboardBackground, 0))
        setPadding(dp(8), dp(4), dp(8), dp(4))
        header.gravity = Gravity.CENTER_VERTICAL
        addView(header)
        header.addView(TextView(context).apply {
            text = if (images) "ImgBB" else "클립보드"
            textSize = 17f
            setTextColor(labelColor)
            setPadding(dp(6), 0, 0, 0)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }, LayoutParams(0, -2, 1f))
        header.addView(headerActions)
        action(header, "×", close).apply {
            contentDescription = "닫기"
            layoutParams = LayoutParams(dp(48), dp(48))
            textSize = 22f
            background = surface(android.graphics.Color.TRANSPARENT)
        }
        addView(View(context).apply { setBackgroundColor(MaterialColors.getColor(context, R.attr.keyForegroundMuted, labelColor)); alpha = .28f },
            LayoutParams(-1, dp(1)).apply { bottomMargin = dp(4) })
        addView(body, LayoutParams(-1, 0, 1f))
    }

    private fun action(row: LinearLayout, label: String, run: () -> Unit): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            textSize = 13f
            setPadding(dp(10), 0, dp(10), 0)
            setTextColor(labelColor)
            background = RippleDrawable(ColorStateList.valueOf(0x447e98c0), surface(surfaceColor), null)
            stateListAnimator = null
            val wrap = resources.configuration.screenWidthDp >= 600 || row === getChildAt(0)
            row.addView(this, LayoutParams(if (wrap) -2 else 0, -2, if (wrap) 0f else 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            minHeight = dp(48)
            minimumHeight = dp(48)
            setOnClickListener { run() }
        }
    }

    private fun message(text: String) {
        body.addView(TextView(context).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextColor(labelColor)
        }, LayoutParams(-1, 0, 1f))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refresh()
    }

    override fun onDetachedFromWindow() {
        request++
        worker.shutdownNow()
        cache.evictAll()
        super.onDetachedFromWindow()
    }

    fun refreshClips() {
        if (!images && isAttachedToWindow) refresh()
    }

    private fun refresh() {
        headerActions.removeAllViews()
        request++
        body.removeAllViews()
        if (images) loadPhotos(request) else showClips()
    }

    private fun showClips() {
        val tools = LinearLayout(context)
        body.addView(tools)
        action(tools, "현재 항목 붙여넣기", pasteCurrent)
        action(tools, if (history.enabled) "기록 켜짐" else "기록 꺼짐") {
            history.enabled = !history.enabled
            if (history.enabled) capture()
            refresh()
        }
        val items = history.list()
        undoDelete?.let { restore ->
            action(tools, "삭제 취소") { restore(); undoDelete = null; refresh() }
        }
        if (items.isEmpty()) {
            message(if (history.enabled) "복사한 텍스트가 여기에 표시됩니다." else "기록을 켜면 최근 복사한 텍스트를 모아 봅니다.")
            return
        }
        action(tools, if (deleteConfirm) "삭제 확인" else "기록 비우기") {
            if (deleteConfirm) { history.clear(); undoDelete = null }
            deleteConfirm = !deleteConfirm
            refresh()
        }
        val list = ListView(context).apply {
            divider = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            dividerHeight = dp(4)
        }
        body.addView(list)
        list.adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(position: Int) = items[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
                val value = items[position]
                val row = LinearLayout(context)
                row.background = surface(surfaceColor)
                row.gravity = Gravity.CENTER_VERTICAL
                row.addView(TextView(context).apply {
                    text = value; setTextColor(labelColor); maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    minHeight = dp(48); gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), 0, dp(6), 0)
                    setOnClickListener { insert(value) }
                }, LayoutParams(0, -2, 1f))
                row.addView(Button(context).apply {
                    background = surface(android.graphics.Color.TRANSPARENT); setTextColor(labelColor)
                    text = "×"; contentDescription = "이 항목 삭제"
                    minWidth = 0; minimumWidth = 0; setPadding(0, 0, 0, 0)
                    setOnClickListener { undoDelete = history.remove(value); deleteConfirm = false; refresh() }
                }, LayoutParams(dp(48), dp(48)))
                return row
            }
        }
    }

    private data class Photo(val id: String, val url: String, val original: Boolean)
    private val source = Uri.parse("content://com.example.imgbbshare.keyboard")

    private fun loadPhotos(version: Int) {
        message("사진 불러오는 중…")
        worker.execute {
            val photos = runCatching {
                check(context.packageManager.resolveContentProvider(source.authority!!, 0)?.packageName == "com.example.imgbbshare")
                requireNotNull(context.contentResolver.query(Uri.withAppendedPath(source, "images"), null, null, null, null)).use { c ->
                    val result = mutableListOf<Photo>()
                    val id = c.getColumnIndexOrThrow("id")
                    val original = c.getColumnIndex("original")
                    val url = c.getColumnIndexOrThrow("url")
                    while (c.moveToNext()) {
                        val link = c.getString(url)
                        val uri = Uri.parse(link)
                        if (uri.scheme == "https" && uri.encodedAuthority == "i.ibb.co")
                            result.add(Photo(c.getString(id), link, original >= 0 && c.getInt(original) == 1))
                    }
                    result
                }
            }.getOrNull()
            post {
                if (!isAttachedToWindow || version != request) return@post
                body.removeAllViews()
                when {
                    photos == null -> message("ImgBB Share 1.5 이상을 설치하거나 업데이트하세요.")
                    photos.isEmpty() -> message("ImgBB Share에 저장된 사진이 없습니다.")
                    else -> showPhotos(photos)
                }
            }
        }
    }

    private enum class Format(val label: String) { TAG("HTML 태그"), PHOTO("사진"), URL("URL") }

    private fun showPhotos(photos: List<Photo>) {
        val prefs = context.keyboardPreferences
        val oldFormat = if (prefs.getBoolean("imgbbHtml", true)) Format.TAG else Format.URL
        val preferred = Format.entries.firstOrNull { it.name == prefs.getString("imgbbFormat", oldFormat.name) } ?: Format.TAG
        val supportsPhotos = photos.any { it.original } && imageTypes.any { it == "*/*" || it.startsWith("image/") }
        var format = if (preferred == Format.PHOTO && !supportsPhotos) Format.TAG else preferred
        var selected = -1
        lateinit var submit: Button
        lateinit var picker: Button
        fun update() {
            submit.isEnabled = selected >= 0 && !busy
            submit.alpha = if (submit.isEnabled) 1f else .5f
            submit.text = if (busy) "준비 중…" else "삽입"
            picker.text = "${format.label} ▾"
            picker.isEnabled = !busy
        }
        picker = action(headerActions, "") {
            PopupMenu(context, picker).apply {
                Format.entries.forEach { f ->
                    val title = when {
                        f != Format.PHOTO || supportsPhotos -> f.label
                        photos.none { it.original } -> "사진 · ImgBB Share 업데이트 필요"
                        else -> "사진 · 입력 앱에서 미지원"
                    }
                    menu.add(title).apply {
                        isEnabled = f != Format.PHOTO || supportsPhotos
                        setOnMenuItemClickListener {
                            format = f
                            prefs.edit().putString("imgbbFormat", f.name).apply()
                            update()
                            true
                        }
                    }
                }
            }.show()
        }.apply { layoutParams = LayoutParams(-2, dp(48)) }
        submit = action(headerActions, "삽입") {
            val photo = photos.getOrNull(selected) ?: return@action
            when (format) {
                Format.TAG -> insert("<img src=\"" + TextUtils.htmlEncode(photo.url) + "\">")
                Format.URL -> insert(photo.url)
                Format.PHOTO -> {
                    busy = true
                    update()
                    preparePhoto(photo) { busy = false; update() }
                }
            }
        }.apply { layoutParams = LayoutParams(-2, dp(48)) }
        update()
        val strip = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)
            isHorizontalScrollBarEnabled = true
        }
        body.addView(strip, -1, -1)
        strip.adapter = object : RecyclerView.Adapter<PhotoHolder>() {
            override fun getItemCount() = photos.size
            override fun onCreateViewHolder(parent: ViewGroup, type: Int) = PhotoHolder(ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                val width = minOf((parent.width * .72f).roundToInt(), (parent.height * 1.45f).roundToInt())
                layoutParams = RecyclerView.LayoutParams(width.coerceAtLeast(dp(80)), -1).apply { marginEnd = dp(6) }
                clipToOutline = true
                isFocusable = true
            })
            override fun onBindViewHolder(holder: PhotoHolder, position: Int) {
                val photo = photos[position]
                val view = holder.picture
                view.isSelected = position == selected
                view.background = surface(surfaceColor)
                view.foreground = if (view.isSelected) surface(android.graphics.Color.TRANSPARENT).apply { setStroke(dp(3), accent) } else null
                view.contentDescription = "사진 ${position + 1}" + if (view.isSelected) " 선택됨" else ""
                view.setOnClickListener {
                    if (!busy && selected != position) {
                        val old = selected
                        selected = position
                        if (old >= 0) notifyItemChanged(old)
                        notifyItemChanged(position)
                        update()
                    }
                }
                view.tag = photo.id
                val cached = cache.get(photo.id)
                view.setImageBitmap(cached)
                if (cached == null && !worker.isShutdown) worker.execute {
                    val uri = source.buildUpon().appendPath("thumbnails").appendPath(photo.id).build()
                    val bmp = runCatching { context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
                    if (bmp != null) post {
                        if (isAttachedToWindow) {
                            cache.put(photo.id, bmp)
                            if (view.tag == photo.id) view.setImageBitmap(bmp)
                        }
                    }
                }
            }
        }
    }

    private class PhotoHolder(val picture: ImageView) : RecyclerView.ViewHolder(picture)

    private fun preparePhoto(photo: Photo, finish: () -> Unit) {
        val version = request
        worker.execute {
            val result = runCatching {
                val data = requireNotNull(context.contentResolver.call(source, "preparePhoto", photo.id, null))
                val uri = requireNotNull(data.getParcelable("uri", Uri::class.java))
                require(uri.scheme == "content" && uri.authority == "com.example.imgbbshare.photos")
                val mime = requireNotNull(data.getString("mime"))
                require(mime.startsWith("image/"))
                uri to mime
            }.getOrNull()
            post {
                if (!isAttachedToWindow || version != request) return@post
                finish()
                val error = when {
                    result == null -> "원본을 불러오지 못했습니다. 연결 상태를 확인하거나 태그를 선택하세요."
                    imageTypes.none { android.content.ClipDescription.compareMimeTypes(result.second, it) } ->
                        "이 입력 앱은 선택한 사진 형식을 지원하지 않습니다."
                    !runCatching { insertImage(result.first, result.second) }.getOrDefault(false) ->
                        "입력 앱이 사진을 받지 않았습니다. 태그로 삽입할 수 있습니다."
                    else -> return@post
                }
                Toast.makeText(context, error, Toast.LENGTH_LONG).show()
            }
        }
    }
}
