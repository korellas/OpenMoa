package pe.aioo.openmoa.view

import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A color in OKLCH: lightness [l] 0–1, chroma [c] about 0–0.4, hue [h] in degrees.
 * Pick colors here; mix them in OKLab (Björn Ottosson, 2020).
 */
internal data class Oklch(val l: Float, val c: Float, val h: Float)

/** Colors and positions ready for `android.graphics.LinearGradient`. */
internal class GradientStops(val colors: IntArray, val positions: FloatArray)

/**
 * OKLab ↔ sRGB conversion without Android dependencies, so it runs in JVM unit tests.
 *
 * `LinearGradient` only interpolates in sRGB. [gradient] samples the OKLab path densely
 * enough that the sRGB segments between samples stay visually on that path.
 */
internal object Oklab {
    const val DEFAULT_STEPS = 8
    const val RAINBOW_STEPS = 13

    fun toArgb(color: Oklch, alpha: Float = 1f): Int =
        labToArgb(color.l, color.c * cosDeg(color.h), color.c * sinDeg(color.h), alpha)

    /**
     * Mixes [stops] in OKLab at relative positions [at] (0–1, ascending) and returns
     * [steps] evenly spaced sRGB stops covering the same range.
     */
    fun gradient(stops: List<Oklch>, at: FloatArray, steps: Int = DEFAULT_STEPS): GradientStops {
        require(stops.size >= 2) { "A gradient needs at least two stops, got ${stops.size}" }
        require(stops.size == at.size) { "stops (${stops.size}) and positions (${at.size}) must match" }
        require(steps >= 2) { "steps must be at least 2, got $steps" }
        require(at.toList().zipWithNext().all { (a, b) -> a < b }) { "positions must ascend: ${at.toList()}" }

        val labs = stops.map { floatArrayOf(it.l, it.c * cosDeg(it.h), it.c * sinDeg(it.h)) }
        val positions = FloatArray(steps) { at.first() + (at.last() - at.first()) * it / (steps - 1) }
        val colors = IntArray(steps) { index -> mixAt(labs, at, positions[index]) }
        return GradientStops(colors, positions)
    }

    /** A full turn of the hue wheel at constant lightness and chroma, for the rainbow tier. */
    fun hueLoop(base: Oklch, steps: Int = RAINBOW_STEPS): GradientStops {
        require(steps >= 2) { "steps must be at least 2, got $steps" }
        val positions = FloatArray(steps) { it / (steps - 1f) }
        val colors = IntArray(steps) { toArgb(base.copy(h = base.h + 360f * positions[it])) }
        return GradientStops(colors, positions)
    }

    private fun mixAt(labs: List<FloatArray>, at: FloatArray, position: Float): Int {
        val segment = (1 until at.size).firstOrNull { position <= at[it] } ?: at.lastIndex
        val from = labs[segment - 1]
        val to = labs[segment]
        val t = ((position - at[segment - 1]) / (at[segment] - at[segment - 1])).coerceIn(0f, 1f)
        return labToArgb(lerp(from[0], to[0], t), lerp(from[1], to[1], t), lerp(from[2], to[2], t), 1f)
    }

    private fun labToArgb(lightness: Float, a: Float, b: Float, alpha: Float): Int {
        val l = (lightness + 0.3963377774f * a + 0.2158037573f * b).pow(3)
        val m = (lightness - 0.1055613458f * a - 0.0638541728f * b).pow(3)
        val s = (lightness - 0.0894841775f * a - 1.2914855480f * b).pow(3)
        val red = 4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s
        val green = -1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s
        val blue = -0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s
        return (channel(alpha, gamma = false) shl 24) or (channel(red) shl 16) or (channel(green) shl 8) or channel(blue)
    }

    /** Linear light → 8-bit sRGB. Out-of-gamut values are clipped; the palette stays in gamut. */
    private fun channel(value: Float, gamma: Boolean = true): Int {
        val v = value.coerceIn(0f, 1f)
        val encoded = if (!gamma) v else if (v <= 0.0031308f) 12.92f * v else 1.055f * v.pow(1f / 2.4f) - 0.055f
        return (encoded * 255f).roundToInt()
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun cosDeg(degrees: Float) = cos(Math.toRadians(degrees.toDouble())).toFloat()
    private fun sinDeg(degrees: Float) = sin(Math.toRadians(degrees.toDouble())).toFloat()
}
