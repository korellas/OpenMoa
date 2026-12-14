package pe.aioo.openmoa.view

import android.animation.ValueAnimator
import android.content.res.Configuration
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition.PRIMITIVE_CLICK
import android.os.VibratorManager
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.PopupWindow
import androidx.core.graphics.withSave
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import pe.aioo.openmoa.config.DEFAULT_RHYTHM_POSITION
import pe.aioo.openmoa.config.DEFAULT_RHYTHM_TRANSPARENCY
import pe.aioo.openmoa.config.RHYTHM_FIXED
import pe.aioo.openmoa.config.RHYTHM_POSITION
import pe.aioo.openmoa.config.RHYTHM_TRANSPARENCY
import pe.aioo.openmoa.config.keyboardHaptics
import pe.aioo.openmoa.config.keyboardHeightPx
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.config.keyboardProfile
import pe.aioo.openmoa.stats.InputStatistics
import pe.aioo.openmoa.view.RhythmScore.Grade
import pe.aioo.openmoa.view.RhythmStyle.Phase
import pe.aioo.openmoa.view.RhythmStyle.Tier
import pe.aioo.openmoa.view.RhythmStyle as Style
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

internal class RhythmBar(private val anchor: View) : View(anchor.context) {
    val score = RhythmScore()
    private val points = NumberFormat.getIntegerInstance(Locale.US)
    private fun dp(value: Float) = value * resources.displayMetrics.density
    private val popup = PopupWindow(this, 0, dp(Style.POPUP_DP.toFloat()).roundToInt(), false).apply {
        isTouchable = false
        setIsLaidOutInScreen(true)
        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        animationStyle = 0
    }
    private var ink = RhythmInk(anchor)
    private var opacity = 1f
    private val prefs = context.keyboardPreferences
    private val clock = Handler(Looper.getMainLooper())
    private val advance = Runnable { updatePhase() }
    private var phase = Phase.CLOSED
    private var lastInput = 0L
    private var lastHit = 0L
    private var tierStart = 0L
    private var grade = Grade.KOOL
    private var digits = ""
    private var tier = Tier.BASE
    private var mainValue = ""
    private var unit = ""
    private var details = ""
    private val bounce = OvershootInterpolator(Style.OVERSHOOT_TENSION)
    private val scale = FloatValueHolder(1f)
    private val punch = SpringAnimation(scale).apply {
        spring = SpringForce(1f).apply {
            stiffness = Style.STRONG_STIFFNESS
            dampingRatio = Style.STRONG_DAMPING
        }
        minimumVisibleChange = DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE
        addUpdateListener { _, _, _ -> invalidate() }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ink = RhythmInk(anchor)
        invalidate()
    }

    fun hit(x: Float, y: Float, time: Long) {
        showHit(score.hit(x, y, time))
    }

    fun onHangul(before: String?, resolved: String?, after: String?) {
        score.hangul(before, resolved, after, SystemClock.uptimeMillis())
    }

    fun onDelete() {
        if (score.breakCombo(SystemClock.uptimeMillis())) showHit(Grade.BAD)
    }

    fun onSeparator() {
        val now = SystemClock.uptimeMillis()
        if (score.separator(now)) schedule(now)
    }

    private fun positionPopup() {
        opacity = 1f - prefs.getInt(RHYTHM_TRANSPARENCY, DEFAULT_RHYTHM_TRANSPARENCY).coerceIn(0, 100) / 100f
        val metrics = context.getSystemService(WindowManager::class.java).currentWindowMetrics
        val safe = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val bottom = metrics.bounds.bottom - safe.bottom
        val y = if (prefs.getBoolean(RHYTHM_FIXED, false)) {
            Style.screenTop(metrics.bounds.top + safe.top, bottom, popup.height,
                prefs.getInt(RHYTHM_POSITION, DEFAULT_RHYTHM_POSITION))
        } else {
            val center = if (anchor is KeyboardFrameLayout) {
                IntArray(2).also(anchor::getLocationOnScreen)[1] + anchor.firstRowCenter
            } else {
                // Settings can preview the first of five rows even with the IME closed.
                val height = context.keyboardHeightPx(context.keyboardProfile)
                bottom - height + height / 10
            }
            center - dp(Style.KEY_CENTER_DP).roundToInt()
        }
        if (popup.isShowing) popup.update(0, y, -1, -1)
        else {
            popup.width = metrics.bounds.width()
            popup.showAtLocation(anchor, Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, y)
        }
        invalidate()
    }

