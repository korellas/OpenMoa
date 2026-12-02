package pe.aioo.openmoa.stats

import android.content.SharedPreferences

/** A strip of the donor's touch target along the common edge. */
internal data class ContactBoundary(val donor: String, val target: String, val side: Side, val percent: Int) {
    enum class Side { LEFT, RIGHT, TOP, BOTTOM }

    internal fun depth(p: KeyContact) = when (side) {
        Side.LEFT -> p.x
        Side.RIGHT -> p.x?.let { 1 - it }
        Side.TOP -> p.y
        Side.BOTTOM -> p.y?.let { 1 - it }
    }

    internal fun covers(p: KeyContact) = p.key == donor && depth(p)?.let { it >= 0 && it < percent / 100f } == true

    fun encode() = listOf(donor, target, side.name, percent).joinToString("|")
    data class Evidence(val rule: ContactBoundary, val recovered: Int, val checked: Int)

    companion object {
        fun read(prefs: SharedPreferences, scope: String) = decode(prefs.getString("touchBoundary.$scope", null))

        fun decode(value: String?): ContactBoundary? {
            val v = value?.split('|') ?: return null
            if (v.size != 4) return null
            val side = Side.entries.find { it.name == v[2] } ?: return null
            val percent = v[3].toIntOrNull()?.takeIf { it in 1..15 } ?: return null
            return ContactBoundary(v[0], v[1], side, percent)
        }

        fun recommend(contacts: List<KeyContact>, adjacent: (ContactBoundary) -> Boolean): Evidence? {
            val samples = contacts.filter { !it.adjusted && it.key != null && it.intended != null && it.x != null && it.y != null }
            val candidates = samples.mapNotNull { p ->
                if (p.key == p.intended) return@mapNotNull null
                val x = p.targetX ?: return@mapNotNull null
                val y = p.targetY ?: return@mapNotNull null
                val side = when {
                    x >= 1 && y in 0f..1f -> Side.LEFT
                    x < 0 && y in 0f..1f -> Side.RIGHT
                    y >= 1 && x in 0f..1f -> Side.TOP
                    y < 0 && x in 0f..1f -> Side.BOTTOM
                    else -> return@mapNotNull null
                }
                ContactBoundary(p.key!!, p.intended!!, side, 5)
            }.distinct().filter(adjacent)
            var best: Evidence? = null
            for (pair in candidates) {
                val pairSamples = samples.filter { it.key == pair.donor }
                val (miss, other) = pairSamples.partition { it.intended == pair.target }
                val correct = other.filter { it.intended == pair.donor }
                if (miss.size < 4 || correct.size < 8) continue
                val split = miss.size * 2 / 3
                // Fit the smallest useful shift on earlier touches, then check later touches.
                // Replay each supported strip. A wider strip can fail even when a smaller one works.
                val candidatesForPair = (1..15).map { pair.copy(percent = it) }.filter { rule ->
                    miss.take(split).count(rule::covers) >= 2 && correct.none(rule::covers) &&
                        contacts.none { !it.adjusted && it.retained && rule.covers(it) }
                }
                val fit = candidatesForPair.maxByOrNull { rule -> miss.take(split).count(rule::covers) } ?: continue
                val recovered = miss.drop(split).count(fit::covers)
                if (recovered == 0) continue
                val evidence = Evidence(fit, recovered, miss.size - split + correct.size - correct.size * 2 / 3)
                if (best == null || recovered > best.recovered) best = evidence
            }
            return best
        }
    }
}
