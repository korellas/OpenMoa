package pe.aioo.openmoa.view

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import android.view.animation.PathInterpolator
import androidx.core.graphics.withSave
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.R
import pe.aioo.openmoa.view.RhythmScore.Grade
import pe.aioo.openmoa.view.RhythmStyle.Tier
import pe.aioo.openmoa.view.RhythmStyle as Style
import kotlin.math.ceil
import kotlin.math.roundToInt

internal class RhythmInk(anchor: View) {
    private val night = !MaterialColors.isColorLight(MaterialColors.getColor(anchor, R.attr.keyBackground))
    private val density = anchor.resources.displayMetrics.density
    private val font = anchor.resources.getFont(R.font.hanhoek_judge)
    private val shadow = Oklab.toArgb(Style.STICKER_SHADOW, Style.STICKER_SHADOW_ALPHA)
    private fun dp(value: Float) = value * density
    private fun text(size: Float, face: Typeface = font) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = face
        textSize = dp(size)
    }

    private val grades = Grade.entries.associateWith { GradeInk(it) }
    private val filtered = Paint(Paint.FILTER_BITMAP_FLAG)

    private inner class GradeInk(val grade: Grade) {
        val fill = text(Style.GRADE_SIZE_DP.getValue(grade)).apply {
            textSkewX = Style.SKEW_X
            letterSpacing = Style.GRADE_TRACKING_EM
        }
        val bounds = Rect().also { fill.getTextBounds(grade.name, 0, grade.name.length, it) }
        val x = -bounds.exactCenterX()
        val base = dp(Style.GRADE_BASE_DP) - bounds.bottom
        private val ink = Style.DARK.getValue(grade)
        private val padding = ceil(dp(ink.layers.last().radiusDp * 2)).toInt()

        // Rasterize the blur masks once. Hardware canvases do not reliably apply mask filters.
        val backdrop = Bitmap.createBitmap(bounds.width() + 2 * padding, bounds.height() + 2 * padding,
            Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            canvas.translate((padding - bounds.left).toFloat(), (padding - bounds.top).toFloat())
            val brush = Paint(fill)
            if (night) {
                for (layer in ink.layers.asReversed()) {
                    brush.color = Oklab.toArgb(ink.glow)
                    brush.alpha = layer.alpha
                    brush.maskFilter = BlurMaskFilter(dp(layer.radiusDp), BlurMaskFilter.Blur.NORMAL)
                    canvas.drawText(grade.name, 0f, 0f, brush)
                }
            } else {
                brush.color = shadow
                brush.maskFilter = BlurMaskFilter(dp(Style.STICKER_SHADOW_BLUR_DP), BlurMaskFilter.Blur.NORMAL)
                canvas.drawText(grade.name, 0f, dp(Style.STICKER_SHADOW_DY_DP), brush)
            }
            brush.maskFilter = null
            brush.style = Paint.Style.STROKE
            brush.strokeJoin = Paint.Join.ROUND
            brush.strokeWidth = dp(if (night) Style.DARK_RIM_DP else Style.STICKER_RIM_DP)
            brush.color = if (night) Oklab.toArgb(Style.darkRim(grade), Style.DARK_RIM_ALPHA) else Color.WHITE
            canvas.drawText(grade.name, 0f, 0f, brush)
        }
        val left = x + bounds.left - padding
        val top = base + bounds.top - padding

        val gradient: LinearGradient
        init {
            val stops = if (night) Oklab.gradient(ink.fill, ink.at)
                else Oklab.gradient(Style.LIGHT.getValue(grade), Style.LIGHT_FILL_AT)
            gradient = LinearGradient(0f, base + bounds.top, 0f, base + bounds.bottom,
                stops.colors, stops.positions, Shader.TileMode.CLAMP)
        }
    }

    fun grade(canvas: Canvas, result: Grade, flash: Float, tier: Tier) {
        val ink = grades.getValue(result)
        canvas.drawBitmap(ink.backdrop, ink.left, ink.top, filtered)
        ink.fill.shader = if (tier.colorsGrade(result)) rainbow else ink.gradient
        ink.fill.colorFilter = if (flash > 0f) flashes[(flash * flashes.lastIndex).roundToInt()] else null
        canvas.drawText(result.name, ink.x, ink.base, ink.fill)
    }

    private val number = text(Style.COMBO_DP).apply { textSkewX = Style.SKEW_X }
    private val tag = text(Style.COMBO_LABEL_DP).apply {
        letterSpacing = Style.COMBO_LABEL_TRACKING_EM
        color = Oklab.toArgb(if (night) Style.COMBO_LABEL_DARK else Style.COMBO_LABEL_LIGHT)
        setShadowLayer(dp(1f), 0f, 0f, if (night) Color.BLACK else Color.WHITE)
    }
    private val tagWidth = tag.measureText("COMBO")
    private val digitHeight = Rect().also { number.getTextBounds("0", 0, 1, it) }.height()
    private val comboBase = dp(Style.COMBO_TOP_DP) + digitHeight
    val comboPivot = comboBase - digitHeight * (1f - Style.COMBO_PIVOT_Y)
    private val rim = Paint(number).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(if (night) 1f else 2f)
        strokeJoin = Paint.Join.ROUND
        color = if (night) Color.BLACK else Color.WHITE
        if (!night) setShadowLayer(dp(2f), 0f, dp(1f), shadow)
    }
    private val tiers = Tier.entries.map { if (night) it.dark else it.light }
    private val glows = tiers.map { Oklab.toArgb(it, .5f) }
    private val colors = tiers.map { Oklab.toArgb(it) }
    private val sheen = tiers.map { base ->
        val peak = if (night) Oklch(.99f, .02f, base.h) else Oklch(.8f, .1f, base.h)
        Oklab.gradient(listOf(base, peak, base), floatArrayOf(0f, .5f, 1f), steps = 9).horizontal(Shader.TileMode.CLAMP)
    }
    private val spectrum = Oklab.hueLoop(if (night) Style.RAINBOW_DARK else Style.RAINBOW_LIGHT)
    private val rainbow = spectrum.horizontal(Shader.TileMode.REPEAT)
    private fun GradientStops.horizontal(mode: Shader.TileMode) = LinearGradient(0f, 0f, 1f, 0f, colors, positions, mode)
    private val matrix = Matrix()
    private val sweep = PathInterpolator(.3f, .6f, .3f, 1f)

    fun moveRainbow(age: Long) {
        val progress = (age % Style.RAINBOW_PERIOD_MS).toFloat() / Style.RAINBOW_PERIOD_MS
        val width = dp(Style.RAINBOW_WIDTH_DP)
        matrix.setScale(width, 1f)
        matrix.postTranslate(-width * (.5f + progress), 0f)
        rainbow.setLocalMatrix(matrix)
    }

    private val sparkle = Path().apply {
        moveTo(0f, -1f)
        quadTo(.12f, -.12f, 1f, 0f)
        quadTo(.12f, .12f, 0f, 1f)
        quadTo(-.12f, .12f, -1f, 0f)
        quadTo(-.12f, -.12f, 0f, -1f)
        close()
    }
    private val star = Paint(Paint.ANTI_ALIAS_FLAG)

    fun burst(canvas: Canvas, tier: Tier, progress: Float) {
        val remaining = 1f - progress
        val travel = 1f - remaining * remaining
        val count = when (tier) {
            Tier.BASE -> return
            Tier.PURPLE -> 2
            Tier.GOLD -> 3
            Tier.RAINBOW -> 4
        }
        for (side in -1..1 step 2) {
            for (i in 0 until count) {
                val color = if (tier == Tier.RAINBOW) spectrum.colors[i * 3 + side + 1] else colors[tier.ordinal]
                star.color = color
                star.alpha = (255 * remaining).roundToInt()
                star.setShadowLayer(dp(3f), 0f, 0f, if (night) color else Color.WHITE)
                val y = when (i) { 0 -> -18f; 1 -> 14f; 2 -> -2f; else -> 28f }
                val x = if (i == 2) 40f else 24f - i * 3f
                val size = dp((if (i == 0) 8f else 5f) * (1f + progress) * remaining)
                canvas.withSave {
                    translate(side * dp(64f + travel * x), dp(Style.GRADE_BASE_DP + y * (.5f + travel)))
                    rotate(side * 45f * progress)
                    scale(size, size)
                    drawPath(sparkle, star)
                }
            }
        }
    }

    fun combo(canvas: Canvas, digits: String, tier: Tier, tierMs: Long) {
        val width = number.measureText(digits)
        val left = -(width + dp(Style.COMBO_GAP_DP) + tagWidth) / 2
        val x = left + digitHeight * Style.SKEW_X / 2
        val flowing = tier == Tier.RAINBOW
        tag.shader = if (flowing) rainbow else null
        number.color = colors[tier.ordinal]
        number.shader = when {
            flowing -> rainbow
            tier != Tier.BASE && tierMs < Style.SHINE_MS -> {
                val progress = sweep.getInterpolation(tierMs.toFloat() / Style.SHINE_MS)
                matrix.setScale(width / 2, 1f)
                matrix.postTranslate(left + width * (1f - 1.5f * progress), 0f)
                sheen[tier.ordinal].apply { setLocalMatrix(matrix) }
            }
            else -> null
        }
        if (night) {
            rim.setShadowLayer(dp(if (tier == Tier.BASE) 3f else 6f), 0f, 0f,
                if (tier == Tier.BASE) Color.BLACK else glows[tier.ordinal])
        }
        canvas.drawText(digits, x, comboBase, rim)
        canvas.drawText(digits, x, comboBase, number)
        canvas.drawText("COMBO", left + width + dp(Style.COMBO_GAP_DP), comboBase, tag)
    }

    private val muted = Oklab.toArgb(if (night) Style.SUMMARY_MUTED_DARK else Style.SUMMARY_MUTED_LIGHT)
    private val average = text(Style.SUMMARY_DP).apply {
        color = Oklab.toArgb(if (night) Style.SUMMARY_DARK else Style.SUMMARY_LIGHT)
        setShadowLayer(dp(2f), 0f, dp(1f), if (night) Color.BLACK else shadow)
    }
    private val unit = text(Style.SUMMARY_UNIT_DP, Typeface.DEFAULT_BOLD).apply { color = muted }
    private val detail = text(Style.SUMMARY_DETAIL_DP, Typeface.DEFAULT).apply {
        color = muted
        textAlign = Paint.Align.CENTER
    }

    fun summary(canvas: Canvas, value: String, suffix: String) {
        val width = average.measureText(value)
        val left = -(width + dp(Style.SUMMARY_GAP_DP) + unit.measureText(suffix)) / 2
        canvas.drawText(value, left, dp(Style.SUMMARY_BASE_DP), average)
        canvas.drawText(suffix, left + width + dp(Style.SUMMARY_GAP_DP), dp(Style.SUMMARY_BASE_DP), unit)
    }

    fun details(canvas: Canvas, line: String) = canvas.drawText(line, 0f, dp(Style.DETAIL_BASE_DP), detail)

    private companion object {
        val flashes = Array(33) { i ->
            val factor = 1f + (Style.FLASH_BRIGHTNESS - 1f) * i / 32
            ColorMatrixColorFilter(ColorMatrix().apply { setScale(factor, factor, factor, 1f) })
        }
    }
}
