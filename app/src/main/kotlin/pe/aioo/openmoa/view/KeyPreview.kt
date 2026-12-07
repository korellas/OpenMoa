package pe.aioo.openmoa.view

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.PopupWindow
import android.widget.TextView
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.R
import pe.aioo.openmoa.config.keyTypeface
import pe.aioo.openmoa.config.keyboardPreferences
import kotlin.math.roundToInt

internal class KeyPreview {
    private var anchor: View? = null
    private var window: PopupWindow? = null
    private val hide = Runnable { dismiss() }

    fun isShowingFor(key: View) = anchor === key

    fun show(key: View, label: CharSequence) {
        if (label.isBlank() || !key.isAttachedToWindow ||
            !key.context.keyboardPreferences.getBoolean("gesturePreview", true)) return
        if (isShowingFor(key)) {
            key.removeCallbacks(hide)
            (window?.contentView as? TextView)?.text = label
            return
        }
        dismiss()
        val ctx = key.context
        val density = ctx.resources.displayMetrics.density
        val width = (82 * density).roundToInt()
        val height = (72 * density).roundToInt()
        val bubble = TextView(ctx).apply {
            text = label
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            includeFontPadding = false
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            typeface = Typeface.create(ctx.keyTypeface, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 42f)
            setTextColor(MaterialColors.getColor(ctx, R.attr.keyForeground, currentTextColor))
            background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(MaterialColors.getColor(ctx, R.attr.keyBackground, 0))
            }
        }
        window = PopupWindow(bubble, width, height, false).apply {
            elevation = 4 * density
            isTouchable = false
            animationStyle = 0
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            val frame = android.graphics.Rect()
            key.getWindowVisibleDisplayFrame(frame)
            val location = IntArray(2)
            key.getLocationOnScreen(location)
            val margin = (6 * density).roundToInt()
            val left = (location[0] + (key.width - width) / 2).coerceIn(frame.left + margin,
                maxOf(frame.left + margin, frame.right - width - margin))
            showAsDropDown(key, left - location[0], -key.height - height - (8 * density).roundToInt())
        }
        anchor = key
    }

    fun release(key: View) {
        if (isShowingFor(key)) {
            key.removeCallbacks(hide)
            key.postDelayed(hide, RELEASE_DELAY_MS)
        }
    }

    fun cancel(key: View) {
        if (isShowingFor(key)) dismiss()
    }

    fun dismiss() {
        anchor?.removeCallbacks(hide)
        window?.dismiss()
        window = null
        anchor = null
    }

    private companion object {
        const val RELEASE_DELAY_MS = 150L
    }
}
