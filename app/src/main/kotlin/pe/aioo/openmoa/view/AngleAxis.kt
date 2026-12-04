package pe.aioo.openmoa.view

import android.graphics.Canvas
import android.graphics.Paint
import pe.aioo.openmoa.hangul.SwipeAngles
import pe.aioo.openmoa.hangul.SwipeDirection

/** Display bearings are clockwise from up. The recognizer and stored observations use right = 0. */
internal class AngleAxis(width: Int, private val density: Float) {
    val left = minOf(18 * density, width * .08f)
    val right = width - left
    fun x(bearing: Double) = left + ((bearing - START) / (END - START)).toFloat() * (right - left)
    fun atX(x: Float) = START + (END - START) * ((x-left)/(right-left)).toDouble().coerceIn(0.0,1.0)

    fun grid(canvas: Canvas, top: Float, bottom: Float, paint: Paint, colors: IntArray, ink: Int, line: Int) {
        paint.style = Paint.Style.FILL
        paint.color = 0x224d6879
        canvas.drawRect(left, top, x(END - 360.0), bottom, paint)
        canvas.drawRect(x(START + 360.0), top, right, bottom, paint)
        paint.strokeWidth = density
        paint.textAlign = Paint.Align.CENTER
        for (tick in -45..315 step 45) {
            val pos = x(tick.toDouble())
            paint.color = if (tick == 0) ink else line
            canvas.drawLine(pos, top, pos, bottom, paint)
            val direction = SwipeDirection.entries[raw(tick.toDouble()).toInt()/45]
            paint.color = colors[direction.ordinal]
            paint.textSize = 12*density
            canvas.drawText("${direction.arrow}${direction.vowel.take(1)}", pos, bottom + 15*density, paint)
            paint.color = ink
            paint.textSize = 10*density
            canvas.drawText("$tick°", pos, bottom + 29*density, paint)
        }
        paint.color = line
        canvas.drawLine(left,bottom,right,bottom,paint)
    }

    companion object {
        const val START = -50
        const val END = 320
        fun raw(bearing: Double) = SwipeAngles.wrap(bearing - 90)
        fun bearing(rawAngle: Double) = START + SwipeAngles.wrap(rawAngle + 90 - START)
        fun near(rawAngle: Double, reference: Double) =
            reference + SwipeAngles.wrap(rawAngle + 90 - reference + 180) - 180
    }
}
