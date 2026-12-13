package pe.aioo.openmoa.hangul

import kotlin.math.abs

/** Match what has been typed against a prefix of the passage; the unread suffix is free. */
internal data class PassageAlignment(val typedErrors: List<Int>, val promptErrors: List<Int>, val anchoredCursor: Int?, val fullDistance: Int) {
    companion object {
        fun compare(prompt: String, typed: String): PassageAlignment? {
            if (prompt.startsWith(typed)) return PassageAlignment(emptyList(), emptyList(), typed.length, prompt.length - typed.length)
            if (typed.length > 2 * prompt.length + 8) return null
            val cost = Array(typed.length + 1) { IntArray(prompt.length + 1) }
            for (i in typed.indices) cost[i + 1][0] = i + 1
            for (j in prompt.indices) cost[0][j + 1] = j + 1
            for (i in 1..typed.length) for (j in 1..prompt.length) {
                val delta = if (typed[i-1] == prompt[j-1]) 0 else 1
                cost[i][j] = minOf(cost[i-1][j-1] + delta, cost[i-1][j] + 1, cost[i][j-1] + 1)
            }
            val last = cost.last()
            val best = last.min()
            val ends = last.indices.filter { last[it] == best }
            // Only an unambiguous cursor with a matching predecessor is used to label sensor data.
            val anchored = ends.singleOrNull()?.takeIf { it > 0 && prompt[it-1] == typed.lastOrNull() }
            var i = typed.length
            var j = ends.minBy { abs(it - typed.length) }
            val extra = mutableListOf<Int>()
            val missing = mutableListOf<Int>()
            while (i > 0 || j > 0) {
                when {
                    i > 0 && j > 0 && typed[i-1] == prompt[j-1] && cost[i][j] == cost[i-1][j-1] -> { i--; j-- }
                    i > 0 && j > 0 && cost[i][j] == cost[i-1][j-1] + 1 -> { extra.add(--i); missing.add(--j) }
                    i > 0 && cost[i][j] == cost[i-1][j] + 1 -> extra.add(--i)
                    else -> missing.add(--j)
                }
            }
            return PassageAlignment(extra.asReversed(), missing.asReversed(), anchored, last.last())
        }
    }
}
