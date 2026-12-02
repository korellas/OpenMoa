package pe.aioo.openmoa.view

import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.R
import kotlin.math.roundToInt

/** The key owns the initial pointer stream. A pinned palette accepts a new tap directly. */
internal class HoldPopup(
    private val anchor: EditableKey,
    labels: List<String>,
    private val palette: Boolean,
    private val choose: (Int) -> Unit,
) {
    private val ctx = anchor.context
    private fun dp(v: Int) = (v * anchor.resources.displayMetrics.density).roundToInt()
    private val surface = MaterialColors.getColor(anchor, R.attr.keyBackground)
    private val textColor = MaterialColors.getColor(anchor, R.attr.keyForeground)
    private val accent = MaterialColors.getColor(anchor, R.attr.keyForegroundLocked)
    private val activeText = if (ColorUtils.calculateLuminance(accent) > .18) Color.BLACK else Color.WHITE
    private fun shape(color: Int) = GradientDrawable().apply {
        cornerRadius = dp(9).toFloat()
        setColor(color)
    }

    private val content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val cells = mutableListOf<TextView>()
    private val columns = if (palette) 6 else labels.size
    private val first = if (palette) labels.lastIndex else 0
    private val origin = IntArray(2)
    private val cellWidth: Int
    private val cellHeight = dp(56)
    private val window: PopupWindow
    private var selected = -1

    init {
        val frame = Rect()
        anchor.getWindowVisibleDisplayFrame(frame)
        val usableWidth = frame.width().coerceAtLeast(columns)
        val desired = if (labels.size == 1) {
            maxOf(dp(44), (anchor.paint.measureText(labels.first()) + dp(24)).roundToInt())
        } else dp(44)
        cellWidth = minOf(desired, usableWidth / columns)
        for (chunk in labels.chunked(columns)) {
            val row = LinearLayout(ctx)
            content.addView(row)
            for (label in chunk) {
                val index = cells.size
                val cell = TextView(ctx).apply {
                    text = label
                    gravity = Gravity.CENTER
                    textSize = if (label.length > 4) 17f else 23f
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(2), 0, dp(2), 0)
                    setTextColor(textColor)
                    setOnClickListener { commit(index) }
                }
                row.addView(cell, cellWidth, cellHeight)
                cells.add(cell)
            }
        }
        val width = columns * cellWidth
        val height = content.childCount * cellHeight
        window = PopupWindow(content, width, height, false).apply {
            setBackgroundDrawable(shape(surface))
            elevation = dp(6).toFloat()
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            isOutsideTouchable = true
            setIsClippedToScreen(true)
        }
        anchor.getLocationOnScreen(origin)
        val left = (origin[0] + anchor.width / 2 - (first % columns + .5f) * cellWidth)
            .roundToInt().coerceIn(frame.left, frame.left + usableWidth - width)
        window.showAsDropDown(anchor, left - origin[0], -anchor.height - height - dp(3), Gravity.LEFT)
        highlight(if (palette) -1 else first)
    }

    private fun highlight(index: Int) {
        if (selected == index) return
        cells.getOrNull(selected)?.apply {
            background = null
            setTextColor(textColor)
            isSelected = false
        }
        selected = index
        cells.getOrNull(index)?.apply {
            background = shape(accent)
            setTextColor(activeText)
            isSelected = true
        }
    }

    fun track(rawX: Float, rawY: Float) {
        content.getLocationOnScreen(origin)
        val x = rawX - origin[0]
        val y = rawY - origin[1]
        // Sliding sideways over the key also tracks the row immediately above the finger.
        val trackHeight = if (palette) window.height else window.height + anchor.height + dp(3)
        val index = if (x >= 0 && x < window.width && y >= 0 && y < trackHeight) {
            minOf(y.toInt() / cellHeight, content.childCount - 1) * columns + x.toInt() / cellWidth
        } else -1
        highlight(index)
    }

    fun release(overAnchor: Boolean) {
        if (!window.isShowing) return
        if (palette && overAnchor && selected < 0) {
            window.isFocusable = true
            window.update()
        } else commit(selected)
    }

    private fun commit(index: Int) {
        if (!window.isShowing) return
        window.dismiss()
        if (index in cells.indices) choose(index)
    }

    fun dismiss() = window.dismiss()
}
