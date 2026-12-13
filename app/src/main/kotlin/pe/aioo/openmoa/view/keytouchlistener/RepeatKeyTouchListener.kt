package pe.aioo.openmoa.view.keytouchlistener

import pe.aioo.openmoa.config.holdDelayMs
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.config.Config
import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import pe.aioo.openmoa.view.sendKeyMessage
import pe.aioo.openmoa.view.message.BaseKeyMessage

class RepeatKeyTouchListener(
    context: Context,
    private val canStart: () -> Boolean = { true },
    private val keyProvider: () -> BaseKeyMessage?,
) : BaseKeyTouchListener(context) {

    constructor(context: Context, key: BaseKeyMessage) : this(context, keyProvider = { key })

    private var repeatingView: View? = null
    private val repeatKey = object : Runnable {
        override fun run() {
            val view = repeatingView ?: return
            if (!view.isAttachedToWindow || !view.isShown || view.windowVisibility != View.VISIBLE || !view.isPressed) {
                endTimer()
                return
            }
            keyProvider()?.let(view::sendKeyMessage)
            view.postDelayed(this, Config.longPressRepeatTime)
        }
    }

    fun endTimer() {
        repeatingView?.removeCallbacks(repeatKey)
        repeatingView = null
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(view: View, motionEvent: MotionEvent): Boolean {
        when (motionEvent.action) {
            MotionEvent.ACTION_DOWN -> {
                endTimer()
                if (!canStart()) return super.onTouch(view, motionEvent)
                repeatingView = view
                keyProvider()?.let(view::sendKeyMessage)
                view.postDelayed(repeatKey, view.context.keyboardPreferences.holdDelayMs())
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                endTimer()
            }
        }
        return super.onTouch(view, motionEvent)
    }

}
