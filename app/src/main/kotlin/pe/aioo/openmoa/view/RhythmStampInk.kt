package pe.aioo.openmoa.view

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import android.view.animation.PathInterpolator
import androidx.core.graphics.withSave
import pe.aioo.openmoa.R
import pe.aioo.openmoa.view.SentenceTally.Badge
import pe.aioo.openmoa.view.SentenceTally.Rank
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import pe.aioo.openmoa.view.RhythmStyle as Style

/** What the stamp shows. Built once on Enter, so drawing allocates nothing. */
internal class RhythmStamp(val tally: SentenceTally, val meta: String) {
    val rank: Rank = tally.rank
    val badge: Badge? = tally.badge
    val percent: String = String.format(Locale.US, "%.1f%%", floor(tally.score * 10) / 10)
}

/** Tokens for the sentence rank stamp. Sizes in dp, times in ms. */
internal object StampStyle {
    const val RANK_DP = 54f
    const val RANK_SLACK_DP = 8f
    const val PERCENT_DP = 17f
    const val BADGE_DP = 11f
    const val BADGE_TRACKING_EM = .12f
    const val META_DP = 11.5f
    const val GAP_DP = 12f
    const val LINE_GAP_DP = 8f
    const val COLUMN_MIN_DP = 132f
    const val BAR_W_DP = 132f
    const val BAR_H_DP = 4f
    const val CENTER_Y_DP = Style.POPUP_DP / 2f
    const val PERCENT_BASE_DP = -6f
    const val BAR_TOP_DP = 2f
    const val META_BASE_DP = 20f

    const val STAMP_MS = 260L
    const val FLOP_MS = 320L
    const val JOLT_MS = 300L
    const val JOLT_DP = 2f
    const val LINE_DELAY_MS = 140L
    const val BAR_DELAY_MS = 200L
    const val BAR_MS = 360L
    const val META_DELAY_MS = 260L
    const val SLIDE_MS = 220L
    const val SLIDE_DP = 8f
    const val HOLD_MS = 2100L
    const val ANIMATION_MS = META_DELAY_MS + SLIDE_MS
    const val HAPTIC_THUD_SCALE = .8f
    const val HAPTIC_CLICK_SCALE = .6f
    const val HAPTIC_CLICK_DELAY_MS = 140

    // S has its own gold; A–F borrow their grade's ink (SentenceTally.Rank.ink).
    val S_DARK = Style.DarkInk(
        listOf(Oklch(.99f, .04f, 95f), Oklch(.9f, .14f, 88f), Oklch(.79f, .155f, 70f)),
        floatArrayOf(.08f, .5f, 1f),
        glow = Oklch(.84f, .15f, 82f),
        layers = listOf(Style.GlowLayer(3f, 230), Style.GlowLayer(12f, 102)),
    )
    val S_LIGHT = listOf(Oklch(.74f, .15f, 82f), Oklch(.64f, .14f, 72f), Oklch(.55f, .125f, 62f))
    val BAR_TRACK_DARK = Oklch(1f, 0f, 0f)
    const val BAR_TRACK_DARK_ALPHA = .1f
    val BAR_TRACK_LIGHT = Oklch(.38f, .04f, 60f)
    const val BAR_TRACK_LIGHT_ALPHA = .12f

    // Keyframes: STAMP slams down and tilts, FLOP (rank F) drops from above and sags.
    val STAMP_AT = floatArrayOf(0f, .45f, .7f, 1f)
    val STAMP_SCALE = floatArrayOf(2.3f, .9f, 1.05f, 1f)
    val STAMP_ROTATE = floatArrayOf(-16f, -7f, -7f, -7f)
    val FLOP_AT = floatArrayOf(0f, .55f, .75f, 1f)
    val FLOP_DROP_DP = floatArrayOf(-18f, 2f, -1f, 0f)
    val FLOP_ROTATE = floatArrayOf(4f, -14f, -10f, -12f)
    val APPEAR = floatArrayOf(0f, 1f, 1f, 1f)
    val JOLT_AT = floatArrayOf(0f, .36f, .48f, 1f)
    val JOLT = floatArrayOf(0f, 0f, 1f, 0f)

