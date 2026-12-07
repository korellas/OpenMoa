package pe.aioo.openmoa.view.keyboardview

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.FrameLayout
import pe.aioo.openmoa.config.BoardPosition
import pe.aioo.openmoa.config.boardMarginPx
import pe.aioo.openmoa.config.boardPosition
import pe.aioo.openmoa.config.boardSpanPx
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.config.keyboardProfile
import pe.aioo.openmoa.config.numberPosition

abstract class NumberPadLayout(context: Context, attrs: AttributeSet?, defStyle: Int) :
    FrameLayout(context, attrs, defStyle) {
    internal var profile = context.keyboardProfile

    internal val position: BoardPosition
        get() {
            val prefs = context.keyboardPreferences
            return prefs.numberPosition(profile) ?: when (val saved = prefs.boardPosition(profile, "ko")) {
                BoardPosition.SPLIT -> BoardPosition.RIGHT
                else -> saved
            }
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val params = getChildAt(0).layoutParams as LayoutParams
        val prefs = context.keyboardPreferences
        val numberPosition = prefs.numberPosition(profile)
        val alignment = position
        if ((profile == "wide" || numberPosition != null) && MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
            val available = MeasureSpec.getSize(widthMeasureSpec)
            val widthPercent = when {
                numberPosition == null -> null
                profile == "wide" -> 54
                else -> 88
            }
            val span = context.boardSpanPx(available, profile, "ko", alignment, widthPercent)
            val margin = prefs.boardMarginPx(available, span, profile, "ko")
            params.width = span
            params.gravity = when (alignment) {
                BoardPosition.LEFT -> Gravity.LEFT
                BoardPosition.RIGHT -> Gravity.RIGHT
                else -> Gravity.CENTER_HORIZONTAL
            }
            params.leftMargin = if (alignment == BoardPosition.LEFT) margin else 0
            params.rightMargin = if (alignment == BoardPosition.RIGHT) margin else 0
        } else {
            params.width = LayoutParams.MATCH_PARENT
            params.leftMargin = 0
            params.rightMargin = 0
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
