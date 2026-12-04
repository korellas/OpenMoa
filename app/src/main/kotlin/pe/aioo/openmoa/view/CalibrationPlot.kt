package pe.aioo.openmoa.view

import pe.aioo.openmoa.R
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Path
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import pe.aioo.openmoa.hangul.AngleDensity
import pe.aioo.openmoa.hangul.SwipeDirection
import pe.aioo.openmoa.hangul.SwipeAngles
import kotlin.math.*

/** The overview repeats the density at the seam, without duplicating observations. */
internal class CalibrationPlot(context: Context, val current: SwipeAngles, val proposed: SwipeAngles?,
                               val curves: Map<SwipeDirection,AngleDensity> = emptyMap(),
                               val observations: (pe.aioo.openmoa.hangul.SwipeDirection) -> List<Double>) : View(context) {
    private val directionColors = resources.getIntArray(R.array.direction_colors)
    private val inkColor = context.getColor(R.color.settings_secondary)
    private val gridColor = context.getColor(R.color.settings_border)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    var highlight: Int? = null
    private val mint = context.getColor(R.color.settings_accent)

    private val series = current.directions.map { direction ->
        val samples = observations(direction).filter { it.isFinite() }
        AngleHistogram(samples)
    }
    private val profiles = series.mapIndexed { i, hist ->
        val curve = curves[current.directions[i]]
        if (curve != null) DoubleArray(360) { curve.at(it.toDouble()) }
        else DirectionEnvelope.density(LongArray(hist.counts.size) { hist.counts[it].toLong() })
    }
    private val peak = profiles.maxOf { it.max() }.coerceAtLeast(1e-9)
    private var selected: Int? = null
    var onOverview: (() -> Unit)? = null
    init { isClickable = true }

    fun binReading(angle: Double, bearing: Double): String {
        val bin = AngleHistogram.index(angle)
        val groups = current.directions.mapIndexedNotNull { i, d ->
            val h = series[i]
            if (h.counts[bin] == 0) null else "${d.arrow} ${h.counts[bin]}/${h.total} (${(100*h.fraction(bin)).roundToInt()}%)"
        }
        val start = AngleAxis.near(AngleHistogram.start(bin).toDouble(), bearing)
        return "$start°~${start + AngleHistogram.STEP}° · " +
            groups.joinToString("  ").ifEmpty { "목표가 확인된 표본 없음" }
    }

    var onProbe: ((Double, Double) -> Unit)? = null
    private var probe: Double? = null
    private var detailReference = 0.0

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            probe = AngleAxis(width, density).atX(event.x)
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (selected == null) {
            val bearing = probe ?: AngleAxis.bearing(current.end(0))
            val a = AngleAxis.raw(bearing)
            selected = current.directions.indices.minBy { abs(SwipeAngles.wrap(current.end(it)-a+180)-180) }
            detailReference = bearing
            onProbe?.invoke(a, bearing)
        } else {
            selected = null
            onOverview?.invoke()
        }
        invalidate()
        return true
    }

    private fun label(c: Canvas, text: String, x: Float, y: Float, color: Int, size: Float) {
        pen.style = Paint.Style.FILL
        pen.color = color
        pen.textSize = size*density
        pen.textAlign = Paint.Align.CENTER
        c.drawText(text, x, y - (pen.ascent()+pen.descent())/2, pen)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        selected?.let { detail(canvas,it); return }
        val axis = AngleAxis(width, density)
        val top = 32*density
        val bottom = height-36*density
        if (bottom <= top) return
        axis.grid(canvas, top, bottom, pen, directionColors, inkColor, gridColor)
        for (tick in -45..315 step 45) {
            val i = AngleAxis.raw(tick.toDouble()).toInt()/45
            label(canvas,"${series[i].total}회",axis.x(tick.toDouble()),top-6*density,directionColors[i],10f)
        }
        for (i in profiles.indices) {
            if (highlight != null && highlight != i || series[i].total == 0) continue
            val path = Path()
            for (bearing in AngleAxis.START..AngleAxis.END) {
                val x = axis.x(bearing.toDouble())
                val value = profiles[i][AngleAxis.raw(bearing.toDouble()).toInt()]
                val y = bottom - (bottom-top)*(value/peak).toFloat()
                if (bearing == AngleAxis.START) path.moveTo(x,y) else path.lineTo(x,y)
            }
            pen.color = directionColors[i]
            pen.style = Paint.Style.STROKE
            pen.strokeWidth = 2*density
            canvas.drawPath(path,pen)
            path.lineTo(axis.right,bottom)
            path.lineTo(axis.left,bottom)
            path.close()
            pen.style = Paint.Style.FILL
            pen.alpha = 66
            canvas.drawPath(path,pen)
        }
        fun boundary(raw: Double, candidate: Boolean) {
            val bearing = AngleAxis.bearing(raw)
            pen.strokeWidth = density
            pen.color = if (candidate) mint else inkColor
            pen.pathEffect = if (candidate) DashPathEffect(floatArrayOf(4*density,3*density),0f) else null
            for (a in listOf(bearing, bearing + 360)) if (a <= AngleAxis.END) {
                canvas.drawLine(axis.x(a),top,axis.x(a),bottom,pen)
            }
            pen.pathEffect = null
        }
        for (i in current.directions.indices) {
            boundary(current.end(i),false)
            proposed?.end(i)?.let { if (abs(SwipeAngles.wrap(it-current.end(i)+180)-180)>.001) boundary(it,true) }
        }
        label(canvas, "방향별 밀도 · ${series.sumOf { it.total }}회", width/2f, 13*density, inkColor, 13f)
        if (series.all { it.total == 0 }) label(canvas,"측정 전",width/2f,(top+bottom)/2,inkColor,14f)
    }

    private fun detail(canvas: Canvas, i: Int) {
        val j = (i+1)%series.size
        val pair = listOf(i,j)
        val start = AngleAxis.near(i*45.0,detailReference-22.5).roundToInt()-24
        val span = 93
        val left = 24*density
        val right = width-left
        val top = 53*density
        val bottom = height-36*density
        fun x(raw: Double) = left+(AngleAxis.near(raw,start+span/2.0)-start).toFloat()/span*(right-left)
        fun degree(offset: Int) = AngleAxis.raw((start+offset).toDouble()).toInt()
        val localPeak = pair.maxOf { k -> (0..span).maxOf { profiles[k][degree(it)] } }.coerceAtLeast(1e-9)
        for ((index,k) in pair.withIndex()) {
            val direction = current.directions[k]
            label(canvas,"${direction.arrow} ${direction.vowel.take(1)} · ${series[k].total}회",
                width*(if (index==0) .25f else .75f),17*density,directionColors[k],15f)
            val path = Path().apply { moveTo(left,bottom) }
            for (offset in 0..span) {
                val d = degree(offset)
                path.lineTo(x(d.toDouble()),bottom-(bottom-top)*(profiles[k][d]/localPeak).toFloat())
            }
            path.lineTo(right,bottom)
            path.close()
            pen.color = directionColors[k]
            pen.style = Paint.Style.FILL
            pen.alpha = 145
            canvas.drawPath(path,pen)
        }
        pen.strokeWidth = density
        val active = current.end(i)
        val next = proposed?.end(i)
        fun boundary(a: Double, color: Int, dotted: Boolean) {
            pen.color = color
            pen.pathEffect = if (dotted) DashPathEffect(floatArrayOf(4*density,3*density),0f) else null
            canvas.drawLine(x(a),top,x(a),bottom,pen)
            pen.pathEffect = null
        }
        boundary(active,inkColor,false)
        val changed = next != null && abs(SwipeAngles.wrap(next-active+180)-180)>.001
        if (changed) boundary(next!!,mint,true)
        fun deg(a: Double) = String.format(java.util.Locale.KOREA,"%.1f°",AngleAxis.near(a,start+span/2.0))
        val caption = "현재 ${deg(active)}" + if (changed) "   ·   후보 ${deg(next!!)}" else ""
        label(canvas,caption,width/2f,39*density,inkColor,13f)
        for (offset in listOf(24,69)) {
            val a = degree(offset)
            label(canvas,"${start+offset}°",x(a.toDouble()),bottom+9*density,inkColor,11f)
        }
        label(canvas,"↩ 전체 방향",width/2f,height-9*density,inkColor,12f)
    }
}
