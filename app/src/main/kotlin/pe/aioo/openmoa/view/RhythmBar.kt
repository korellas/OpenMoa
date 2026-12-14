package pe.aioo.openmoa.view

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import pe.aioo.openmoa.config.keyboardPreferences
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

internal class RhythmBar(private val anchor: KeyboardFrameLayout) : FrameLayout(anchor.context) {
    private val score = RhythmScore()
    private val points = NumberFormat.getIntegerInstance(Locale.US)
    private val bounce = OvershootInterpolator(1.3f)
    private val popup = PopupWindow(this, 0, dp(48), false).apply {
        isTouchable = false
        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        animationStyle = 0
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private val outline = Paint()
    private fun label(size: Int, italic: Boolean = false) = object : TextView(context) {
        override fun onDraw(canvas: Canvas) {
            outline.set(paint)
            outline.shader = null
            outline.clearShadowLayer()
            outline.color = 0xe61a1626.toInt()
            outline.style = Paint.Style.STROKE
            outline.strokeJoin = Paint.Join.ROUND
            outline.strokeWidth = dp(2).toFloat()
            canvas.drawText(text.toString(), totalPaddingLeft + layout.getLineLeft(0), baseline.toFloat(), outline)
            super.onDraw(canvas)
        }
    }.apply {
        gravity = Gravity.CENTER
        includeFontPadding = false
        setSingleLine()
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size.toFloat())
        setTextColor(Color.WHITE)
        setShadowLayer(dp(2).toFloat(), 0f, 1f, Color.BLACK)
        typeface = Typeface.create(Typeface.DEFAULT, if (italic) 900 else 700, italic)
        fontFeatureSettings = "tnum"
    }