    /** Piecewise linear value at [t] (0–1) through ([at], [values]). */
    fun keyframe(t: Float, at: FloatArray, values: FloatArray): Float {
        require(at.size == values.size && at.size >= 2) { "Keyframes need matching times and values" }
        if (t <= at.first()) return values.first()
        for (i in 1 until at.size) {
            if (t <= at[i]) {
                val span = at[i] - at[i - 1]
                val local = if (span > 0f) (t - at[i - 1]) / span else 1f
                return values[i - 1] + (values[i] - values[i - 1]) * local
            }
        }
        return values.last()
    }
}

/** Draws the rank stamp in RhythmBar's popup. The canvas origin is the popup's top center. */
internal class RhythmStampInk(anchor: View) {
    private val night = KeyBeam.isNight(anchor)
    private val density = anchor.resources.displayMetrics.density
    private val font = anchor.resources.getFont(R.font.hanhoek_judge)
    private val shadow = Oklab.toArgb(Style.STICKER_SHADOW, Style.STICKER_SHADOW_ALPHA)
    private val ease = PathInterpolator(.3f, .7f, .3f, 1f)
    private val settle = PathInterpolator(.2f, .8f, .3f, 1f)
    private val filtered = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private fun dp(value: Float) = value * density
    private fun text(size: Float, face: Typeface = font) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = face
        textSize = dp(size)
    }

    private val spectrum = Oklab.hueLoop(if (night) Style.RAINBOW_DARK else Style.RAINBOW_LIGHT)
    private val rainbow = LinearGradient(0f, 0f, 1f, 0f, spectrum.colors, spectrum.positions, Shader.TileMode.REPEAT)

    private inner class RankInk(rank: Rank) {
        val label = rank.name
        val fill = text(StampStyle.RANK_DP).apply { textSkewX = Style.SKEW_X }
        val bounds = Rect().also { fill.getTextBounds(label, 0, label.length, it) }
        private val dark = rank.ink?.let { Style.DARK.getValue(it) } ?: StampStyle.S_DARK
        private val padding = ceil(dp(dark.layers.last().radiusDp * 2)).toInt()
        val gradient: LinearGradient
        val backdrop: Bitmap

        init {
            // Glyph centered on the origin so the stamp can scale and rotate around its middle.
            val top = -bounds.height() / 2f
            val stops = if (night) Oklab.gradient(dark.fill, dark.at)
                else Oklab.gradient(rank.ink?.let { Style.LIGHT.getValue(it) } ?: StampStyle.S_LIGHT, Style.LIGHT_FILL_AT)
            gradient = LinearGradient(0f, top, 0f, -top, stops.colors, stops.positions, Shader.TileMode.CLAMP)
            // Rasterize glow or sticker once: hardware canvases do not reliably apply mask filters.
            backdrop = Bitmap.createBitmap(bounds.width() + 2 * padding, bounds.height() + 2 * padding, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(backdrop)
            canvas.translate((padding - bounds.left).toFloat(), (padding - bounds.top).toFloat())
            val brush = Paint(fill)
            if (night) {
                for (layer in dark.layers.asReversed()) {
                    brush.color = Oklab.toArgb(dark.glow)
                    brush.alpha = layer.alpha
                    brush.maskFilter = BlurMaskFilter(dp(layer.radiusDp), BlurMaskFilter.Blur.NORMAL)
                    canvas.drawText(label, 0f, 0f, brush)
                }
            } else {
                brush.color = shadow
                brush.maskFilter = BlurMaskFilter(dp(Style.STICKER_SHADOW_BLUR_DP), BlurMaskFilter.Blur.NORMAL)
                canvas.drawText(label, 0f, dp(Style.STICKER_SHADOW_DY_DP), brush)
            }
            brush.maskFilter = null
            brush.style = Paint.Style.STROKE
            brush.strokeJoin = Paint.Join.ROUND
            brush.strokeWidth = dp(if (night) Style.DARK_RIM_DP else Style.STICKER_RIM_DP)
            brush.color = if (night) Oklab.toArgb(Oklch(.16f, .02f, dark.glow.h), Style.DARK_RIM_ALPHA) else Color.WHITE
            canvas.drawText(label, 0f, 0f, brush)
        }

        val x = -bounds.exactCenterX()
        val y = -bounds.exactCenterY()
        val left = x + bounds.left - padding
        val top = y + bounds.top - padding
        val width = bounds.width() + dp(StampStyle.RANK_SLACK_DP)
    }

    private val ranks = Rank.entries.associateWith { RankInk(it) }

    private val percent = text(StampStyle.PERCENT_DP).apply {
        textSkewX = Style.SKEW_X
        color = Oklab.toArgb(if (night) Style.SUMMARY_DARK else Style.SUMMARY_LIGHT)
        setShadowLayer(dp(if (night) 2f else 1.5f), 0f, if (night) 0f else dp(.5f), if (night) Color.BLACK else Color.WHITE)
    }
    private val gold = Oklab.toArgb(if (night) Style.Tier.GOLD.dark else Style.Tier.GOLD.light)
    private val badge = text(StampStyle.BADGE_DP).apply {
        textSkewX = Style.SKEW_X
        letterSpacing = StampStyle.BADGE_TRACKING_EM
        setShadowLayer(dp(if (night) 4f else 1.5f), 0f, 0f, if (night) Oklab.toArgb(Style.Tier.GOLD.dark, .5f) else Color.WHITE)
    }
    private val meta = text(StampStyle.META_DP, Typeface.DEFAULT).apply {
        color = Oklab.toArgb(if (night) Style.SUMMARY_MUTED_DARK else Style.SUMMARY_MUTED_LIGHT)
        if (night) setShadowLayer(dp(1f), 0f, 0f, Color.BLACK)
    }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) Oklab.toArgb(StampStyle.BAR_TRACK_DARK, StampStyle.BAR_TRACK_DARK_ALPHA)
            else Oklab.toArgb(StampStyle.BAR_TRACK_LIGHT, StampStyle.BAR_TRACK_LIGHT_ALPHA)
    }
    private val segment = Paint(Paint.ANTI_ALIAS_FLAG)
    private val segmentColors = RhythmScore.Grade.entries.map { grade ->
        Oklab.toArgb(if (night) Style.DARK.getValue(grade).glow else Style.LIGHT.getValue(grade)[1])
    }

    private fun phase(elapsed: Long, delay: Long, duration: Long, motion: Boolean): Float {
        if (!motion) return 1f
        val t = ((elapsed - delay).toFloat() / duration).coerceIn(0f, 1f)
        return settle.getInterpolation(t)
    }

    private fun moveRainbow(elapsed: Long, width: Float) {
        val progress = (elapsed % Style.RAINBOW_PERIOD_MS).toFloat() / Style.RAINBOW_PERIOD_MS
        matrix.setScale(width, 1f)
        matrix.postTranslate(-width * (.5f + progress), 0f)
        rainbow.setLocalMatrix(matrix)
    }

    /** Returns true while it still needs frames: the entry motion, or the ALL KOOL rainbow. */
    fun draw(canvas: Canvas, stamp: RhythmStamp, elapsed: Long, motion: Boolean): Boolean {
        val ink = ranks.getValue(stamp.rank)
        val allKool = stamp.badge == Badge.ALL_KOOL
        val label = stamp.badge?.label
        val percentWidth = percent.measureText(stamp.percent)
        val badgeWidth = label?.let { badge.measureText(it) + dp(StampStyle.LINE_GAP_DP) } ?: 0f
        val column = maxOf(dp(StampStyle.COLUMN_MIN_DP), percentWidth + badgeWidth)
        val left = -(ink.width + dp(StampStyle.GAP_DP) + column) / 2
        val cy = dp(StampStyle.CENTER_Y_DP)
        val columnX = left + ink.width + dp(StampStyle.GAP_DP)
        if (allKool && motion) moveRainbow(elapsed, dp(StampStyle.BAR_W_DP))

        canvas.withSave {
            if (motion) {
                val jolt = StampStyle.keyframe((elapsed.toFloat() / StampStyle.JOLT_MS).coerceIn(0f, 1f), StampStyle.JOLT_AT, StampStyle.JOLT)
                translate(0f, dp(StampStyle.JOLT_DP) * jolt)
            }
            drawRank(this, ink, allKool, left + ink.width / 2, cy, elapsed, motion, stamp.rank == Rank.F)
            drawColumn(this, stamp, columnX, cy, percentWidth, elapsed, motion)
        }
        return motion && (elapsed < StampStyle.ANIMATION_MS || allKool)
    }

    private fun drawRank(canvas: Canvas, ink: RankInk, allKool: Boolean, cx: Float, cy: Float,
                         elapsed: Long, motion: Boolean, isFlop: Boolean) = canvas.withSave {
        val duration = if (isFlop) StampStyle.FLOP_MS else StampStyle.STAMP_MS
        val t = if (motion) ease.getInterpolation((elapsed.toFloat() / duration).coerceIn(0f, 1f)) else 1f
        val at = if (isFlop) StampStyle.FLOP_AT else StampStyle.STAMP_AT
        val scale = if (isFlop) 1f else StampStyle.keyframe(t, at, StampStyle.STAMP_SCALE)
        val rotate = StampStyle.keyframe(t, at, if (isFlop) StampStyle.FLOP_ROTATE else StampStyle.STAMP_ROTATE)
        val drop = if (isFlop) dp(StampStyle.keyframe(t, at, StampStyle.FLOP_DROP_DP)) else 0f
        val alpha = StampStyle.keyframe(t, at, StampStyle.APPEAR)
        translate(cx, cy + drop)
        rotate(rotate)
        scale(scale, scale)
        filtered.alpha = (255 * alpha).roundToInt()
        drawBitmap(ink.backdrop, ink.left, ink.top, filtered)
        ink.fill.shader = if (allKool) rainbow else ink.gradient
        ink.fill.alpha = (255 * alpha).roundToInt()
        drawText(ink.label, ink.x, ink.y, ink.fill)
    }

    private fun drawColumn(canvas: Canvas, stamp: RhythmStamp, x: Float, cy: Float, percentWidth: Float,
                           elapsed: Long, motion: Boolean) {
        val line = phase(elapsed, StampStyle.LINE_DELAY_MS, StampStyle.SLIDE_MS, motion)
        canvas.withSave {
            translate(-dp(StampStyle.SLIDE_DP) * (1f - line), 0f)
            val alpha = (255 * line).roundToInt()
            val base = cy + dp(StampStyle.PERCENT_BASE_DP)
            percent.alpha = alpha
            drawText(stamp.percent, x, base, percent)
            stamp.badge?.let {
                badge.shader = if (it == Badge.ALL_KOOL) rainbow else null
                badge.color = gold
                badge.alpha = alpha
                drawText(it.label, x + percentWidth + dp(StampStyle.LINE_GAP_DP), base, badge)
            }
        }
        val bar = phase(elapsed, StampStyle.BAR_DELAY_MS, StampStyle.BAR_MS, motion)
        val top = cy + dp(StampStyle.BAR_TOP_DP)
        val height = dp(StampStyle.BAR_H_DP)
        val radius = height / 2
        val full = dp(StampStyle.BAR_W_DP)
        canvas.drawRoundRect(x, top, x + full, top + height, radius, radius, track)
        if (bar > 0f) canvas.withSave {
            clipRect(x, top, x + full * bar, top + height)
            var start = x
            val hits = stamp.tally.hits.coerceAtLeast(1)
            RhythmScore.Grade.entries.forEachIndexed { i, grade ->
                val share = stamp.tally.count(grade).toFloat() / hits
                if (share <= 0f) return@forEachIndexed
                segment.color = segmentColors[i]
                drawRect(start, top, start + full * share, top + height, segment)
                start += full * share
            }
        }
        val metaPhase = phase(elapsed, StampStyle.META_DELAY_MS, StampStyle.SLIDE_MS, motion)
        meta.alpha = (255 * metaPhase).roundToInt()
        canvas.drawText(stamp.meta, x - dp(StampStyle.SLIDE_DP) * (1f - metaPhase), cy + dp(StampStyle.META_BASE_DP), meta)
    }
}
