package pe.aioo.openmoa.hangul

import kotlin.math.*

/** A circular, unit-mass KDE on a one-degree grid. Only calibration evaluates it. */
internal class AngleDensity private constructor(val center: Double, private val pdf: DoubleArray) {
    fun at(angle: Double): Double {
        val x = SwipeAngles.wrap(angle)
        val i = x.toInt() % pdf.size
        val fraction = x - floor(x)
        return pdf[i] * (1 - fraction) + pdf[(i + 1) % pdf.size] * fraction
    }

    private fun boundary(next: AngleDensity): Double? {
        val span = SwipeAngles.wrap(next.center - center)
        if (span !in 12.0..90.0) return null
        // Between grid nodes both PDFs are linear. Among all left-to-right
        // crossings, minimize the integral assigned to the wrong neighbour.
        val knots = buildList {
            add(center)
            for (k in floor(center).toInt()+1 until ceil(center+span).toInt()) add(k.toDouble())
            add(center + span)
        }
        val left = knots.map(::at)
        val right = knots.map(next::at)
        val tail = DoubleArray(knots.size)
        for (i in knots.lastIndex-1 downTo 0) {
            tail[i] = tail[i+1] + (left[i]+left[i+1])*(knots[i+1]-knots[i])/2
        }
        var head = 0.0
        var best = Double.POSITIVE_INFINITY
        var result: Double? = null
        for (i in 0 until knots.lastIndex) {
            val lo = left[i]-right[i]
            val hi = left[i+1]-right[i+1]
            val step = knots[i+1]-knots[i]
            if (lo >= 0 && hi <= 0 && lo > hi) {
                val f = lo / (lo-hi)
                val density = right[i] + f*(right[i+1]-right[i])
                val error = head + step*f*(right[i]+density)/2 +
                    tail[i+1] + step*(1-f)*(density+left[i+1])/2
                if (error < best) {
                    best = error
                    result = SwipeAngles.wrap(knots[i] + step*f)
                }
            }
            head += step*(right[i]+right[i+1])/2
        }
        return result
    }

    data class Model(val angles: SwipeAngles, val curves: Map<SwipeDirection, AngleDensity>, val fitted: Set<Int>)

    companion object {
        const val LOCAL_MIN = 8

        private fun estimate(direction: SwipeDirection, samples: List<Double>, minimum: Int): AngleDensity? {
            if (samples.size < minimum) return null
            val stats = SwipeCalibration.distributionOf(samples) ?: return null
            if (stats.deviation > 25 || abs(SwipeAngles.wrap(stats.mean-direction.ordinal*45+180)-180) > 35) return null
            val bandwidth = (1.06 * stats.deviation * samples.size.toDouble().pow(-.2)).coerceAtLeast(2.0)
            val concentration = 1 / Math.toRadians(bandwidth).pow(2)
            val kernel = DoubleArray(360) { exp(concentration*(cos(Math.toRadians(it.toDouble()))-1)) }
            val bins = DoubleArray(360)
            for (sample in samples) {
                val x = SwipeAngles.wrap(sample)
                val i = x.toInt() % 360
                val f = x - floor(x)
                bins[i] += 1-f
                bins[(i+1)%360] += f
            }
            val pdf = DoubleArray(360)
            for ((i,mass) in bins.withIndex()) if (mass > 0) {
                for (j in pdf.indices) pdf[j] += mass*kernel[(j-i+360)%360]
            }
            val sum = pdf.sum()
            return AngleDensity(stats.mean, DoubleArray(360) { pdf[it]/sum })
        }

        fun fit(current: SwipeAngles, minimum: Int, samples: (SwipeDirection) -> List<Double>): Model? {
            val ds = current.directions
            val curves = ds.mapNotNull { d -> estimate(d,samples(d),minimum)?.let { d to it } }.toMap()
            val ends = DoubleArray(ds.size,current::end)
            val fitted = mutableSetOf<Int>()
            for (i in ds.indices) {
                val left = curves[ds[i]] ?: continue
                val right = curves[ds[(i+1)%ds.size]] ?: continue
                val crossing = left.boundary(right) ?: continue
                ends[i] = crossing
                fitted += i
            }
            // Restore conflicting neighbours together, including near the circular seam.
            while (fitted.isNotEmpty()) {
                val conflicts = mutableSetOf<Int>()
                for (i in ds.indices) {
                    val j = (i+1)%ds.size
                    val oldWidth = current.width(j)
                    val shiftI = SwipeAngles.wrap(ends[i]-current.end(i)+180)-180
                    val shiftJ = SwipeAngles.wrap(ends[j]-current.end(j)+180)-180
                    if (oldWidth + shiftJ - shiftI < 11.99) { conflicts += i; conflicts += j }
                }
                if (conflicts.isEmpty()) return Model(SwipeAngles.fromEnds(ends), curves, fitted)
                for (i in conflicts) { ends[i] = current.end(i); fitted.remove(i) }
            }
            return null
        }
    }
}
