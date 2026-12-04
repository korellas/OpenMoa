package pe.aioo.openmoa.view

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ancestors
import pe.aioo.openmoa.view.message.BaseKeyMessage
import pe.aioo.openmoa.R
import pe.aioo.openmoa.databinding.KeyboardFrameLayoutBinding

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

    override fun onDetachedFromWindow() {
        keyPreview.dismiss()
        super.onDetachedFromWindow()
    }
}

internal val View.keyboardFrame get() = ancestors.filterIsInstance<KeyboardFrameLayout>().firstOrNull()

internal fun View.sendKeyMessage(message: BaseKeyMessage) {
    keyboardFrame?.onKeyMessage?.invoke(message)
}
