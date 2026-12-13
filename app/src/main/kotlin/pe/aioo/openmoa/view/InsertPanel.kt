package pe.aioo.openmoa.view

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.ClipboardHistory
import pe.aioo.openmoa.R
import pe.aioo.openmoa.config.keyboardPreferences
import java.util.concurrent.Executors
import kotlin.math.roundToInt

private const val IMGBB_PACKAGE = "com.example.imgbbshare"

class InsertPanel(
    context: Context, private val history: ClipboardHistory, private val images: Boolean,
    private val insertImage: (Uri, String) -> Boolean, private val pasteImage: (Uri, Boolean) -> Boolean,
    private val insert: (String) -> Unit, close: () -> Unit
) : FrameLayout(context) {
    private val worker = Executors.newSingleThreadExecutor()
    private val cache = LruCache<Uri, Bitmap>(24)
    private val labelColor = MaterialColors.getColor(context, R.attr.keyForeground, -1)
    private val surfaceColor = MaterialColors.getColor(context, R.attr.keyBackground, 0)
    private val source = Uri.parse("content://$IMGBB_PACKAGE.keyboard")
    private var preparing = false
    private enum class PhotoFormat(val label: String) { IMAGE("사진"), LINK("링크"), TAG("태그") }
    private var photoFormat = PhotoFormat.TAG
    private val content = FrameLayout(context)
    private val closeButton = TextView(context)
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
    private fun surface(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(10).toFloat()
    }

    init {
        setBackgroundColor(MaterialColors.getColor(context, R.attr.keyboardBackground, 0))
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(body, LayoutParams(-1, -1))
        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(4), 0)
        }
        body.addView(header, -1, -2)
        if (images) header.addView(photoControls())
        else header.addView(TextView(context).apply {
            text = "클립보드"
            textSize = 18f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(labelColor)
            isAccessibilityHeading = true
        })
        header.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        closeButton.apply {
            text = "×  닫기"
            textSize = 15f
            gravity = Gravity.CENTER
            contentDescription = "닫기"
            minHeight = dp(48)
            setPadding(dp(8), 0, dp(8), 0)
            setTextColor(labelColor)
            isFocusable = true
            setOnClickListener { close() }
        }
        header.addView(closeButton)
        body.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun photoControls() = LinearLayout(context).apply {
        gravity = Gravity.CENTER
        background = surface(surfaceColor)
        for (format in PhotoFormat.entries) addView(TextView(context).apply {
            text = format.label
            textSize = 13f
            setTextColor(labelColor)
            gravity = Gravity.CENTER
            isSelected = format == photoFormat
            typeface = if (isSelected) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
            stateDescription = if (isSelected) "선택됨" else null
            setOnClickListener { selected ->
                photoFormat = format
                for (i in 0 until childCount) {
                    val label = getChildAt(i) as TextView
                    label.isSelected = label === selected
                    label.typeface = if (label.isSelected) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
                    label.stateDescription = if (label.isSelected) "선택됨" else null
                }
            }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (images) loadPhotos() else refreshClips()
    }

    override fun onDetachedFromWindow() {
        worker.shutdownNow()
        cache.evictAll()
        super.onDetachedFromWindow()
    }

    private fun message(label: String) {
        content.removeAllViews()
        content.addView(TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(labelColor)
        }, LayoutParams(-1, -1))
    }

    private data class Tile(val label: String, val thumb: Uri?, val tap: (View) -> Unit,
                            val hold: ((View) -> Unit)? = null, val pinned: Boolean = false)

    private fun tiles(items: List<Tile>) {
        content.removeAllViews()
        val grid = GridView(context).apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = dp(if (images) 112 else 135)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            horizontalSpacing = dp(4)
            verticalSpacing = dp(4)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setOnItemClickListener { _, view, i, _ -> items[i].tap(view) }
            if (items.any { it.hold != null }) setOnItemLongClickListener { _, view, i, _ ->
                items[i].hold?.invoke(view) != null
            }
        }
        grid.adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(i: Int) = items[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getViewTypeCount() = 2
            override fun getItemViewType(i: Int) = if (items[i].thumb == null) 0 else 1
            override fun getView(i: Int, recycled: View?, parent: ViewGroup): View {
                val tile = items[i]
                val v = if (tile.thumb == null) (recycled as? TextView ?: TextView(context)).apply {
                    text = tile.label
                    textSize = 15f
                    setTextColor(labelColor)
                    maxLines = 3
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), 0, dp(8), 0)
                    ellipsize = TextUtils.TruncateAt.END
                } else (recycled as? ImageView ?: ImageView(context)).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    contentDescription = tile.label
                    foregroundGravity = Gravity.TOP or Gravity.START
                    foreground = if (tile.pinned) context.getDrawable(android.R.drawable.btn_star_big_on) else null
                    thumbnail(this, tile.thumb)
                }
                v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                v.background = surface(surfaceColor)
                v.clipToOutline = true
                v.layoutParams = AbsListView.LayoutParams(-1, dp(if (images) 92 else 72))
                return v
            }
        }
        content.addView(grid, LayoutParams(-1, -1))
    }

    private fun thumbnail(view: ImageView, uri: Uri) {
        view.tag = uri
        val cached = cache.get(uri)
        view.setImageBitmap(cached)
        if (cached != null) return
        worker.execute {
            val bitmap = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                    val side = maxOf(info.size.width, info.size.height)
                    decoder.setTargetSampleSize(maxOf(1, side / dp(160)))
                }
            }.getOrNull()
            if (bitmap != null) post {
                if (isAttachedToWindow) {
                    cache.put(uri, bitmap)
                    if (view.tag == uri) view.setImageBitmap(bitmap)
                }
            }
        }
    }

    fun refreshClips() {
        if (images || !isAttachedToWindow) return
        val live = history.current()
        val saved = history.list()
        val current = saved.firstOrNull { live != null && (it.time == live.time || (live.image != null && it.image == live.image)) } ?: live
        val clips = listOfNotNull(current) + saved.filter {
            current == null || (it.time != current.time && (current.text == null || it.text != current.text))
        }
        if (clips.isEmpty()) return message("복사한 내용이 여기 보여요. 기록하기는 설정에서 켤 수 있어요.")
        tiles(clips.mapIndexed { i, clip ->
            val savedClip = clip !== current || clip in saved
            val preview = clip.text ?: "복사한 사진 ${i + 1}"
            val label = when {
                !savedClip -> "미저장 · $preview"
                clip.pinned -> "고정 · $preview"
                else -> preview
            }
            Tile(label, clip.image, pinned = clip.pinned, tap = { view ->
                if (clip.image != null && clip.mime != null) deliver(view, clip.image, clip.mime, live?.image?.takeIf { clip === current })
                else clip.text?.let(insert)
            }, hold = if (!savedClip) null else { view ->
                choices(view, listOf((if (clip.pinned) "고정 해제" else "고정") to {
                    history.setPinned(clip.time, !clip.pinned) { changed ->
                        if (isAttachedToWindow) {
                            if (!changed) toast("클립보드 고정을 변경할 수 없습니다")
                            refreshClips()
                        }
                    }
                }, "저장 기록에서 삭제" to {
                    history.remove(clip.time)
                    refreshClips()
                    toast("저장 기록에서 지웠어요.")
                }))
            })
        })
    }

    private fun deliver(anchor: View, uri: Uri, mime: String, liveUri: Uri?) {
        if (insertImage(uri, mime)) return
        if (liveUri != null && history.current()?.image == liveUri) {
            if (!pasteImage(liveUri, false)) toast("이 입력란이 사진 붙여넣기를 받지 않았습니다")
            return
        }
        choices(anchor, listOf("사진 복사 후 붙여넣기" to {
            if (!pasteImage(uri, true)) toast("입력 앱에서 사진 붙여넣기를 완료하지 못했습니다")
        }))
    }

    // A focusable popup window can end the editor's IME session. Keep the choices inside the IME.
    private fun choices(anchor: View, actions: List<Pair<String, () -> Unit>>) {
        val overlay = FrameLayout(context).apply {
            setBackgroundColor(0x66000000)
            setOnClickListener { this@InsertPanel.removeView(this) }
        }
        val menu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = surface(surfaceColor)
            elevation = dp(6).toFloat()
        }
        for (pair in actions.chunked(2)) {
            val row = LinearLayout(context)
            for ((title, run) in pair) row.addView(TextView(context).apply {
                text = title
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(labelColor)
                isFocusable = true
                setOnClickListener { removeView(overlay); run() }
            }, LinearLayout.LayoutParams(0, dp(48), 1f))
            menu.addView(row)
        }
        val menuWidth = minOf(width-dp(8), dp(if (actions.size > 1) 260 else 180))
        val h = dp(48)*menu.childCount
        val location = IntArray(2)
        getLocationOnScreen(location)
        val point = IntArray(2)
        anchor.getLocationOnScreen(point)
        val x = (point[0]-location[0]+anchor.width/2-menuWidth/2).coerceIn(0,maxOf(0,width-menuWidth))
        val y = (point[1]-location[1]+(anchor.height-h)/2).coerceIn(0,maxOf(0,height-h))
        overlay.addView(menu,LayoutParams(menuWidth,h).apply { leftMargin=x; topMargin=y })
        addView(overlay, LayoutParams(-1,-1))
    }

    private data class Photo(val id: String, val url: String, val original: Boolean)

    private fun loadPhotos() {
        message("사진 불러오는 중…")
        worker.execute {
            val photos = runCatching {
                if (context.packageManager.resolveContentProvider(source.authority!!, 0)?.packageName != IMGBB_PACKAGE) {
                    post { if (isAttachedToWindow) message("키보드 연동을 지원하는 ImgBB Share 앱을 설치해 주세요.") }
                    return@execute
                }
                requireNotNull(context.contentResolver.query(Uri.withAppendedPath(source, "images"), null, null, null, null)).use { c ->
                    val id = c.getColumnIndexOrThrow("id")
                    val original = c.getColumnIndex("original")
                    val url = c.getColumnIndexOrThrow("url")
                    buildList {
                        while (c.moveToNext()) {
                            val link = c.getString(url)
                            val uri = Uri.parse(link)
                            if (uri.scheme == "https" && uri.encodedAuthority == "i.ibb.co")
                                add(Photo(c.getString(id), link, original >= 0 && c.getInt(original) == 1))
                        }
                    }
                }
            }
            post {
                if (!isAttachedToWindow) return@post
                photos.fold(::showPhotos) { error ->
                    message(if (error is SecurityException) "ImgBB Share에서 키보드의 사진 접근을 허용하지 않았습니다."
                        else "ImgBB Share 사진을 불러올 수 없습니다.")
                }
            }
        }
    }

    private fun tag(photo: Photo) = insert("<img src=\"" + TextUtils.htmlEncode(photo.url) + "\">")

    private fun showPhotos(photos: List<Photo>) {
        val prefs = context.keyboardPreferences
        val hidden = prefs.getStringSet("imgbbHidden", emptySet()).orEmpty()
        val visible = photos.filterNot { it.id in hidden }
        if (visible.isEmpty()) return message("표시할 사진이 없습니다")
        tiles(visible.mapIndexed { i, photo ->
            val uri = source.buildUpon().appendPath("thumbnails").appendPath(photo.id).build()
            Tile("ImgBB 사진 ${i + 1}", uri, tap = {
                if (!preparing) when (photoFormat) {
                    PhotoFormat.IMAGE -> if (photo.original) preparePhoto(photo) else pasteLink(photo)
                    PhotoFormat.LINK -> insert(photo.url)
                    PhotoFormat.TAG -> tag(photo)
                }
            }, hold = { anchor ->
                if (!preparing) choices(anchor, listOf(
                    "이미지 삽입" to {
                        if (photo.original) preparePhoto(photo) else pasteLink(photo)
                    },
                    "태그 삽입" to { tag(photo) },
                    "이미지 주소 삽입" to { insert(photo.url) },
                    "키보드 목록에서 삭제" to {
                        prefs.edit().putStringSet("imgbbHidden", hidden + photo.id).apply()
                        showPhotos(photos)
                    }
                ))
            })
        })
    }

    private fun pasteLink(photo: Photo) {
        toast("사진을 넣을 수 없어 링크를 삽입합니다")
        insert(photo.url)
    }

    private fun preparePhoto(photo: Photo) {
        preparing = true
        worker.execute {
            val result = runCatching {
                val data = requireNotNull(context.contentResolver.call(source, "preparePhoto", photo.id, null))
                val uri = requireNotNull(data.getParcelable("uri", Uri::class.java))
                require(uri.scheme == "content" && uri.authority == "$IMGBB_PACKAGE.photos")
                val mime = requireNotNull(data.getString("mime"))
                require(mime.startsWith("image/"))
                uri to mime
            }.getOrNull()
            post {
                preparing = false
                if (isAttachedToWindow) {
                    if (result == null) pasteLink(photo)
                    else if (!insertImage(result.first, result.second)) {
                        if (history.current()?.image == result.first && pasteImage(result.first, false)) return@post
                        choices(closeButton, listOf(
                            "사진 복사 후 붙여넣기" to { if (!pasteImage(result.first, true)) pasteLink(photo) },
                            "링크 삽입" to { insert(photo.url) }
                        ))
                    }
                }
            }
        }
    }

    private fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}
