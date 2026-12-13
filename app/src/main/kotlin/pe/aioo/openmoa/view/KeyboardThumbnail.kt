package pe.aioo.openmoa.view

import pe.aioo.openmoa.config.boardPosition
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.config.keyboardProfile
import pe.aioo.openmoa.config.originalBoardProportions
import pe.aioo.openmoa.config.keyboardHeightPx
import android.content.Context
import android.graphics.Canvas
import android.view.LayoutInflater
import android.view.View
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.R
import kotlin.math.roundToInt

/** Renders the same key layout as the IME at thumbnail scale. The owning card handles taps. */
open class KeyboardThumbnail(ctx: Context, layout: Int, profile: String) : View(ctx) {
    val board = (LayoutInflater.from(ctx).inflate(layout, null) as KeyLayout).apply {
        this.profile = profile
        keys.forEach { it.refresh() }
        setBackgroundColor(MaterialColors.getColor(ctx, R.attr.keyboardBackground, 0))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        if (board.width == 0 || board.isLayoutRequested) measureNaturalBoard()
        val ratio = board.height.toFloat() / board.width
        setMeasuredDimension(w, resolveSize(minOf(w * ratio, 132 * resources.displayMetrics.density).roundToInt(), heightMeasureSpec))
    }

    protected fun measureNaturalBoard() {
        if (board.profile != context.keyboardProfile) {
            val width = ((if (board.profile == "wide") 760 else 360) * resources.displayMetrics.density).roundToInt()
            return measureBoard(width, context.keyboardHeightPx(board.profile))
        }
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

    private fun measureBoard(naturalWidth: Int, naturalHeight: Int) {
        board.measure(MeasureSpec.makeMeasureSpec(naturalWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(naturalHeight, MeasureSpec.EXACTLY))
        board.layout(0, 0, naturalWidth, naturalHeight)
    }

    protected open fun overlay(canvas: Canvas) {}

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        val scale = minOf(width.toFloat() / board.width, height.toFloat() / board.height)
        canvas.translate((width - board.width * scale) / 2, (height - board.height * scale) / 2)
        canvas.scale(scale, scale)
        board.draw(canvas)
        overlay(canvas)
        canvas.restore()
    }
}
