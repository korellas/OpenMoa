package pe.aioo.openmoa.view.keytouchlistener

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.View.OnTouchListener
import pe.aioo.openmoa.config.Config

open class BaseKeyTouchListener(context: Context) : OnTouchListener {


    override fun onTouch(view: View, motionEvent: MotionEvent): Boolean {
        when (motionEvent.action) {
            MotionEvent.ACTION_DOWN -> {
                if (!view.isPressed && Config.hapticFeedback) {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_PRESS)
                }
                view.isPressed = true
            }
            MotionEvent.ACTION_CANCEL -> {
                view.isPressed = false
            }
            MotionEvent.ACTION_UP -> {
                view.isPressed = false
                view.performClick()
            }
        }
        return true
    }

}
