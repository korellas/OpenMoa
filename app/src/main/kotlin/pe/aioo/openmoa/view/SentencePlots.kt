package pe.aioo.openmoa.view

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import pe.aioo.openmoa.R
import pe.aioo.openmoa.config.AnglePreset
import pe.aioo.openmoa.config.boardPosition
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.config.keyboardProfile
import pe.aioo.openmoa.config.originalBoardProportions
import pe.aioo.openmoa.config.keyboardHeightPx
import pe.aioo.openmoa.config.keyboardContext
import pe.aioo.openmoa.stats.InputStatistics
import pe.aioo.openmoa.stats.TouchDensity
import pe.aioo.openmoa.stats.KeyContact
import kotlin.math.roundToInt

internal class ContactBoard(context: Context, profile: String, hand: AnglePreset, rawContacts: List<KeyContact>,
                            private val groupByTarget: Boolean = true) :
    KeyboardThumbnail(keyboardContext(context), R.layout.open_moa_view, profile) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    val contacts: List<KeyContact>
    init {
        board.canPreviewDensity = true
        board.measurementHand = { hand }
        board.acceptsSimpleCoda = { true }
        measureNaturalBoard()
        contacts = rawContacts.map(board.calibrationLayout::normalize)
        contentDescription = "전체 자판 터치 시작점, 목표 키 밖 ${contacts.count { it.intended != null && it.intended != it.key }}회"
    }

    override fun measureNaturalBoard() {
        if (board.profile != context.keyboardProfile) return super.measureNaturalBoard()
        val legacy = context.originalBoardProportions
        val side = resources.getDimensionPixelSize(if (legacy) R.dimen.keyboard_legacy_padding else R.dimen.keyboard_frame_side)
        val vertical = if (legacy) 0 else resources.getDimensionPixelSize(R.dimen.keyboard_frame_top) +
            resources.getDimensionPixelSize(R.dimen.keyboard_frame_bottom)
        val height = context.keyboardHeightPx(board.profile) - vertical
        val slot = context.keyboardSlot(board.profile, board.geometryLanguage,
            context.keyboardPreferences.boardPosition(board.profile, board.geometryLanguage),
            (resources.displayMetrics.widthPixels - 2 * side).coerceAtLeast(1), 2 * side, height)
        board.referenceWidth = slot.referenceWidth
        measureBoard(slot.width.coerceAtLeast(1), (height - slot.topMargin).coerceAtLeast(1))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = resolveSize(board.width, widthMeasureSpec)
        val height = (width * (board.height.toFloat() / board.width)).roundToInt()
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
    }

    var heatmap = true
        set(value) { field = value; invalidate() }
    var onProbe: ((String?, String?) -> Unit)? = null
    var codaMode = false
        set(value) { field = value; invalidate() }
    private val boundaryInk = Paint()
    private var tapBoundaries: Bitmap? = null
    private var codaBoundaries: Bitmap? = null
    fun preview(map: pe.aioo.openmoa.stats.DensityMap?, ordinaryModel: Boolean = false) {
        board.previewOrdinary = ordinaryModel
        board.previewDensity = map
        tapBoundaries = null
        codaBoundaries = null
        if (selected != null) performClick() else invalidate()
    }
    private var touchX = 0f
    private var touchY = 0f
    private var selected: android.graphics.PointF? = null
    var selectedKey: String? = null
        private set

    fun clearSelection() {
        selectedKey = null
        selected = null
        invalidate()
    }

    private fun boundaryMap(coda: Boolean): Bitmap {
        val cols = (board.width / density).roundToInt().coerceAtLeast(1)
        val rows = (board.height / density).roundToInt().coerceAtLeast(1)
        val owners = IntArray(cols * rows)
        val pixels = IntArray(owners.size)
        val donors = board.virtualBoundaries.map { it.donor }.toMutableSet()
        if (coda) donors.addAll(board.codaBoundaries.map { it.donor })
        for (key in board.keys.filter { it.visibility == View.VISIBLE }) {
            // Pixel centers in the miniature use the same half-open rectangles as DOWN.
            fun edge(v: Int, total: Int, size: Int) =
                kotlin.math.ceil(v.toDouble() * size / total - .5).toInt().coerceIn(0, size)
            val xs = edge(key.left, board.width, cols) until edge(key.right, board.width, cols)
            val ys = edge(key.top, board.height, rows) until edge(key.bottom, board.height, rows)
            val corrected = board.usingDensity || (board.usingDeleteEdge && key.id == pe.aioo.openmoa.R.id.iKey) || key.defaultLabel in donors
            for (j in ys) for (i in xs) {
                val n = j * cols + i
                owners[n] = key.id
                if (!corrected) continue
                val x = (i + .5f) * board.width / cols
                val y = (j + .5f) * board.height / rows
                val down = board.resolvedKey(x, y) ?: continue
                val final = if (coda) board.codaCandidate(down.defaultLabel, x, y) else null
                owners[n] = if (final == null) down.id else board.keys.first { it.defaultLabel == final }.id
                if (owners[n] != key.id) pixels[n] = 0x7076e4d2
            }
        }
        for (j in 0 until rows) for (i in 0 until cols) {
            val n = j * cols + i
            if ((i > 0 && owners[n] != owners[n-1]) || (j > 0 && owners[n] != owners[n-cols]))
                pixels[n] = 0xffb6ddd7.toInt()
        }
        return Bitmap.createBitmap(pixels, cols, rows, Bitmap.Config.ARGB_8888)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            touchX = event.x
            touchY = event.y
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        val scale = minOf(width.toFloat() / board.width, height.toFloat() / board.height)
        if (scale <= 0f) return false
        val x = (touchX - (width - board.width * scale) / 2) / scale
        val y = (touchY - (height - board.height * scale) / 2) / scale
        val down = board.resolvedKey(x, y)?.defaultLabel
        selectedKey = board.keys.firstOrNull { it.visibility == View.VISIBLE &&
            x >= it.left && x < it.right && y >= it.top && y < it.bottom }?.defaultLabel
        selected = down?.let { android.graphics.PointF(x, y) }
        invalidate()
        onProbe?.invoke(down, down?.let { board.codaCandidate(it, x, y) } ?: down)
        return true
    }
    private val texturePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val points by lazy {
        val keys = board.keys.filter { it.visibility == View.VISIBLE }.toList()
        val names = keys.associateBy { it.defaultLabel } + keys.associateBy { it.contentDescription?.toString() }
        contacts.mapNotNull { c ->
            val p = c.physical
            val physicalBox = p?.takeIf { it.layout == board.layoutId }?.let { board.adaptive.boxes[it.key] }
            if (p != null && physicalBox != null)
                return@mapNotNull Triple(c, physicalBox.l + p.x * physicalBox.width, physicalBox.t + p.y * physicalBox.height)
            val hit = names[c.key]
            val key = hit ?: names[c.intended] ?: return@mapNotNull null
            val x = (if (hit != null) c.x else c.targetX) ?: return@mapNotNull null
            val y = (if (hit != null) c.y else c.targetY) ?: return@mapNotNull null
            Triple(c, key.left + key.width * x, key.top + key.height * y)
        }
    }
    val plottedCount get() = points.size
    private val pointsByKey by lazy {
        val labels = board.keys.associate { it.contentDescription?.toString() to it.defaultLabel }
        points.groupBy { (contact, _, _) ->
            val hit = contact.physical?.key ?: contact.key
            val key = if (groupByTarget) contact.intended ?: hit else hit
            labels[key] ?: key
        }
    }
    fun selectedContacts() = pointsByKey[selectedKey].orEmpty().map { it.first }

    var ordinary = false
        set(value) { field = value; detail = null; invalidate() }
    private val ordinaryBins by lazy {
        val statistics = InputStatistics(context)
        board.keys.filter { it.visibility == View.VISIBLE }.associateWith { statistics.touchBins(board.touchMapScope, it.defaultLabel) }
    }
    fun ordinaryCount(key: String? = null) = ordinaryBins.entries.sumOf { (view, bins) ->
        if (key == null || view.defaultLabel == key) bins.sum() else 0L
    }

    fun touchCounts(): Map<String, Long> = if (ordinary) {
        ordinaryBins.entries.associate { (key, bins) -> key.defaultLabel to bins.sum() }
    } else buildMap {
        for ((key, samples) in pointsByKey) if (key != null) put(key, samples.size.toLong())
    }

    private fun texture(key: String?, ordinaryInput: Boolean): Bitmap {
        val rows = 108
        val cols = (rows * board.width.toFloat() / board.height).roundToInt()
        val keyHeight = board.keys.filter { it.visibility == View.VISIBLE }.map { it.height }.sorted().toList()
        val sigma = (rows * .15 * keyHeight[keyHeight.size / 2] / board.height).coerceAtLeast(1.0)
        val field = FloatArray(rows * cols)
        if (ordinaryInput) for ((view, bins) in ordinaryBins) {
            if ((key != null && view.defaultLabel != key) || bins.none { it > 0 }) continue
            val grid = TouchDensity(cols, rows)
            val n = InputStatistics.TOUCH_GRID
            for ((i, count) in bins.withIndex()) if (count > 0) {
                val x = view.left + (i % n + .5f) * view.width / n
                val y = view.top + (i / n + .5f) * view.height / n
                grid.add(x / board.width, y / board.height, count.toFloat())
            }
            grid.overlayNormalized(sigma, field)
        } else for ((group, samples) in pointsByKey) {
            if (key != null && group != key) continue
            val grid = TouchDensity(cols, rows)
            for ((_, x, y) in samples) grid.add(x / board.width, y / board.height)
            grid.overlayNormalized(sigma, field)
        }
        val pixels = IntArray(field.size) { i ->
            val level = field[i]
            Color.argb((206 * level).roundToInt(), (54 + 201 * level).roundToInt(),
                (194 + 42 * level).roundToInt(), (203 - 106 * level).roundToInt())
        }
        return Bitmap.createBitmap(pixels, cols, rows, Bitmap.Config.ARGB_8888)
    }
    private val overview by lazy { texture(null, false) }
    private val ordinaryOverview by lazy { texture(null, true) }
    private var detail: Pair<String, Bitmap>? = null

    override fun overlay(canvas: Canvas) {
        if (ordinary || (heatmap && points.isNotEmpty())) {
            val bitmap = selectedKey?.let { key ->
                detail?.takeIf { it.first == key }?.second ?: texture(key, ordinary).also { detail = key to it }
            } ?: if (ordinary) ordinaryOverview else overview
            canvas.drawBitmap(bitmap, null, RectF(0f, 0f, board.width.toFloat(), board.height.toFloat()), texturePaint)
        }
        pen.strokeWidth = density * 1.4f
        if (!ordinary) for ((c, x, y) in selectedKey?.let { pointsByKey[it].orEmpty() } ?: points) {
            val r = density * 2.1f
            if (c.intended != null && c.intended != c.key) {
                pen.color = 0xffff986f.toInt()
                canvas.drawLine(x-r,y-r,x+r,y+r,pen)
                canvas.drawLine(x-r,y+r,x+r,y-r,pen)
            } else if (!heatmap) {
                pen.color = if (c.editKey) 0xff9cbaff.toInt() else if (c.intended == null) 0xaaadb2c2.toInt() else 0xbb69e6cb.toInt()
                canvas.drawCircle(x,y,r,pen)
            }
        }
        if (onProbe != null) {
            val layer = if (codaMode) codaBoundaries ?: boundaryMap(true).also { codaBoundaries = it }
                else tapBoundaries ?: boundaryMap(false).also { tapBoundaries = it }
            canvas.drawBitmap(layer,null,RectF(0f,0f,board.width.toFloat(),board.height.toFloat()),boundaryInk)
        }
        selected?.let {
            pen.style = Paint.Style.STROKE
            pen.color = Color.WHITE
            pen.strokeWidth = 2 * density
            canvas.drawCircle(it.x, it.y, 5 * density, pen)
            pen.style = Paint.Style.FILL
        }
    }
}

internal class ReachPlot(context: Context, val taps: List<Float>, val swipes: List<Float>, val current: Int, val proposal: Int?) : View(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    init { contentDescription = "받침 탭 ${taps.size}회, 모음 긋기 ${swipes.size}회, 현재 ${current}dp, 추천 ${proposal ?: "대기"}" }
    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val max = maxOf(taps.maxOrNull() ?: 0f, swipes.maxOrNull() ?: 0f, current.toFloat(), proposal?.toFloat() ?: 0f, 1f)
        fun x(value: Float) = 8*d + (width-16*d)*value/max
        pen.strokeWidth = 2*d
        fun mark(value: Int, color: Int) {
            pen.color = color
            canvas.drawLine(x(value.toFloat()),0f,x(value.toFloat()),height.toFloat(),pen)
        }
        mark(current, 0xff9b9fa9.toInt())
        proposal?.let { mark(it, 0xffffbb79.toInt()) }
        for ((row, values) in listOf(taps, swipes).withIndex()) {
            pen.color = if (row == 0) 0xaa8fbaff.toInt() else 0xaa64dcc8.toInt()
            for (v in values) canvas.drawCircle(x(v), height * (.28f + row * .44f), 3*d, pen)
        }
    }
}
