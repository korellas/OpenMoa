package pe.aioo.openmoa.view.keytouchlistener

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import pe.aioo.openmoa.view.keyboardFrame
import pe.aioo.openmoa.view.sendKeyMessage
import pe.aioo.openmoa.view.message.BaseKeyMessage

class SimpleKeyTouchListener(
    context: Context,
    private val key: BaseKeyMessage,
    private val previewLabel: String? = null,
) : BaseKeyTouchListener(context) {

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(view: View, motionEvent: MotionEvent): Boolean {
        if (previewLabel != null) {
            when (motionEvent.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.keyboardFrame?.keyPreview?.show(view, previewLabel)
                MotionEvent.ACTION_UP -> view.keyboardFrame?.keyPreview?.release(view)
                MotionEvent.ACTION_CANCEL -> view.keyboardFrame?.keyPreview?.cancel(view)
            }
        }
        when (motionEvent.action) {
            MotionEvent.ACTION_UP -> {
                view.sendKeyMessage(key)
            }
        }
        return super.onTouch(view, motionEvent)
    }

}
