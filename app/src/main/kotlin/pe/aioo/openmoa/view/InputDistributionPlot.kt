package pe.aioo.openmoa.view

import pe.aioo.openmoa.R
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** Relative frequencies share one scale across the two populations. */
internal class InputDistributionPlot(context: Context, private val measured: LongArray,
    private val ordinary: LongArray) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        fun fractions(bins: LongArray): List<Float> {
            val n = bins.sum().coerceAtLeast(1)
            return bins.map { it.toFloat() / n }
        }
        val sets = listOf(fractions(measured) to 0xff99b9ff.toInt(), fractions(ordinary) to 0xff66dfbe.toInt())
        val peak = sets.maxOf { it.first.maxOrNull() ?: 0f }
        if (peak <= 0f) return
        for ((seriesIndex, set) in sets.withIndex()) {
            val (values, color) = set
            ink.color = color
            val step = width.toFloat() / values.size
            for ((i, value) in values.withIndex()) {
                if (value <= 0f) continue
                val x = (i + seriesIndex*.5f) * step
                canvas.drawRect(x, height * (1-value/peak), x+step*.5f,height.toFloat(),ink)
            }
        }
    }
}

/** Solid everyday and dashed prompted distributions on the same probability-per-degree scale. */
internal class OrdinaryAnglePlot(context: Context, measured: Array<LongArray>, ordinary: Array<LongArray>) : View(context) {
    private val directionColors = resources.getIntArray(R.array.direction_colors)
    private val inkColor = context.getColor(R.color.settings_secondary)
    private val gridColor = context.getColor(R.color.settings_border)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dp = resources.displayMetrics.density
    private val dash = android.graphics.DashPathEffect(floatArrayOf(4 * dp, 3 * dp), 0f)
    private val populations = listOf(ordinary, measured).map { bins ->
        bins.map { DirectionEnvelope.density(it) }
    }
    private val peak = populations.maxOf { directions -> directions.maxOf { it.max() } }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val axis = AngleAxis(width, dp)
        val top = 8 * dp
        val bottom = height - 36 * dp
        if (bottom <= top) return
        axis.grid(canvas, top, bottom, pen, directionColors, inkColor, gridColor)
        if (peak <= 0) return
        for ((source, directions) in populations.withIndex()) {
            for ((direction, curve) in directions.withIndex()) {
                if (curve.none { it > 0.0 }) continue
                val path = android.graphics.Path()
                for (bearing in AngleAxis.START..AngleAxis.END) {
                    val x = axis.x(bearing.toDouble())
                    val y = bottom - (bottom - top) * (curve[AngleAxis.raw(bearing.toDouble()).toInt()] / peak).toFloat()
                    if (bearing == AngleAxis.START) path.moveTo(x, y) else path.lineTo(x, y)
                }
                pen.color = directionColors[direction]
                if (source == 0) {
                    val fill = android.graphics.Path(path).apply {
                        lineTo(axis.right, bottom)
                        lineTo(axis.left, bottom)
                        close()
                    }
                    pen.style = Paint.Style.FILL
                    pen.alpha = 52
                    canvas.drawPath(fill, pen)
                    pen.alpha = 255
                }
                pen.style = Paint.Style.STROKE
                pen.strokeWidth = if (source == 0) 2.3f * dp else 1.5f * dp
                pen.pathEffect = if (source == 0) null else dash
                canvas.drawPath(path, pen)
                pen.pathEffect = null
            }
        }
    }
}
