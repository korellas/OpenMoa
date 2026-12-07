package pe.aioo.openmoa.view

import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import pe.aioo.openmoa.config.keyTypeface
import kotlin.math.roundToInt

/** The key owns the initial pointer stream. A pinned palette accepts a new tap directly. */
internal class HoldPopup(
    private val anchor: EditableKey,
    labels: List<String>,
    private val palette: Boolean,
    private val choose: (Int) -> Unit,
) {
    private val ctx = anchor.context
    private val style = KeyPopupStyle(anchor)
    private val content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val cells = mutableListOf<TextView>()
    private val columns = if (palette) 6 else labels.size
    private val indices: List<Int>
    private val origin = IntArray(2)
    private val cellWidth: Int
    private val cellHeight = style.rowHeight
    private val window: PopupWindow
    private var selected = -1

    init {
        val desired = if (labels.size == 1) {
            maxOf(style.dp(44), (anchor.paint.measureText(labels.first()) + style.dp(24)).roundToInt())
        } else style.dp(44)
        cellWidth = minOf(desired, (style.availableWidth / columns).coerceAtLeast(1))
        val width = columns * cellWidth
        val center = style.previewCenter
        val preferredLeft = center - cellWidth / 2
        val stripLeft = style.fitLeft(preferredLeft, width)
        val defaultColumn = if (palette) (labels.lastIndex % columns) else
            ((preferredLeft - stripLeft).toFloat() / cellWidth).roundToInt().coerceIn(0, columns - 1)
        val left = style.fitLeft(preferredLeft - defaultColumn * cellWidth, width)
        // Grow away from the nearest edge, keeping the default choice above the previewed key.
        val direction = if (defaultColumn > columns / 2) -1 else 1
        indices = if (palette) labels.indices.toList() else labels.indices.map { column ->
            Math.floorMod((column - defaultColumn) * direction, columns)
        }
        for (chunk in indices.chunked(columns)) {
            val row = LinearLayout(ctx)
            content.addView(row)
            for (index in chunk) {
                val label = labels[index]
                val cell = TextView(ctx).apply {
                    text = label
                    gravity = Gravity.CENTER
                    typeface = ctx.keyTypeface
                    includeFontPadding = false
                    textSize = if (labels.size == 1 && label.length > 4) 17f else 23f
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(style.dp(2), 0, style.dp(2), 0)
                    setTextColor(style.foreground)
                    setOnClickListener { commitChoice(index) }
                }
                row.addView(cell, cellWidth, cellHeight)
                cells.add(cell)
            }
        }
        val height = content.childCount * cellHeight
        window = PopupWindow(content, width, height, false).apply {
            isOutsideTouchable = true
            setIsClippedToScreen(true)
        }
        style.show(window, left)
        highlight(if (palette) -1 else defaultColumn)
    }

    private fun highlight(index: Int) {
        if (selected == index) return
        cells.getOrNull(selected)?.apply {
            background = null
            isSelected = false
        }
        selected = index
        cells.getOrNull(index)?.apply {
            background = style.selection()
            isSelected = true
        }
    }

    fun track(rawX: Float, rawY: Float) {
        content.getLocationOnScreen(origin)
        val x = rawX - origin[0]
        val y = rawY - origin[1]
        // Sliding sideways over the key also tracks the row immediately above the finger.
        val trackHeight = if (palette) window.height else window.height + anchor.height + style.gap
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
        } else commitChoice(indices.getOrNull(selected) ?: -1)
    }

    private fun commitChoice(index: Int) {
        if (!window.isShowing) return
        window.dismiss()
        if (index in cells.indices) choose(index)
    }

    fun dismiss() = window.dismiss()
}
