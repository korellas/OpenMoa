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
import pe.aioo.openmoa.config.keyboardContext
import pe.aioo.openmoa.stats.TouchDensity
import pe.aioo.openmoa.stats.KeyContact
import kotlin.math.roundToInt

internal class ContactBoard(context: Context, profile: String, hand: AnglePreset, val contacts: List<KeyContact>) :
    KeyboardThumbnail(keyboardContext(context), R.layout.open_moa_view, profile) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    init {
        board.measurementHand = { hand }
        board.acceptsSimpleCoda = { true }
        measureBoard(((if (profile == "wide") 760 else 360) * density).roundToInt(), (216 * density).roundToInt())
        contentDescription = "전체 자판 터치 시작점, 목표 키 밖 ${contacts.count { it.intended != null && it.intended != it.key }}회"
    }
    var heatmap = true
        set(value) { field = value; invalidate() }
    var onProbe: ((String?, String?) -> Unit)? = null
    var codaMode = false
        set(value) { field = value; invalidate() }
    private val boundaryInk = Paint()
    private val tapBoundaries by lazy { boundaryMap(false) }
    private val codaMap by lazy { boundaryMap(true) }
    private var touchX = 0f
    private var touchY = 0f
    private var selected: android.graphics.PointF? = null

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
            val corrected = key.defaultLabel in donors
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
    private val texture by lazy {
        val rows = 108
        val grid = TouchDensity((rows * board.width.toFloat() / board.height).roundToInt(), rows)
        for ((_, x, y) in points) grid.add(x / board.width, y / board.height)
        val keyHeight = board.keys.filter { it.visibility == View.VISIBLE }.map { it.height }.sorted().toList()
        val sigma = (rows * .15 * keyHeight[keyHeight.size / 2] / board.height).coerceAtLeast(1.0)
        val field = grid.smooth(sigma)
        val peak = field.max().coerceAtLeast(Float.MIN_VALUE)
        val pixels = IntArray(field.size) { i ->
            val level = field[i] / peak
            Color.argb((206 * level).roundToInt(), (54 + 201 * level).roundToInt(),
                (194 + 42 * level).roundToInt(), (203 - 106 * level).roundToInt())
        }
        Bitmap.createBitmap(pixels, grid.width, grid.height, Bitmap.Config.ARGB_8888)
    }

    override fun overlay(canvas: Canvas) {
        if (heatmap && points.isNotEmpty()) {
            canvas.drawBitmap(texture, null, RectF(0f, 0f, board.width.toFloat(), board.height.toFloat()), texturePaint)
        }
        pen.strokeWidth = density * 1.4f
        for ((c, x, y) in points) {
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
        if (onProbe != null) canvas.drawBitmap(if (codaMode) codaMap else tapBoundaries,
            null, RectF(0f, 0f, board.width.toFloat(), board.height.toFloat()), boundaryInk)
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
