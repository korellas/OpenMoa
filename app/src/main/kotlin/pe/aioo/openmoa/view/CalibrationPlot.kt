package pe.aioo.openmoa.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import pe.aioo.openmoa.hangul.SwipeAngles
import pe.aioo.openmoa.hangul.SwipeCalibration
import kotlin.math.*

/** All layers use the same screen coordinates as the keyboard gesture recognizer. */
internal class CalibrationPlot(context: Context, val current: SwipeAngles, val proposed: SwipeAngles?,
                               val unassigned: List<Double> = emptyList(),
                               val observations: (pe.aioo.openmoa.hangul.SwipeDirection) -> List<Double>) : View(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    var highlight: Int? = null
    private val inks = intArrayOf(0xffa4c3ff.toInt(), 0xffe7b682.toInt(), 0xffcca8fa.toInt(), 0xff9bce8e.toInt(),
        0xffeb9aac.toInt(), 0xff84cad8.toInt(), 0xffd4c582.toInt(), 0xffa5b2dc.toInt())
    private val mint = 0xff89e4cd.toInt()

    var onProbe: ((Double) -> Unit)? = null
    private var probe: Double? = null

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (onProbe != null && event.actionMasked == MotionEvent.ACTION_DOWN) {
            val x = event.x - width / 2f
            val y = event.y - height / 2f
            probe = if (hypot(x, y) in 1f..min(width, height) * .5f)
                SwipeAngles.wrap(Math.toDegrees(atan2(y, x).toDouble())) else null
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        probe?.let { a -> onProbe?.invoke(a) }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val r = min(width, height) * .40f
        val cx = width / 2f
        val cy = height / 2f
        fun x(a: Double, radius: Float) = cx + cos(Math.toRadians(a)).toFloat() * radius
        fun y(a: Double, radius: Float) = cy + sin(Math.toRadians(a)).toFloat() * radius
        fun ray(a: Double, inner: Float, outer: Float) =
            canvas.drawLine(x(a, inner), y(a, inner), x(a, outer), y(a, outer), pen)
        pen.color = 0xff212936.toInt()
        canvas.drawCircle(cx, cy, r, pen)
        pen.color = 0xffb7bac3.toInt()
        for ((i, angle) in unassigned.withIndex()) {
            val radial = r * (.43f + .055f * (i % 9))
            canvas.drawCircle(x(angle, radial), y(angle, radial), 2 * density, pen)
        }
        for ((i, direction) in current.directions.withIndex()) {
            val selected = highlight == null || i == highlight
            val ink = inks[i]
            val measurements = observations(direction)
            val stats = SwipeCalibration.distributionOf(measurements)
            if (stats != null && selected) {
                pen.color = (ink and 0xffffff) or 0x40000000
                val spread = stats.deviation.coerceAtMost(180.0)
                canvas.drawArc(cx-r, cy-r, cx+r, cy+r, (stats.mean-spread).toFloat(),
                    (2*spread).toFloat(), true, pen)
                pen.color = ink
                pen.strokeWidth = 2.5f*density
                ray(stats.mean, r*.12f, r*.92f)
            }
            pen.color = 0xffdce4f1.toInt()
            pen.strokeWidth = density
            ray(current.end(i), r*.18f, r)
            if (onProbe != null) ray(current.split(i), r*.93f, r)
            if (proposed != null && abs(proposed.end(i) - current.end(i)) > .001) {
                pen.color = mint
                pen.strokeWidth = 2*density
                pen.pathEffect = DashPathEffect(floatArrayOf(4*density, 3*density), 0f)
                ray(proposed.end(i), r*.35f, r*1.04f)
                pen.pathEffect = null
            }
            pen.color = ink
            if (selected) for ((j, a) in measurements.withIndex()) {
                val radial = r * (.43f + .055f*(j % 9))
                canvas.drawCircle(x(a, radial), y(a, radial), 2.3f*density, pen)
            }
            pen.color = 0xffedf1f7.toInt()
            pen.textSize = 14*density
            pen.textAlign = Paint.Align.CENTER
            val a = current.center(i)
            canvas.drawText(direction.arrow, x(a, r*1.15f), y(a, r*1.15f) - (pen.ascent()+pen.descent())/2, pen)
        }
    }
}
