package pe.aioo.openmoa.hangul

enum class SwipeDirection(val arrow: String, val vowel: String, val label: String) {
    RIGHT("→", "ㅏ", "아"), DOWN_RIGHT("↘", "ㅡR", "으"), DOWN("↓", "ㅜ", "우"),
    DOWN_LEFT("↙", "ㅡL", "으"), LEFT("←", "ㅓ", "어"), UP_LEFT("↖", "ㅣL", "이"),
    UP("↑", "ㅗ", "오"), UP_RIGHT("↗", "ㅣR", "이");
}

class SwipeAngles(rotation: Int = 0, cardinalWidth: Int = 45) {
    val directions = SwipeDirection.values()
    private val ends = DoubleArray(directions.size) { i ->
        wrap(i * 45.0 + rotation + if (i % 2 == 0) cardinalWidth / 2.0 else 45 - cardinalWidth / 2.0)
    }
    private val splitFractions = DoubleArray(directions.size) { 0.5 }

    internal fun split(i: Int) = wrap(start(i) + width(i) * splitFractions[i])

    internal fun sector(angle: Double): Int {
        val i = classify(angle).first.ordinal
        val clockwiseHalf = wrap(angle - start(i)) >= width(i) * splitFractions[i]
        return (2 * i + if (clockwiseHalf) 4 else 3) % 16
    }

    internal fun sectorStart(sector: Int): Double {
        // RIGHT starts at sector 3. A calibrated split need not be the midpoint.
        val half = (sector + 16 - 3) % 16
        return if (half % 2 == 0) start(half / 2) else split(half / 2)
    }

    internal fun encodedEnds() = ends.joinToString(",")
    internal fun sectorEdges() = DoubleArray(ends.size * 2) { i ->
        if (i % 2 == 0) end(i / 2) else split(i / 2)
    }

    fun end(i: Int) = ends[i]
    private fun start(i: Int) = ends[(i + ends.lastIndex) % ends.size]
    fun width(i: Int) = wrap(end(i) - start(i))
    fun center(i: Int) = start(i) + width(i) / 2

    fun move(i: Int, angle: Double) {
        val delta = wrap(angle - end(i) + 180) - 180
        // Keep handles in order even when dragging through the 0°/360° seam.
        val limited = delta.coerceIn(12 - width(i), width((i + 1) % ends.size) - 12)
        ends[i] = wrap(ends[i] + limited)
        splitFractions.fill(0.5) // Saved custom profiles keep the eight outer boundaries.
    }

    fun classify(angle: Double): Pair<SwipeDirection, SwipeDirection?> {
        for (i in ends.indices) {
            val fromStart = wrap(angle - start(i))
            val toEnd = width(i) - fromStart
            if (toEnd > 0) {
                val neighbor = when {
                    fromStart <= 5 -> directions[(i + ends.lastIndex) % ends.size]
                    toEnd <= 5 -> directions[(i + 1) % ends.size]
                    else -> null
                }
                return directions[i] to neighbor
            }
        }
        error("Invalid angular sectors")
    }

    companion object {
        fun wrap(angle: Double) = (angle % 360 + 360) % 360
        // Clockwise boundaries from screen-up. Adjacent pairs share a first vowel.
        fun twoHand() = fromBearings(doubleArrayOf(
            0.039, 22.578, 44.884, 67.19, 89.845, 112.5, 135.0, 157.5,
            180.0, 202.5, 225.0, 247.5, 270.0, 292.5, 315.0, 337.5
        ))
        fun rightHand() = fromBearings(doubleArrayOf(
            3.5, 29.0, 45.0, 61.0, 86.5, 112.0, 134.5, 157.0,
            180.0, 203.0, 224.5, 246.0, 269.5, 293.0, 315.5, 338.0
        ))
        fun leftHand() = fromBearings(doubleArrayOf(
            356.375, 22.25, 44.75, 67.25, 90.875, 114.5, 136.0, 157.5,
            180.0, 202.5, 225.0, 247.5, 273.0, 298.5, 314.5, 330.5
        ))

        private fun fromBearings(bearings: DoubleArray): SwipeAngles {
            val result = fromEnds(DoubleArray(8) { wrap(bearings[(2 * it + 5) % 16] - 90) })
            for (i in result.ends.indices) {
                val middle = bearings[(2 * i + 4) % 16] - 90
                result.splitFractions[i] = wrap(middle - result.start(i)) / result.width(i)
            }
            return result
        }

        fun fromEnds(values: DoubleArray): SwipeAngles {
            val result = SwipeAngles()
            require(values.size == result.ends.size)
            values.copyInto(result.ends)
            require(result.ends.indices.all { result.width(it) >= 11.99 })
            require(kotlin.math.abs(result.ends.indices.sumOf { result.width(it) } - 360.0) < .01)
            return result
        }
    }
}
