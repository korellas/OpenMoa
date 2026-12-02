package pe.aioo.openmoa.view.keytouchlistener

import android.annotation.SuppressLint
import android.content.Context
import pe.aioo.openmoa.view.EditableKey
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.PopupWindow
import android.widget.TextView
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.R
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.config.keyboardProfile
import pe.aioo.openmoa.config.keyDistancePx
import pe.aioo.openmoa.config.keyAngles
import pe.aioo.openmoa.hangul.SwipeDirection
import pe.aioo.openmoa.stats.KeyStroke
import pe.aioo.openmoa.hangul.HangulAssembler
import android.view.MotionEvent
import android.view.View
import pe.aioo.openmoa.view.sendKeyMessage
import pe.aioo.openmoa.hangul.MoeumGestureProcessor
import pe.aioo.openmoa.view.message.StringKeyMessage
import kotlin.math.*

class JaumKeyTouchListener(
    context: Context,
    private val key: String,
    private val collectStatistics: () -> Boolean,
) : BaseKeyTouchListener(context) {

    private var gesture: MoeumGestureProcessor? = null

    private var tracking = false
    private var edge: String? = null
    private var boundary: String? = null
    private val path = mutableListOf<SwipeDirection>()
    private var sentenceAngles: MutableList<Double>? = null
    private var firstAngle: Double? = null
    private val prefs = context.keyboardPreferences
    private var angles = prefs.keyAngles(context.keyboardProfile, key)
    private var threshold = 0f

    private var popup: PopupWindow? = null

    private fun preview(anchor: View, vowel: String) {
        if (!anchor.context.keyboardPreferences.getBoolean("gesturePreview", true)) return
        val syllable = HangulAssembler().apply { appendJamo(key); appendJamo(vowel) }.getUnresolved()
        val existing = popup?.contentView as? TextView
        if (existing != null) {
            existing.text = syllable
            return
        }
        val ctx = anchor.context
        val density = ctx.resources.displayMetrics.density
        val size = (54 * density).roundToInt()
        val bubble = TextView(ctx).apply {
            text = syllable
            textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(MaterialColors.getColor(ctx, R.attr.keyForeground, currentTextColor))
            background = GradientDrawable().apply {
                cornerRadius = 10 * density
                setColor(MaterialColors.getColor(ctx, R.attr.keyBackgroundPressed, 0))
            }
        }
        popup = PopupWindow(bubble, size, size, false).apply {
            isTouchable = false
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            showAsDropDown(anchor, (anchor.width - size) / 2, -anchor.height - size)
        }
    }

    private fun dismissPreview() {
        popup?.dismiss()
        popup = null
    }

    private fun track(currentX: Float, currentY: Float): Boolean {
        val processor = gesture ?: return false
        val degree = processor.update(currentX, currentY) ?: return false
        if (processor.steps == 1) {
            firstAngle = degree
            sentenceAngles?.clear()
            path.clear()
            boundary = null
        }
        sentenceAngles?.add(degree)
        if (tracking) {
            val (direction, nearby) = angles.classify(degree)
            if (path.size < 32 && path.lastOrNull() != direction) path.add(direction)
            if (nearby != null) boundary = listOf(direction, nearby).sortedBy { it.ordinal }
                .joinToString(" / ") { it.arrow }
        }
        return true
    }

    private fun trackEvent(view: View, event: MotionEvent, showPreview: Boolean) {
        var changed = false
        for (i in 0 until event.historySize) {
            if (track(event.getHistoricalX(i), event.getHistoricalY(i))) changed = true
        }
        if (track(event.x, event.y)) changed = true
        if (changed && showPreview) gesture?.vowel?.let { preview(view, it) }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(view: View, motionEvent: MotionEvent): Boolean {
        when (motionEvent.action) {
            MotionEvent.ACTION_DOWN -> {
                val hand = (view as EditableKey).inputHand
                angles = prefs.keyAngles(view.boardProfile, key, hand)
                threshold = view.context.keyDistancePx(view.boardProfile, key, hand)
                gesture = MoeumGestureProcessor(motionEvent.x, motionEvent.y, angles, threshold)
                tracking = collectStatistics()
                sentenceAngles = if ((view as EditableKey).sentenceReceiver != null) mutableListOf() else null
                firstAngle = null
                path.clear()
                boundary = null
                if (tracking) {
                    val x = motionEvent.x / view.width
                    val y = motionEvent.y / view.height
                    edge = listOf("왼쪽" to x, "오른쪽" to 1-x, "위" to y, "아래" to 1-y)
                        .minByOrNull { it.second }?.takeIf { it.second <= .18f }?.first
                }
            }
            MotionEvent.ACTION_MOVE -> {
                trackEvent(view, motionEvent, true)
            }
            MotionEvent.ACTION_CANCEL -> {
                sentenceAngles = null
                dismissPreview()
                gesture = null
            }
            MotionEvent.ACTION_UP -> {
                trackEvent(view, motionEvent, false)
                dismissPreview()
                val vowel = gesture?.vowel
                val longest = gesture?.longest ?: 0f
                gesture = null
                val editable = view as EditableKey
                val codaCandidate = if (vowel == null && longest <= threshold) editable.codaCandidate() else null
                sentenceAngles?.let { editable.sentenceReceiver?.invoke(key, it, vowel, editable.reachDp, codaCandidate) }
                sentenceAngles = null
                if (editable.practiceStroke(key, firstAngle, vowel))
                    return super.onTouch(view, motionEvent)
                val stroke = if (tracking && collectStatistics()) {
                    KeyStroke(key, editable.boardProfile, edge, boundary, path.toList(),
                        path.isEmpty() && longest >= threshold * .75f, view.left + view.width / 2,
                        view.top + view.height / 2, view.width, view.height, motionEvent.eventTime, editable.layoutScope, vowel)
                } else null
                view.sendKeyMessage(StringKeyMessage(key, stroke, codaCandidate = codaCandidate))
                vowel?.let { view.sendKeyMessage(StringKeyMessage(it, gestureContinuation = true)) }
            }
        }
        return super.onTouch(view, motionEvent)
    }

}
