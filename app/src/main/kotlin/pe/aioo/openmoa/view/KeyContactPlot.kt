package pe.aioo.openmoa.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import pe.aioo.openmoa.stats.KeyContact
import kotlin.math.min

/** Coordinates are fractions of each touch target at the time of input. */
internal class KeyContactPlot(context: Context, key: String, contacts: List<KeyContact>) : View(context) {
    private val actual = contacts.filter { it.key == key && it.x != null && it.y != null }
    private val missed = contacts.filter { it.intended == key && it.key != key && it.targetX != null && it.targetY != null }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density

    init { contentDescription = "$key 키 안에서 시작한 터치 ${actual.size}회, 목표 키 밖에서 시작한 터치 ${missed.size}회" }

    override fun onDraw(canvas: Canvas) {
        val left = minOf(-.12f, missed.minOfOrNull { it.targetX!! } ?: 0f)
        val right = maxOf(1.12f, missed.maxOfOrNull { it.targetX!! } ?: 1f)
        val top = minOf(-.12f, missed.minOfOrNull { it.targetY!! } ?: 0f)
        val bottom = maxOf(1.12f, missed.maxOfOrNull { it.targetY!! } ?: 1f)
        val scale = min((width - 16 * density) / (right - left), (height - 16 * density) / (bottom - top))
        val x = (width - (left + right) * scale) / 2
        val y = (height - (top + bottom) * scale) / 2
        pen.color = 0xff343b49.toInt()
        canvas.drawRect(x, y, x + scale, y + scale, pen)
        pen.color = 0x9989d8ce.toInt()
        for (p in actual) canvas.drawCircle(x + p.x!! * scale, y + p.y!! * scale, 3 * density, pen)
        pen.color = 0xffffad8d.toInt()
        pen.strokeWidth = 2 * density
        for (p in missed) {
            val px = x + p.targetX!! * scale
            val py = y + p.targetY!! * scale
            val d = 4 * density
            canvas.drawLine(px - d, py - d, px + d, py + d, pen)
            canvas.drawLine(px - d, py + d, px + d, py - d, pen)
        }
    }
}
