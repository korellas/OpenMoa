package pe.aioo.openmoa.view

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ancestors
import pe.aioo.openmoa.view.message.BaseKeyMessage
import pe.aioo.openmoa.R
import pe.aioo.openmoa.databinding.KeyboardFrameLayoutBinding
import pe.aioo.openmoa.config.BoardPosition
import pe.aioo.openmoa.config.boardPosition
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.view.keyboardview.NumberPadLayout
import kotlin.math.roundToInt

class KeyboardFrameLayout : FrameLayout {

    constructor(context: Context) : super(context) {
        init()
    }
    constructor(context: Context, attrs: AttributeSet) : super(context, attrs) {
        init()
    }
    constructor(context: Context, attrs: AttributeSet, defStyle: Int) : super(
        context,
        attrs,
        defStyle
    ) {
        init()
    }

    var onKeyMessage: ((BaseKeyMessage) -> Unit)? = null
    internal val keyPreview = KeyPreview()

    private lateinit var binding: KeyboardFrameLayoutBinding

    private fun init() {
        inflate(context, R.layout.keyboard_frame_layout, this)
        binding = KeyboardFrameLayoutBinding.bind(this)
    }

    fun setKeyboardView(view: View) {
        keyPreview.dismiss()
        view.parent?.let {
            if (it is ViewGroup) {
                it.removeView(view)
            }
        }
        binding.keyboardLayout.removeAllViews()
        binding.keyboardLayout.addView(view)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val slot = binding.keyboardLayout
        val params = slot.layoutParams as LayoutParams
        val shortDp = resources.configuration.smallestScreenWidthDp
        if (shortDp > 0 && MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
            val outer = parent as? View
            val sidePadding = paddingLeft + paddingRight
            val reference = (shortDp * resources.displayMetrics.density).roundToInt() -
                sidePadding - (outer?.paddingLeft ?: 0) - (outer?.paddingRight ?: 0)
            val available = MeasureSpec.getSize(widthMeasureSpec) - sidePadding
            params.width = minOf(reference, available).coerceAtLeast(0)
            val pad = slot.getChildAt(0)
            val keys = pad?.findViewById<View>(R.id.constraintLayout) as? KeyLayout
            val position = when {
                pad is NumberPadLayout -> pad.position
                keys != null -> context.keyboardPreferences.boardPosition(keys.profile, keys.geometryLanguage)
                else -> BoardPosition.CENTER
            }
            params.gravity = when (position) {
                BoardPosition.LEFT -> Gravity.LEFT
                BoardPosition.RIGHT -> Gravity.RIGHT
                else -> Gravity.CENTER_HORIZONTAL
            }
        } else {
            params.width = LayoutParams.MATCH_PARENT
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onDetachedFromWindow() {
        keyPreview.dismiss()
        super.onDetachedFromWindow()
    }
}

internal val View.keyboardFrame get() = ancestors.filterIsInstance<KeyboardFrameLayout>().firstOrNull()

internal fun View.sendKeyMessage(message: BaseKeyMessage) {
    keyboardFrame?.onKeyMessage?.invoke(message)
}
