package pe.aioo.openmoa.view

import pe.aioo.openmoa.hangul.SwipeAngles

/** Equal-width circular bins centred on the cardinal directions, in screen coordinates. */
internal class AngleHistogram(angles: List<Double>) {
    val counts = IntArray(360 / STEP)
    val total: Int

    init {
        for (angle in angles) if (angle.isFinite()) counts[index(angle)]++
        total = counts.sum()
    }

    fun fraction(bin: Int): Double = if (total == 0) 0.0 else counts[bin].toDouble() / total

    companion object {
        const val STEP = 5
        fun index(angle: Double) = (SwipeAngles.wrap(angle + STEP / 2.0) / STEP).toInt() % (360 / STEP)
        fun start(bin: Int) = bin * STEP - STEP / 2f
    }
}
