package pe.aioo.openmoa.view

import pe.aioo.openmoa.view.RhythmScore.Grade
import kotlin.math.roundToInt

/**
 * Design tokens for the rhythm judgment popup. Values match
 * guide/hanhoek-rhythm-judge-guide.html (sections 3 and 5) and tokens/rhythm-tokens.json.
 * Colors are OKLCH; build shaders with [Oklab.gradient], never by mixing sRGB directly.
 */
internal object RhythmStyle {
    class GlowLayer(val radiusDp: Float, val alpha: Int)
    class DarkInk(val fill: List<Oklch>, val at: FloatArray, val glow: Oklch, val layers: List<GlowLayer>)

    // Dark (Graphite): neon fill, 1dp rim, glow hugging the glyph.
    val DARK = mapOf(
        Grade.KOOL to DarkInk(
            listOf(Oklch(0.98f, 0.027f, 190f), Oklch(0.9f, 0.11f, 188f), Oklch(0.83f, 0.145f, 186f)),
            floatArrayOf(0.12f, 0.5f, 1f),
            glow = Oklch(0.84f, 0.146f, 188f),
            layers = listOf(GlowLayer(3f, 230), GlowLayer(10f, 97)),
        ),
        Grade.COOL to DarkInk(
            listOf(Oklch(0.97f, 0.013f, 255f), Oklch(0.85f, 0.075f, 256f), Oklch(0.71f, 0.15f, 258f)),
            floatArrayOf(0.12f, 0.5f, 1f),
            glow = Oklch(0.72f, 0.146f, 258f),
            layers = listOf(GlowLayer(3f, 230), GlowLayer(10f, 97)),
        ),
        Grade.GOOD to DarkInk(
            listOf(Oklch(0.98f, 0.031f, 95f), Oklch(0.9f, 0.128f, 90f), Oklch(0.83f, 0.155f, 80f)),
            floatArrayOf(0.12f, 0.55f, 1f),
            glow = Oklch(0.82f, 0.16f, 80f),
            layers = listOf(GlowLayer(3f, 128)),
        ),
        Grade.POOR to DarkInk(
            listOf(Oklch(0.95f, 0.028f, 55f), Oklch(0.75f, 0.15f, 50f)),
            floatArrayOf(0.12f, 1f),
            glow = Oklch(0.72f, 0.16f, 48f),
            layers = listOf(GlowLayer(3f, 115)),
        ),
        Grade.BAD to DarkInk(
            listOf(Oklch(0.95f, 0.024f, 10f), Oklch(0.74f, 0.162f, 10f), Oklch(0.65f, 0.22f, 12f)),
            floatArrayOf(0.12f, 0.55f, 1f),
            glow = Oklch(0.66f, 0.22f, 12f),
            layers = listOf(GlowLayer(4f, 153)),
        ),
    )

    // Light (Paper): a sticker on paper. Fill, 2.4dp white rim, warm shadow. No glow.
    val LIGHT_FILL_AT = floatArrayOf(0f, 0.55f, 1f)
    val LIGHT = mapOf(
        Grade.KOOL to listOf(Oklch(0.68f, 0.12f, 180f), Oklch(0.58f, 0.102f, 182f), Oklch(0.49f, 0.085f, 184f)),
        Grade.COOL to listOf(Oklch(0.64f, 0.15f, 262f), Oklch(0.54f, 0.18f, 265f), Oklch(0.45f, 0.18f, 267f)),
        Grade.GOOD to listOf(Oklch(0.74f, 0.15f, 78f), Oklch(0.65f, 0.14f, 70f), Oklch(0.56f, 0.125f, 62f)),
        Grade.POOR to listOf(Oklch(0.68f, 0.16f, 48f), Oklch(0.59f, 0.16f, 42f), Oklch(0.51f, 0.15f, 38f)),
        Grade.BAD to listOf(Oklch(0.64f, 0.2f, 12f), Oklch(0.55f, 0.21f, 12f), Oklch(0.47f, 0.188f, 10f)),
    )

    /** Dark rim: a near-black tone of the grade hue, alpha 0.95. */
    fun darkRim(grade: Grade): Oklch = Oklch(0.16f, 0.02f, DARK.getValue(grade).glow.h)
    const val DARK_RIM_ALPHA = .95f
    val STICKER_SHADOW = Oklch(0.38f, 0.04f, 60f)
    const val STICKER_SHADOW_ALPHA = 0.3f
    const val STICKER_SHADOW_DY_DP = 2f
    const val STICKER_SHADOW_BLUR_DP = 3f
    const val STICKER_RIM_DP = 2.4f
    const val DARK_RIM_DP = 1f

