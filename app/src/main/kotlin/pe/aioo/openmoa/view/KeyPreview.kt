package pe.aioo.openmoa.view

import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.PopupWindow
import android.widget.TextView
import pe.aioo.openmoa.config.keyTypeface
import pe.aioo.openmoa.config.keyboardPreferences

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
        val style = KeyPopupStyle(key)
        val bubble = TextView(ctx).apply {
            text = label
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            includeFontPadding = false
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            typeface = ctx.keyTypeface
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 38f)
            setTextColor(style.foreground)
        }
        window = PopupWindow(bubble, style.previewWidth, style.rowHeight, false).also {
            it.isTouchable = false
            style.show(it, style.previewLeft)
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
