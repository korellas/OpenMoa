package pe.aioo.openmoa.stats

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt

/** A frequency grid smoothed with a separable Gaussian. Each touch contributes one unit,
 * including at the board edges where only part of the kernel fits. */
internal class TouchDensity(val width: Int, val height: Int) {
    private val bins = FloatArray(width * height)

    fun add(x: Float, y: Float, weight: Float = 1f) {
        if (x !in 0f..1f || y !in 0f..1f) return
        val column = (x * (width - 1)).roundToInt()
        val row = (y * (height - 1)).roundToInt()
        bins[row * width + column] += weight
    }

    fun smooth(sigma: Double): FloatArray {
        val radius = ceil(sigma * 3).toInt()
        val weights = DoubleArray(radius + 1) { exp(-it.toDouble() * it / (2 * sigma * sigma)) }
        fun pass(source: FloatArray, length: Int, stride: Int): FloatArray {
            val result = FloatArray(source.size)
            val norms = DoubleArray(length) { center ->
                (maxOf(0, center-radius)..minOf(length-1, center+radius)).sumOf { weights[kotlin.math.abs(it-center)] }
            }
            for ((i, mass) in source.withIndex()) {
                if (mass == 0f) continue
                val center = i / stride % length
                for (delta in maxOf(-radius, -center)..minOf(radius, length-1-center)) {
                    result[i + delta * stride] += (mass * weights[kotlin.math.abs(delta)] / norms[center]).toFloat()
                }
            }
            return result
        }
        return pass(pass(bins, width, 1), height, width)
    }

    /** Overlay one input's relative density. Overlapping tails keep the stronger level. */
    fun overlayNormalized(sigma: Double, levels: FloatArray) {
        val field = smooth(sigma)
        val peak = field.max()
        if (peak == 0f) return
        for (i in field.indices) levels[i] = maxOf(levels[i], field[i] / peak)
    }
}
