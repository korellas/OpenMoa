package pe.aioo.openmoa.view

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
        val ratio = context.keyboardHeightPx(board.profile) / (resources.displayMetrics.density * if (board.profile == "wide") 760f else 360f)
        setMeasuredDimension(w, resolveSize(minOf(w * ratio, 132 * resources.displayMetrics.density).roundToInt(), heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        measureNaturalBoard()
    }

    protected open fun measureNaturalBoard() {
        val width = ((if (board.profile == "wide") 760 else 360) * resources.displayMetrics.density).roundToInt()
        measureBoard(width, context.keyboardHeightPx(board.profile))
    }

    internal fun measureBoard(naturalWidth: Int, naturalHeight: Int) {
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
