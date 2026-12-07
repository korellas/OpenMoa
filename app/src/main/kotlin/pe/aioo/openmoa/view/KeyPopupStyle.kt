package pe.aioo.openmoa.view

import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.widget.PopupWindow
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.R
import kotlin.math.roundToInt

/** Shared geometry and theme for the preview and the choices it opens into. */
internal class KeyPopupStyle(private val key: View) {
    fun dp(value: Int) = (value * key.resources.displayMetrics.density).roundToInt()

    val rowHeight = dp(64)
    val gap = dp(8)
    val foreground = MaterialColors.getColor(key, R.attr.keyForeground)
    private val surface = MaterialColors.getColor(key, R.attr.keyBackground)
    private val frame = Rect().also { key.getWindowVisibleDisplayFrame(it) }
    private val margin = minOf(dp(6), (frame.width() - 1).coerceAtLeast(0) / 2)
    val availableWidth = (frame.width() - 2 * margin).coerceAtLeast(1)
    val previewWidth = minOf(dp(82), availableWidth)
    private val keyX = IntArray(2).also(key::getLocationOnScreen)[0]
    val previewLeft = fitLeft(keyX + (key.width - previewWidth) / 2, previewWidth)
    val previewCenter = previewLeft + previewWidth / 2

    fun fitLeft(left: Int, width: Int): Int {
        val start = frame.left + margin
        return left.coerceIn(start, start + (availableWidth - width).coerceAtLeast(0))
    }

    private fun shape(fill: Int, radius: Int, edgeMix: Float) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(fill)
        setStroke(dp(1), ColorUtils.blendARGB(fill, foreground, edgeMix))
    }

    fun selection() = InsetDrawable(
        shape(MaterialColors.getColor(key, R.attr.keyBackgroundPressed), 9, .65f), dp(3)
    )

    fun show(window: PopupWindow, left: Int) = with(window) {
        setBackgroundDrawable(shape(surface, 12, .42f))
        elevation = dp(4).toFloat()
        animationStyle = 0
        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        showAsDropDown(key, left - keyX, -key.height - height - gap, Gravity.LEFT)
    }
}
