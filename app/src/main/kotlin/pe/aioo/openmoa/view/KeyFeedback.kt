package pe.aioo.openmoa.view

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.SweepGradient
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import androidx.core.animation.doOnEnd
import pe.aioo.openmoa.config.KeyEffect
import pe.aioo.openmoa.config.holdDelayMs
import pe.aioo.openmoa.config.keyEffect
import pe.aioo.openmoa.config.keyboardHaptics
import pe.aioo.openmoa.config.keyboardPreferences
import kotlin.math.roundToInt

internal fun View.onKeyLongClick(action: () -> Unit) {
    setOnLongClickListener {
        // Android supplies the long-click haptic after the listener returns.
        isHapticFeedbackEnabled = context.keyboardPreferences.keyboardHaptics
        action()
        true
    }
}

internal fun View.onKeyClickAndHold(click: () -> Unit, hold: () -> Unit) {
    setOnClickListener { click() }
    onKeyLongClick(hold)
    val slop = ViewConfiguration.get(context).scaledTouchSlop
    val longClick = Runnable {
        if (isPressed && isShown) {
            isPressed = false
            performLongClick()
        }
    }
    setOnTouchListener { _, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(longClick)
                isPressed = true
                keyPressFeedback()
                postDelayed(longClick, context.keyboardPreferences.holdDelayMs())
            }
            MotionEvent.ACTION_MOVE -> if (event.x < -slop || event.x >= width + slop ||
                event.y < -slop || event.y >= height + slop) {
                removeCallbacks(longClick)
                isPressed = false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longClick)
                val tap = isPressed && event.actionMasked == MotionEvent.ACTION_UP
                isPressed = false
                if (tap) performClick()
            }
        }
        true
    }
}

internal fun View.keyPressFeedback(preview: ViewGroup? = null) {
    val prefs = context.keyboardPreferences
    if (prefs.keyboardHaptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_PRESS)
    val effect = prefs.keyEffect
    if (effect == KeyEffect.NONE || !isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled()) return
    val host = preview ?: keyboardFrame ?: return
    val bounds = Rect(0, 0, width, height)
    host.offsetDescendantRectToMyCoords(this, bounds)
    KeyBurst(context, effect).show(host, bounds.centerX(), bounds.centerY())
}

private val spectrum = intArrayOf(0xffff527e.toInt(), 0xffffae35.toInt(), 0xff37dab4.toInt(),
    0xff42baff.toInt(), 0xff9665ff.toInt(), 0xffff527e.toInt())

private class KeyBurst(context: Context, private val effect: KeyEffect) : View(context) {
    private val density = resources.displayMetrics.density
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private var progress = 0f

    fun show(host: ViewGroup, x: Int, y: Int) {
        val radius = (76 * density).roundToInt()
        layout(x - radius, y - radius, x + radius, y + radius)
        host.overlay.add(this)
        if (effect == KeyEffect.RIPPLE) pen.shader = SweepGradient(0f, 0f, spectrum, null)
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (effect == KeyEffect.RIPPLE) 350 else 460
            interpolator = LinearInterpolator()
            addUpdateListener {
                progress = it.animatedFraction
                invalidate()
            }
            doOnEnd { host.overlay.remove(this@KeyBurst) }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(density, density)
        val fade = 1f - progress
        val spread = 1f - fade * fade
        if (effect == KeyEffect.RIPPLE) {
            canvas.rotate(110f * progress)
            pen.style = Paint.Style.STROKE
            val radius = 12f + 52f * spread
            pen.alpha = (210 * fade).roundToInt()
            pen.strokeWidth = 4f * fade
            canvas.drawCircle(0f, 0f, radius, pen)
            pen.alpha = (70 * fade).roundToInt()
            pen.strokeWidth = 10f * fade
            canvas.drawCircle(0f, 0f, radius * .76f, pen)
        } else {
            canvas.translate(0f, 12f * progress * progress)
            repeat(12) { i ->
                canvas.rotate(30f)
                canvas.save()
                canvas.translate(0f, -14f - (28 + i % 3 * 8) * spread)
                canvas.rotate(125f * progress)
                canvas.scale(fade, fade)
                pen.color = spectrum[i % (spectrum.size - 1)]
                pen.alpha = (255 * (1 - progress * progress)).roundToInt()
                when (i % 3) {
                    0 -> canvas.drawPath(star, pen)
                    1 -> canvas.drawCircle(0f, 0f, 3f, pen)
                    else -> canvas.drawRoundRect(-1.8f, -5f, 1.8f, 5f, 1.8f, 1.8f, pen)
                }
                canvas.restore()
            }
        }
    }

    companion object {
        private val star = Path().apply {
            moveTo(0f, -8f)
            quadTo(1f, -1f, 7f, 0f)
            quadTo(1f, 1f, 0f, 8f)
            quadTo(-1f, 1f, -7f, 0f)
            quadTo(-1f, -1f, 0f, -8f)
        }
    }
}
