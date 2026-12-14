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
import android.os.VibrationEffect.Composition.PRIMITIVE_THUD
import android.os.VibratorManager
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.PopupWindow
import androidx.core.graphics.withSave
import androidx.core.view.doOnPreDraw
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import pe.aioo.openmoa.R
import pe.aioo.openmoa.config.DEFAULT_RHYTHM_POSITION
import pe.aioo.openmoa.config.DEFAULT_RHYTHM_TRANSPARENCY
import pe.aioo.openmoa.config.FIGHT_OVERLAY
import pe.aioo.openmoa.config.FIGHT_FIXED
import pe.aioo.openmoa.config.FIGHT_POSITION
import pe.aioo.openmoa.config.fighter
import pe.aioo.openmoa.config.RHYTHM_FIXED
import pe.aioo.openmoa.config.RHYTHM_POSITION
import pe.aioo.openmoa.config.RHYTHM_TRANSPARENCY
import pe.aioo.openmoa.config.keyboardHaptics
import pe.aioo.openmoa.config.keyboardHeightPx
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.config.keyboardProfile
import pe.aioo.openmoa.hangul.SwipeDirection
import pe.aioo.openmoa.stats.InputStatistics
import pe.aioo.openmoa.view.RhythmScore.Grade
import pe.aioo.openmoa.view.RhythmStyle.Phase
import pe.aioo.openmoa.view.RhythmStyle.Tier
import pe.aioo.openmoa.view.SentenceTally.Rank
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
    private lateinit var ink: RhythmInk
    private lateinit var stampInk: RhythmStampInk
    private var opacity = 1f
    private val prefs = context.keyboardPreferences
    val fighter = if (prefs.getBoolean(FIGHT_OVERLAY, false)) prefs.fighter else null
    private val arena = fighter?.let { FightArena(resources, it) }
    val fight = arena?.state
    private val anchorLocation = IntArray(2)
    private var anchorTop = 0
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
    private var sentence = SentenceTally()
    private var stamp: RhythmStamp? = null
    private var stampAt = 0L
    private val fadeStamp = Runnable { invalidate() }
    private val endStamp = Runnable {
        stamp = null
        phase = Phase.CLOSED
        popup.dismiss()
    }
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

    init {
        if (fight == null) {
            ink = RhythmInk(anchor)
            stampInk = RhythmStampInk(anchor)
        }
        else if (anchor is KeyboardFrameLayout) {
            anchor.doOnPreDraw {
                if (anchor.rhythmBar === this) positionPopup()
            }
            anchor.invalidate()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (fight == null) {
            ink = RhythmInk(anchor)
            stampInk = RhythmStampInk(anchor)
        }
        invalidate()
    }

    /** Judges the touch and returns its grade, so the key beam can share the color. */
    fun hit(x: Float, y: Float, time: Long, pointer: Int): Grade {
        if (fight == null) return score.hit(x, y, time).also(::showHit)
        val grade = RhythmScore.gradeAt(x, y)
        fight.press(grade, pointer)?.let(::play)
        return grade
    }

    fun onTyped(before: String, after: String, swipe: SwipeDirection?) {
        fight?.typed(before, after, swipe, SystemClock.uptimeMillis())?.let(::play)
    }

    private fun play(move: FightState.Move) {
        arena?.start(move, SystemClock.uptimeMillis())
        invalidate()
    }

    fun onHangul(before: String?, resolved: String?, after: String?) {
        if (fight == null) score.hangul(before, resolved, after, SystemClock.uptimeMillis())
    }

    fun onDelete() {
        if (fight != null) {
            fight.clearStep()
            play(FightState.Move.BAD)
        } else if (score.breakCombo(SystemClock.uptimeMillis())) showHit(Grade.BAD)
    }

    fun onSeparator() {
        fight?.clearStep()
        val now = SystemClock.uptimeMillis()
        if (fight == null && score.separator(now)) schedule(now)
    }

    /** Enter: stamps the sentence's rank when it had enough judgments, else acts as a separator. */
    fun onSentenceEnd() {
        val tally = sentence
        sentence = SentenceTally()
        if (fight != null || !tally.isStampable) {
            onSeparator()
            return
        }
        if (!popup.isShowing) positionPopup()
        val speed = score.hangulSpeed
        val meta = (if (speed > 0) "$speed 타/분  ·  " else "") + "MAX ${score.maxCombo}"
        stamp = RhythmStamp(tally, meta)
        stampAt = SystemClock.uptimeMillis()
        punch.cancel()
        clock.removeCallbacks(advance)
        clearStampTimers()
        clock.postAtTime(fadeStamp, stampAt + StampStyle.HOLD_MS)
        clock.postAtTime(endStamp, stampAt + StampStyle.HOLD_MS + Style.FADE_MS)
        stampHaptic(tally.rank)
        invalidate()
    }

    private fun clearStampTimers() {
        clock.removeCallbacks(fadeStamp)
        clock.removeCallbacks(endStamp)
    }

    private fun stampHaptic(rank: Rank) {
        if (!context.keyboardPreferences.keyboardHaptics) return
        val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        val thud = if (vibrator.areAllPrimitivesSupported(PRIMITIVE_THUD)) PRIMITIVE_THUD else PRIMITIVE_CLICK
        if (!vibrator.areAllPrimitivesSupported(thud)) return
        val effect = VibrationEffect.startComposition().addPrimitive(thud, StampStyle.HAPTIC_THUD_SCALE)
        if (rank <= Rank.A && vibrator.areAllPrimitivesSupported(PRIMITIVE_CLICK)) {
            effect.addPrimitive(PRIMITIVE_CLICK, StampStyle.HAPTIC_CLICK_SCALE, StampStyle.HAPTIC_CLICK_DELAY_MS)
        }
        vibrator.vibrate(effect.compose(), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
    }

    private fun positionPopup() {
        anchor.getLocationOnScreen(anchorLocation)
        anchorTop = anchorLocation[1]
        opacity = 1f - prefs.getInt(RHYTHM_TRANSPARENCY, DEFAULT_RHYTHM_TRANSPARENCY).coerceIn(0, 100) / 100f
        val metrics = context.getSystemService(WindowManager::class.java).currentWindowMetrics
        val safe = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val bottom = metrics.bounds.bottom - safe.bottom
        val fixed = prefs.getBoolean(if (fight != null) FIGHT_FIXED else RHYTHM_FIXED, false)
        val key = if (fight != null && !fixed && anchor is KeyboardFrameLayout)
            anchor.findViewById<View>(R.id.ssangjieutKey) else null
        arena?.centers?.fill(metrics.bounds.width() / 2f)
        val y = if (fixed) {
            Style.screenTop(metrics.bounds.top + safe.top, bottom, popup.height,
                prefs.getInt(if (fight != null) FIGHT_POSITION else RHYTHM_POSITION, DEFAULT_RHYTHM_POSITION))
        } else if (arena != null && key != null && key.isShown && key.height > 0) {
            val location = IntArray(2)
            val row = intArrayOf(R.id.ssangbieupKey, R.id.ssangjieutKey, R.id.ssangdigeutKey,
                R.id.ssanggiyeokKey, R.id.ssangsiotKey)
            row.forEachIndexed { index, id ->
                val cell = anchor.findViewById<View>(id) ?: key
                cell.getLocationOnScreen(location)
                arena.centers[index] = location[0] - metrics.bounds.left + cell.width / 2f
            }
            key.getLocationOnScreen(location)
            location[1] + key.height - popup.height
        } else if (arena != null && anchor !is KeyboardFrameLayout) {
            arena.centers.fill(metrics.bounds.width() * .35f)
            bottom - context.keyboardHeightPx(context.keyboardProfile) * 4 / 5 - popup.height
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

    fun placementChanged() {
        if (fight != null && popup.isShowing) positionPopup() else hidePopup()
    }

    fun preview() {
        positionPopup()
        if (fight != null) play(FightState.Move.MAX)
        clock.removeCallbacks(endPreview)
        clock.postDelayed(endPreview, 1400)
    }

    private fun showHit(result: Grade) {
        stamp = null
        clearStampTimers()
        sentence = sentence.add(result)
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
        if (next >= Phase.DETAIL && phase < Phase.DETAIL) {
            score.pause()
            sentence = SentenceTally()
        }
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
        if (arena != null) {
            // The IME window can finish moving after its first layout without resizing the keys.
            if (anchor is KeyboardFrameLayout && popup.isShowing) {
                anchor.getLocationOnScreen(anchorLocation)
                if (anchorLocation[1] != anchorTop) {
                    post { if (popup.isShowing) positionPopup() }
                    return
                }
            }
            val motion = ValueAnimator.areAnimatorsEnabled()
            canvas.layer(opacity) { arena.draw(this, width, height, now, motion) }
            if (motion && opacity > 0f && popup.isShowing) {
                if (arena.active(now)) postInvalidateOnAnimation()
                else postInvalidateDelayed(125)
            }
            return
        }
        stamp?.let {
            drawStamp(canvas, it, now - stampAt)
            return
        }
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

    private fun drawStamp(canvas: Canvas, current: RhythmStamp, elapsed: Long) {
        val fade = if (elapsed > StampStyle.HOLD_MS) progress(elapsed - StampStyle.HOLD_MS, Style.FADE_MS) else 0f
        canvas.withSave {
            translate(width / 2f, 0f)
            layer(opacity * (1f - fade) * (1f - fade)) {
                if (stampInk.draw(this, current, elapsed, ValueAnimator.areAnimatorsEnabled())) postInvalidateOnAnimation()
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
        if (fight == null && anchor is KeyboardFrameLayout) InputStatistics(context).recordRhythm(score)
        clock.removeCallbacks(endPreview)
        clock.removeCallbacks(advance)
        clearStampTimers()
        stamp = null
        sentence = SentenceTally()
        punch.cancel()
        phase = Phase.CLOSED
        popup.dismiss()
    }
}
