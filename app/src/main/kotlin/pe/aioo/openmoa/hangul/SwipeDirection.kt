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
    fun end(i: Int) = ends[i]
    private fun start(i: Int) = ends[(i + ends.lastIndex) % ends.size]
    fun width(i: Int) = wrap(end(i) - start(i))
    fun center(i: Int) = start(i) + width(i) / 2

    fun move(i: Int, angle: Double) {
        val delta = wrap(angle - end(i) + 180) - 180
        // Keep handles in order even when dragging through the 0°/360° seam.
        val limited = delta.coerceIn(12 - width(i), width((i + 1) % ends.size) - 12)
        ends[i] = wrap(ends[i] + limited)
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
