package pe.aioo.openmoa.view

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import androidx.core.animation.doOnEnd
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.R
import pe.aioo.openmoa.view.RhythmScore.Grade
import kotlin.math.roundToInt

/** Tokens for the key beam effect (KeyEffect.BEAM). Pure values, unit tested. */
internal object KeyBeamStyle {
    /** [strength] scales the beam's alpha. [lifts] = false keeps it inside the key. */
    class Spec(val strength: Float, val durationMs: Long, val lifts: Boolean)

    private val GRADE = mapOf(
        Grade.KOOL to Spec(1f, 200, true),
        Grade.COOL to Spec(1f, 200, true),
        Grade.GOOD to Spec(.6f, 160, true),
        Grade.POOR to Spec(.45f, 140, false),
        Grade.BAD to Spec(.7f, 130, false),
    )

    /** Rhythm on, but the key has no judgment (function keys, space, enter). */
    val NEUTRAL = Spec(.35f, 170, true)

    /** Rhythm off: the beam is just a key effect, colored from the key effect palette. */
    val EFFECT = Spec(.85f, 220, true)

    fun of(grade: Grade): Spec = GRADE.getValue(grade)

    // Light (Paper) beams multiply over white keys, so they sit a step darker than the glow.
    private val LIGHT = mapOf(
        Grade.KOOL to Oklch(.7f, .13f, 184f),
        Grade.COOL to Oklch(.66f, .14f, 262f),
        Grade.GOOD to Oklch(.78f, .15f, 78f),
        Grade.POOR to Oklch(.72f, .15f, 48f),
        Grade.BAD to Oklch(.66f, .19f, 12f),
    )
    val NEUTRAL_DARK = Oklch(.95f, .01f, 250f)
    val NEUTRAL_LIGHT = Oklch(.75f, .01f, 60f)

    /** Dark uses the grade's glow color from [RhythmStyle.DARK]. */
    fun color(grade: Grade, night: Boolean): Oklch =
        if (night) RhythmStyle.DARK.getValue(grade).glow else LIGHT.getValue(grade)

    const val LIFT_ROWS = .6f
    const val LIFT_EXTRA_DP = 6f
    const val BODY_ALPHA = .78f
    const val MID_ALPHA = .52f
    const val CORNER_DP = 8f
    const val HOT_LINE_DP = 3f
    const val HOT_LINE_INSET = .1f
    const val HOT_LINE_GLOW_DP = 5f
    const val RISE_FROM = .5f
    const val RISE_PART = .3f
    const val OVERSHOOT = .04f

    /** How far above the key face the beam reaches, never past the top of the keyboard. */
    fun reach(faceTop: Int, faceHeight: Int, extraPx: Float, lifts: Boolean): Int =
        if (!lifts) 0 else minOf(faceTop, (faceHeight * LIFT_ROWS + extraPx).roundToInt()).coerceAtLeast(0)

    /** Vertical scale at [progress] (0–1): rises from [RISE_FROM] to 1, then drifts a little. */
    fun scaleAt(progress: Float): Float = if (progress < RISE_PART) {
        val t = progress / RISE_PART
        RISE_FROM + (1f - RISE_FROM) * (1f - (1f - t) * (1f - t))
    } else {
        1f + OVERSHOOT * (progress - RISE_PART) / (1f - RISE_PART)
    }

    /** Alpha at [progress]: full while rising, then fades out. */
    fun alphaAt(progress: Float): Float =
        if (progress < RISE_PART) 1f else (1f - (progress - RISE_PART) / (1f - RISE_PART)).coerceIn(0f, 1f)
}

/**
 * One beam over one key. Added to the host's overlay like KeyBurst and removed when done.
 * Dark keyboards blend with SCREEN, light ones with MULTIPLY.
 */
internal class KeyBeam(
    context: Context,
    private val spec: KeyBeamStyle.Spec,
    private val color: Int,
    private val night: Boolean,
) : View(context) {
    private val density = resources.displayMetrics.density
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        blendMode = if (night) BlendMode.SCREEN else BlendMode.MULTIPLY
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(this@KeyBeam.color, (255 * spec.strength).roundToInt())
        if (night) setShadowLayer(KeyBeamStyle.HOT_LINE_GLOW_DP * density, 0f, 0f, this@KeyBeam.color)
    }
    private var progress = 0f
    private var faceHeight = 0

    /** [face] is the key that was hit; the beam covers it and rises above it inside [host]. */
    fun show(host: ViewGroup, face: View) {
        val hostOrigin = IntArray(2).also(host::getLocationOnScreen)
        val faceOrigin = IntArray(2).also(face::getLocationOnScreen)
        val left = faceOrigin[0] - hostOrigin[0]
        val top = faceOrigin[1] - hostOrigin[1]
        faceHeight = face.height
        val reach = KeyBeamStyle.reach(top, face.height, KeyBeamStyle.LIFT_EXTRA_DP * density, spec.lifts)
        layout(left, top - reach, left + face.width, top + face.height)
        body.shader = shader(height)
        host.overlay.add(this)
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = spec.durationMs
            interpolator = LinearInterpolator()
            addUpdateListener {
                progress = it.animatedFraction
                invalidate()
            }
            doOnEnd { host.overlay.remove(this@KeyBeam) }
            start()
        }
    }

    private fun shader(total: Int): LinearGradient {
        val keyShare = if (total > 0) faceHeight.toFloat() / total else 1f
        fun tint(alpha: Float) = ColorUtils.setAlphaComponent(color, (255 * alpha * spec.strength).roundToInt())
        // Bottom (the key) is brightest; it fades to nothing at the top of the reach.
        return LinearGradient(0f, total.toFloat(), 0f, 0f,
            intArrayOf(tint(KeyBeamStyle.BODY_ALPHA), tint(KeyBeamStyle.MID_ALPHA), tint(0f)),
            floatArrayOf(0f, keyShare.coerceIn(0f, 1f), 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val alpha = KeyBeamStyle.alphaAt(progress)
        if (alpha <= 0f) return
        val scale = KeyBeamStyle.scaleAt(progress)
        val corner = KeyBeamStyle.CORNER_DP * density
        canvas.save()
        canvas.scale(1f, scale, width / 2f, height.toFloat())
        body.alpha = (255 * alpha).roundToInt()
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), corner, corner, body)
        canvas.restore()
        val inset = width * KeyBeamStyle.HOT_LINE_INSET
        val thick = KeyBeamStyle.HOT_LINE_DP * density
        line.alpha = (255 * spec.strength * alpha).roundToInt()
        canvas.drawRoundRect(inset, height - thick, width - inset, height.toFloat(), thick / 2, thick / 2, line)
    }

    companion object {
        /**
         * Graphite and other dark keyboards: key background is dark. Settings previews may not
         * define keyBackground, so fall back to the system night mode instead of throwing.
         */
        fun isNight(view: View): Boolean {
            val fallback = if (view.resources.configuration.isNightModeActive) Color.BLACK else Color.WHITE
            return !MaterialColors.isColorLight(MaterialColors.getColor(view.context, R.attr.keyBackground, fallback))
        }
    }
}