    private val grade = label(24, true)
    private val combo = label(29, true).apply {
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setHorizontallyScrolling(false)
    }
    private val comboGroup = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        addView(combo, LinearLayout.LayoutParams(-2, -1))
        addView(label(10, true).apply { text = "COMBO" },
            LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(5) })
        alpha = 0f
    }
    private val total = label(17).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
    private val finalScore = label(21, true)
    private val details = label(12)
    private val summary = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(finalScore, -1, dp(22))
        addView(details, -1, dp(15))
        visibility = INVISIBLE
    }

    init {
        val live = LinearLayout(context).apply {
            clipChildren = false
            addView(grade, dp(94), -1)
            addView(comboGroup, dp(106), -1)
        }
        addView(live, LayoutParams(dp(200), dp(38), Gravity.CENTER))
        addView(total, LayoutParams(-2, dp(38), Gravity.CENTER_VERTICAL))
        addView(summary, LayoutParams(-1, dp(38), Gravity.CENTER))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val end = minOf(width - dp(8), width / 2 + dp(194))
        total.offsetLeftAndRight(end - total.right)
        total.alpha = if (total.left >= width / 2 + dp(100)) 1f else 0f
    }

    private fun pop(view: View) {
        view.animate().cancel()
        val animate = ValueAnimator.areAnimatorsEnabled()
        view.scaleX = if (animate) .62f else 1f
        view.scaleY = view.scaleX
        view.translationY = if (animate) dp(9).toFloat() else 0f
        view.alpha = if (animate) .55f else 1f
        if (animate) view.animate().scaleX(1f).scaleY(1f).translationY(0f).alpha(1f)
            .setInterpolator(bounce).setDuration(130).start()
    }

    private fun showCombo(count: Int) {
        comboGroup.animate().cancel()
        if (count < 2) {
            if (count == 0 && comboGroup.alpha > 0 && ValueAnimator.areAnimatorsEnabled()) {
                comboGroup.animate().translationY(dp(8).toFloat()).alpha(0f).setInterpolator(null).setDuration(150).start()
            } else comboGroup.alpha = 0f
            return
        }
        pop(comboGroup)
        val digits = count.toString()
        combo.setTextSize(TypedValue.COMPLEX_UNIT_DIP, minOf(29f, 100f / digits.length))
        combo.text = digits
        val glow = when {
            count < 10 -> Color.WHITE
            count < 30 -> 0xff00ebdb.toInt()
            count < 50 -> 0xffb378ff.toInt()
            count < 100 -> 0xffffbe26.toInt()
            else -> 0xffff69b4.toInt()
        }
        combo.setTextColor(ColorUtils.blendARGB(glow, Color.WHITE, .22f))
        combo.setShadowLayer(dp(3).toFloat(), 0f, 0f, ColorUtils.blendARGB(glow, Color.BLACK, .72f))
        combo.paint.shader = if (count < 100) null else LinearGradient(
            0f, 0f, combo.paint.measureText(digits), 0f,
            intArrayOf(0xffff7096.toInt(), 0xffffdb58.toInt(), 0xff54ffdb.toInt(), 0xffba92ff.toInt()),
            null, Shader.TileMode.CLAMP)
    }

    private val fade = Runnable {
        if (ValueAnimator.areAnimatorsEnabled()) {
            animate().alpha(0f).setDuration(150).start()
        } else alpha = 0f
    }
    private val close = Runnable { popup.dismiss() }

    private fun showFor(duration: Long) {
        removeCallbacks(close)
        removeCallbacks(fade)
        animate().cancel()
        alpha = 1f
        if (!popup.isShowing) {
            popup.width = anchor.width
            val style = KeyPopupStyle(anchor)
            val preview = if (context.keyboardPreferences.getBoolean("gesturePreview", true)) style.rowHeight else 0
            popup.showAsDropDown(anchor, 0, -anchor.height - popup.height - preview - style.gap, Gravity.LEFT)
        }
        postDelayed(fade, duration)
    }

    private val pause = Runnable {
        grade.alpha = 0f
        comboGroup.alpha = 0f
        total.visibility = INVISIBLE
        finalScore.text = total.text
        val speed = if (score.speed == 0) "" else "  ·  ${score.speed}타/분"
        details.text = "최대 ${score.maxCombo}콤보  ·  타점 ${score.accuracy}%$speed"
        summary.visibility = VISIBLE
        score.pause()
        showFor(1400)
        postDelayed(close, 1600)
    }

    fun hit(x: Float, y: Float, time: Long) {
        showHit(score.hit(x, y, time))
    }

    fun onDelete() {
        if (score.breakCombo(SystemClock.uptimeMillis())) showHit(RhythmScore.Grade.BAD)
    }

    fun onSeparator() {
        if (score.separator(SystemClock.uptimeMillis())) scheduleSummary()
    }

    private fun showHit(result: RhythmScore.Grade) {
        val glow = when (result) {
            RhythmScore.Grade.KOOL -> 0xff00ebdb.toInt()
            RhythmScore.Grade.COOL -> 0xff448aff.toInt()
            RhythmScore.Grade.GOOD -> 0xffffbf00.toInt()
            RhythmScore.Grade.POOR -> 0xffff702e.toInt()
            RhythmScore.Grade.BAD -> 0xffff2466.toInt()
        }
        showFor(280)
        grade.text = result.name
        grade.setTextColor(ColorUtils.blendARGB(glow, Color.WHITE, .42f))
        grade.setShadowLayer(dp(3).toFloat(), 0f, 0f, ColorUtils.blendARGB(glow, Color.BLACK, .65f))
        pop(grade)
        summary.visibility = INVISIBLE
        showCombo(score.combo)
        total.text = points.format(score.total)
        total.visibility = VISIBLE
        scheduleSummary()
    }

    private fun scheduleSummary() {
        removeCallbacks(pause)
        postDelayed(pause, RhythmScore.PAUSE_MS)
    }

    fun dismiss() {
        removeCallbacks(close)
        removeCallbacks(fade)
        removeCallbacks(pause)
        grade.animate().cancel()
        animate().cancel()
        comboGroup.animate().cancel()
        popup.dismiss()
    }
}