    val RAINBOW_DARK = Oklch(0.82f, 0.14f, 0f)
    val RAINBOW_LIGHT = Oklch(0.58f, 0.14f, 0f)
    val COMBO_LABEL_DARK = Oklch(0.85f, 0.012f, 260f)
    val COMBO_LABEL_LIGHT = Oklch(0.45f, 0.01f, 60f)
    val SUMMARY_DARK = Oklch(0.97f, 0.006f, 250f)
    val SUMMARY_LIGHT = Oklch(0.27f, 0.015f, 60f)
    val SUMMARY_MUTED_DARK = Oklch(0.77f, 0.02f, 260f)
    val SUMMARY_MUTED_LIGHT = Oklch(0.45f, 0.01f, 60f)

    enum class Tier(val threshold: Int, val dark: Oklch, val light: Oklch) {
        BASE(0, SUMMARY_DARK, SUMMARY_LIGHT),
        PURPLE(5, Oklch(.78f, .13f, 300f), Oklch(.5f, .18f, 298f)),
        GOLD(10, Oklch(.87f, .14f, 85f), Oklch(.58f, .124f, 70f)),
        RAINBOW(20, RAINBOW_DARK, RAINBOW_LIGHT);

        fun colorsGrade(grade: Grade) = this == RAINBOW && (grade == Grade.KOOL || grade == Grade.COOL)
    }

    fun tier(combo: Int) = Tier.entries.last { combo >= it.threshold }
    fun isTierEntry(combo: Int) = combo > 0 && tier(combo).threshold == combo

    // Type and layout (dp).
    val GRADE_SIZE_DP = mapOf(Grade.KOOL to 34f, Grade.COOL to 32f, Grade.GOOD to 28f, Grade.POOR to 26f, Grade.BAD to 26f)
    const val COMBO_DP = 22f
    const val COMBO_LABEL_DP = 11f
    const val COMBO_LABEL_TRACKING_EM = 0.22f
    const val COMBO_GAP_DP = 4f
    const val SUMMARY_DP = 32f
    const val SUMMARY_UNIT_DP = 13f
    const val SUMMARY_DETAIL_DP = 12f
    const val SKEW_X = -0.18f
    const val POPUP_DP = 84
    fun screenTop(top: Int, bottom: Int, popupHeight: Int, percent: Int): Int {
        val travel = (bottom - top - popupHeight).coerceAtLeast(0)
        return top + (travel * (percent.coerceIn(0, 100) / 100f)).roundToInt()
    }
    const val GRADE_ROW_DP = 46
    const val GRADE_BASE_DP = 38f
    const val KEY_CENTER_DP = GRADE_BASE_DP + 10f
    const val COMBO_TOP_DP = KEY_CENTER_DP + 10f
    const val GRADE_TRACKING_EM = .01f
    const val SUMMARY_BASE_DP = GRADE_BASE_DP
    const val DETAIL_BASE_DP = COMBO_TOP_DP + SUMMARY_DETAIL_DP
    const val SUMMARY_GAP_DP = 5f
    const val GRADE_PIVOT_Y = 0.8f
    const val COMBO_PIVOT_Y = 0.9f

    // Motion.
    const val STRONG_START_SCALE = 1.32f
    const val STRONG_STIFFNESS = 700f
    const val STRONG_DAMPING = 0.42f
    const val FLASH_MS = 170L
    const val FLASH_BRIGHTNESS = 2.4f
    const val WEAK_START_ALPHA = .4f
    const val SHAKE_START_SCALE = 1.1f
    const val SHAKE_START_ALPHA = .5f
    const val COMBO_START_ALPHA = .55f
    const val SUMMARY_RISE_DP = 5f
    const val SUMMARY_RISE_MS = 200L
    const val WEAK_START_SCALE = 0.8f
    const val WEAK_RISE_DP = 6f
    const val WEAK_MS = 210L
    const val COMBO_START_SCALE = 0.72f
    const val COMBO_MS = 220L
    const val OVERSHOOT_TENSION = 2f
    const val SHAKE_MS = 200L
    val SHAKE_DP = floatArrayOf(0f, -4f, 3f, -1.5f, 0f)
    const val BREAK_MS = 160L
    const val BREAK_DROP_DP = 7f
    const val BURST_MS = 360L
    const val RAINBOW_WIDTH_DP = 92f
    const val SHINE_MS = 560L
    const val RAINBOW_PERIOD_MS = 2000L
    const val HAPTIC_TIER_SCALE = 0.6f

    // Timing after the last input. RhythmScore.COMBO_MS / PAUSE_MS stay as they are.
    const val HOLD_MS = 600L
    const val FADE_MS = 220L
    const val SPEED_AT_MS = HOLD_MS + FADE_MS
    const val CLOSE_AT_MS = 3600L

    enum class Phase(val untilMs: Long) {
        LIVE(HOLD_MS), FADE(SPEED_AT_MS), SPEED(RhythmScore.PAUSE_MS),
        DETAIL(CLOSE_AT_MS - FADE_MS), CLOSING(CLOSE_AT_MS), CLOSED(Long.MAX_VALUE)
    }

    fun phaseAt(idleMs: Long) = Phase.entries.first { idleMs < it.untilMs }
}