    private val endPreview = Runnable { popup.dismiss() }

    fun hidePopup() = popup.dismiss()

    fun preview() {
        positionPopup()
        clock.removeCallbacks(endPreview)
        clock.postDelayed(endPreview, 1400)
    }

    private fun showHit(result: Grade) {
        if (!popup.isShowing) positionPopup()
        lastHit = SystemClock.uptimeMillis()
        val wasActive = grade != Grade.BAD && grade != Grade.POOR && lastHit - lastInput < RhythmScore.COMBO_MS
        val motion = ValueAnimator.areAnimatorsEnabled()
        punch.cancel()
        grade = result
        if (motion && (grade == Grade.KOOL || grade == Grade.COOL)) {
            scale.value = Style.STRONG_START_SCALE
            punch.setStartValue(scale.value).setStartVelocity(0f).start()
        }

        val combo = score.combo
        tier = Style.tier(combo)
        if (combo >= 2) {
            digits = combo.toString()
            if (Style.isTierEntry(combo)) {
                tierStart = lastHit
                tierClick()
            }
        } else if (combo != 0 || !motion || !wasActive) {
            digits = ""
        }
        schedule(lastHit)
    }

    private fun tierClick() {
        if (!context.keyboardPreferences.keyboardHaptics) return
        val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        if (vibrator.areAllPrimitivesSupported(PRIMITIVE_CLICK)) {
            vibrator.vibrate(VibrationEffect.startComposition()
                .addPrimitive(PRIMITIVE_CLICK, Style.HAPTIC_TIER_SCALE).compose(),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        }
    }

    private fun schedule(now: Long) {
        clock.removeCallbacks(advance)
        lastInput = now
        updatePhase()
    }

    private fun updatePhase() {
        val next = Style.phaseAt(SystemClock.uptimeMillis() - lastInput)
        if (next == Phase.CLOSED) {
            phase = next
            popup.dismiss()
            return
        }
        if (next >= Phase.SPEED && phase < Phase.SPEED) {
            val speed = score.hangulSpeed
            val total = points.format(score.total)
            mainValue = if (speed > 0) speed.toString() else total
            unit = if (speed > 0) "타/분" else "점"
            details = (if (speed > 0) "${total}점  ·  " else "") + "MAX ${score.maxCombo}"
        }
        if (next >= Phase.DETAIL && phase < Phase.DETAIL) score.pause()
        phase = next
        invalidate()
        clock.postAtTime(advance, lastInput + next.untilMs)
    }

    private fun progress(elapsed: Long, duration: Long): Float {
        if (elapsed >= duration || !ValueAnimator.areAnimatorsEnabled()) return 1f
        postInvalidateOnAnimation()
        return elapsed.coerceAtLeast(0).toFloat() / duration
    }

    private inline fun Canvas.layer(opacity: Float, draw: Canvas.() -> Unit) {
        if (opacity <= 0f) return
        val saved = if (opacity >= 1f) save() else saveLayerAlpha(null, (opacity * 255).roundToInt())
        draw()
        restoreToCount(saved)
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val idle = now - lastInput
        val fading = phase == Phase.FADE || phase == Phase.CLOSING
        val fade = if (fading) progress(idle - (phase.untilMs - Style.FADE_MS), Style.FADE_MS) else 0f
        canvas.withSave {
            translate(width / 2f, 0f)
            layer(opacity * (1f - fade) * (1f - fade)) {
                when (phase) {
                    Phase.LIVE, Phase.FADE -> {
                        val motion = ValueAnimator.areAnimatorsEnabled()
                        val age = if (motion) now - tierStart else 0L
                        if (tier == Tier.RAINBOW) ink.moveRainbow(age)
                        if (motion && tier != Tier.BASE) {
                            if (tier == Tier.RAINBOW || age < Style.SHINE_MS) postInvalidateOnAnimation()
                            if (age < Style.BURST_MS) ink.burst(this, tier, age.toFloat() / Style.BURST_MS)
                        }
                        drawGrade(this, now - lastHit)
                        if (digits.isNotEmpty()) drawCombo(this, now - lastHit, if (motion) age else Style.SHINE_MS)
                    }
                    Phase.SPEED, Phase.DETAIL, Phase.CLOSING -> {
                        rise(idle - Style.SPEED_AT_MS) { ink.summary(this, mainValue, unit) }
                        if (phase != Phase.SPEED) rise(idle - RhythmScore.PAUSE_MS) { ink.details(this, details) }
                    }
                    Phase.CLOSED -> {
                        ink.grade(this, Grade.KOOL, 0f, Tier.GOLD)
                        ink.combo(this, "10", Tier.GOLD, Style.SHINE_MS)
                    }
                }
            }
        }
    }

    private inline fun Canvas.rise(elapsed: Long, draw: Canvas.() -> Unit) {
        val remaining = 1f - progress(elapsed, Style.SUMMARY_RISE_MS)
        layer(1f - remaining * remaining) {
            translate(0f, dp(Style.SUMMARY_RISE_DP) * remaining * remaining)
            draw()
        }
    }

    private fun drawGrade(canvas: Canvas, elapsed: Long) = canvas.withSave {
        val pivot = dp(Style.GRADE_ROW_DP * Style.GRADE_PIVOT_Y)
        var opacity = 1f
        var flash = 0f
        val size = when (grade) {
            Grade.KOOL, Grade.COOL -> {
                val remaining = 1f - progress(elapsed, Style.FLASH_MS)
                flash = remaining * remaining
                if (ValueAnimator.areAnimatorsEnabled()) scale.value else 1f
            }
            Grade.GOOD -> {
                val rise = bounce.getInterpolation(progress(elapsed, Style.WEAK_MS))
                translate(0f, dp(Style.WEAK_RISE_DP) * (1f - rise))
                opacity = Style.WEAK_START_ALPHA + (1f - Style.WEAK_START_ALPHA) * rise
                Style.WEAK_START_SCALE + (1f - Style.WEAK_START_SCALE) * rise
            }
            Grade.POOR, Grade.BAD -> {
                val stops = Style.SHAKE_DP
                val position = progress(elapsed, Style.SHAKE_MS) * stops.lastIndex
                val i = position.toInt().coerceAtMost(stops.lastIndex - 1)
                translate(dp(stops[i] + (stops[i + 1] - stops[i]) * (position - i)), 0f)
                val start = (1f - position).coerceAtLeast(0f)
                opacity = 1f - (1f - Style.SHAKE_START_ALPHA) * start
                1f + (Style.SHAKE_START_SCALE - 1f) * start
            }
        }
        scale(size, size, 0f, pivot)
        layer(opacity) { ink.grade(this, grade, flash, tier) }
    }

    private fun drawCombo(canvas: Canvas, elapsed: Long, age: Long) {
        val breaking = score.combo == 0
        val t = if (breaking) progress(elapsed, Style.BREAK_MS) else progress(elapsed, Style.COMBO_MS)
        val rise = if (breaking) 1f else bounce.getInterpolation(t)
        val opacity = if (breaking) 1f - t * t else Style.COMBO_START_ALPHA + (1f - Style.COMBO_START_ALPHA) * rise
        canvas.layer(opacity) {
            translate(0f, if (breaking) dp(Style.BREAK_DROP_DP) * t * t else dp(Style.WEAK_RISE_DP) * (1f - rise))
            val size = Style.COMBO_START_SCALE + (1f - Style.COMBO_START_SCALE) * rise
            scale(size, size, 0f, ink.comboPivot)
            ink.combo(this, digits, tier, age)
        }
    }

    fun dismiss() {
        if (anchor is KeyboardFrameLayout) InputStatistics(context).recordRhythm(score)
        clock.removeCallbacks(endPreview)
        clock.removeCallbacks(advance)
        punch.cancel()
        phase = Phase.CLOSED
        popup.dismiss()
    }
}
