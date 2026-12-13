package pe.aioo.openmoa.view.keytouchlistener

import pe.aioo.openmoa.config.Config
import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import pe.aioo.openmoa.view.sendKeyMessage
import pe.aioo.openmoa.view.message.BaseKeyMessage
import kotlin.math.*

class CrossKeyTouchListener(
    context: Context,
    private val keyList: List<BaseKeyMessage>,
) : BaseKeyTouchListener(context) {

    private var startX: Float = 0f
    private var startY: Float = 0f

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(view: View, motionEvent: MotionEvent): Boolean {
        when (motionEvent.action) {
            MotionEvent.ACTION_DOWN -> {
                startX = motionEvent.x
                startY = motionEvent.y
            }
            MotionEvent.ACTION_UP -> {
                val currentX = motionEvent.x
                val currentY = motionEvent.y
                val distance = sqrt(
                    (currentX - startX).pow(2) + (currentY - startY).pow(2)
                )
                if (distance > Config.gestureThresholdDp * view.resources.displayMetrics.density) {
                    val degree = (atan2(currentY - startY, currentX - startX) * 180f) / PI
                    startX = currentX
                    startY = currentY
                    if (abs(degree) < 45f) {
                        view.sendKeyMessage(keyList[1])
                    } else if (abs(degree) < 135f) {
                        view.sendKeyMessage(if (degree > 0) keyList[2] else keyList[0])
                    } else {
                        view.sendKeyMessage(keyList[3])
                    }
                } else {
                    view.sendKeyMessage(keyList[2])
                }
            }
        }
        return super.onTouch(view, motionEvent)
    }

}
