package pe.aioo.openmoa.view

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow

/** Circular density from stored five-degree bins. Smoothing one bin-width avoids implying sub-bin precision. */
internal object DirectionEnvelope {
    private val kernel = DoubleArray(360) {
        exp((cos(Math.toRadians(it.toDouble())) - 1) / Math.toRadians(AngleHistogram.STEP.toDouble()).pow(2))
    }.apply {
        val mass = sum()
        for (i in indices) this[i] /= mass
    }

    fun density(counts: LongArray): DoubleArray {
        val population = counts.sum()
        val result = DoubleArray(360)
        if (population <= 0L) return result
        for ((bin, count) in counts.withIndex()) {
            if (count == 0L) continue
            val center = bin * AngleHistogram.STEP
            val mass = count.toDouble() / population
            for (degree in result.indices) result[degree] += mass * kernel[(degree - center + 360) % 360]
        }
        return result
    }
}
