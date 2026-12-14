package pe.aioo.openmoa.view

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlendMode
import android.graphics.BlendModeColorFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.Path
import android.graphics.SweepGradient
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import androidx.core.animation.doOnEnd
import androidx.core.graphics.ColorUtils
import pe.aioo.openmoa.R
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
                keyPressFeedback(event)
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

internal fun View.keyPressFeedback(event: MotionEvent?, preview: ViewGroup? = null) {
    val prefs = context.keyboardPreferences
    if (prefs.keyboardHaptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_PRESS)
    if (!isAttachedToWindow) return
    val frame = if (preview == null) keyboardFrame else null
    val host = preview ?: frame ?: return
    val effect = prefs.keyEffect
    val bar = frame?.rhythmBar
    val animate = effect != KeyEffect.NONE && ValueAnimator.areAnimatorsEnabled()
    if (!animate && bar == null) return

    // The calibrated recipient can be a different key. Keep the pointer in screen coordinates.
    val origin = IntArray(2)
    if (event == null) getLocationOnScreen(origin)
    val screenX = event?.rawX ?: (origin[0] + width / 2f)
    val screenY = event?.rawY ?: (origin[1] + height / 2f)
    val board = parent as? KeyLayout
    var face: View = this
    var grade: RhythmScore.Grade? = null
    if (board != null && (bar != null || effect == KeyEffect.TINT || effect == KeyEffect.BEAM)) {
        board.getLocationOnScreen(origin)
        val px = screenX - origin[0]
        val py = screenY - origin[1]
        val hit = board.keys.firstOrNull { it.visibility == View.VISIBLE &&
            px >= it.left && px < it.right && py >= it.top && py < it.bottom }
        if (hit != null) {
            face = hit
            if (bar != null && event?.actionMasked == MotionEvent.ACTION_DOWN &&
                (board.tag == "ko" || board.tag == "en") && hit.defaultLabel.singleOrNull()?.isLetter() == true) {
                grade = bar.hit((px - hit.left) / hit.width, (py - hit.top) / hit.height, event.eventTime, event.getPointerId(0))
            }
        }
    }
    if (!animate) return
    if (effect == KeyEffect.TINT) {
        face.tintKey()
        return
    }
    if (effect == KeyEffect.BEAM) {
        face.showBeam(host, grade, rhythm = bar != null)
        return
    }
    val layer = if (effect == KeyEffect.WAVE) host.findViewById<ViewGroup>(R.id.keyEffectBackground) else host
    layer.getLocationOnScreen(origin)
    KeyBurst(context, effect).show(layer, (screenX - origin[0]).roundToInt(), (screenY - origin[1]).roundToInt())
}

private val spectrum = intArrayOf(0xffff527e.toInt(), 0xffffae35.toInt(), 0xff37dab4.toInt(),
    0xff42baff.toInt(), 0xff9665ff.toInt(), 0xffff527e.toInt())

private var beamColor = 0

/** Grade color when rhythm judged this key, a quiet neutral for other keys, the effect palette without rhythm. */
private fun View.showBeam(host: ViewGroup, grade: RhythmScore.Grade?, rhythm: Boolean) {
    val night = KeyBeam.isNight(host)
    val spec = grade?.let(KeyBeamStyle::of) ?: if (rhythm) KeyBeamStyle.NEUTRAL else KeyBeamStyle.EFFECT
    val color = when {
        grade != null -> Oklab.toArgb(KeyBeamStyle.color(grade, night))
        rhythm -> Oklab.toArgb(if (night) KeyBeamStyle.NEUTRAL_DARK else KeyBeamStyle.NEUTRAL_LIGHT)
        else -> {
            val n = spectrum.lastIndex
            beamColor = (beamColor + (1 until n).random()) % n
            spectrum[beamColor]
        }
    }
    KeyBeam(context, spec, color, night).show(host, this)
}

private fun View.tintKey() {
    val face = background?.mutate() ?: return
    (getTag(R.id.keyColorAnimator) as? ValueAnimator)?.cancel()
    val original = face.colorFilter
    val color = spectrum[(0 until spectrum.lastIndex).random()]
    val animation = ValueAnimator.ofInt(150, 0).apply {
        duration = 480
        interpolator = LinearInterpolator()
        addUpdateListener {
            face.colorFilter = BlendModeColorFilter(
                ColorUtils.setAlphaComponent(color, it.animatedValue as Int), BlendMode.SRC_ATOP)
        }
        doOnEnd {
            face.colorFilter = original
            setTag(R.id.keyColorAnimator, null)
        }
    }
    setTag(R.id.keyColorAnimator, animation)
    animation.start()
}

private class KeyBurst(context: Context, private val effect: KeyEffect) : View(context) {
    private val density = resources.displayMetrics.density
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private var progress = 0f
    private val palette = IntArray(3)

    fun show(host: ViewGroup, x: Int, y: Int) {
        val radius = ((if (effect == KeyEffect.WAVE) 210 else 76) * density).roundToInt()
        layout(x - radius, y - radius, x + radius, y + radius)
        host.overlay.add(this)
        if (effect == KeyEffect.WAVE) {
            val start = (0 until spectrum.lastIndex).random()
            val colors = IntArray(4) { spectrum[(start + it) % spectrum.lastIndex] }
            colors[3] = ColorUtils.setAlphaComponent(colors[3], 0)
            pen.shader = RadialGradient(0f, 0f, 1f, colors, null, Shader.TileMode.CLAMP)
        } else {
            val n = spectrum.lastIndex
            val start = (lastColor + (1 until n).random()) % n
            lastColor = start
            val main = spectrum[start]
            val next = spectrum[(start + 1) % n]
            val highlight = ColorUtils.blendARGB(main, Color.WHITE, .65f)
            if (effect == KeyEffect.RIPPLE) {
                pen.shader = SweepGradient(0f, 0f, intArrayOf(main, highlight, next,
                    spectrum[(start + 2) % n], main), null)
            } else {
                palette[0] = main
                palette[1] = highlight
                palette[2] = next
            }
        }
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = when (effect) {
                KeyEffect.WAVE -> 680
                KeyEffect.RIPPLE -> 350
                else -> 460
            }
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
        if (effect == KeyEffect.WAVE) {
            val radius = 25f + 185f * spread
            canvas.scale(radius, radius)
            pen.alpha = (220 * (1f - progress * progress)).roundToInt()
            canvas.drawCircle(0f, 0f, 1f, pen)
        } else if (effect == KeyEffect.RIPPLE) {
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
                pen.color = palette[i % palette.size]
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
        private var lastColor = 0
        private val star = Path().apply {
            moveTo(0f, -8f)
            quadTo(1f, -1f, 7f, 0f)
            quadTo(1f, 1f, 0f, 8f)
            quadTo(-1f, 1f, -7f, 0f)
            quadTo(-1f, -1f, 0f, -8f)
        }
    }
}
