package pe.aioo.openmoa.hangul

import com.github.kimkevin.hangulparser.HangulParser
import org.json.JSONObject
import pe.aioo.openmoa.stats.DensityMap
import kotlin.math.exp

// A gesture is an onset and vowel, a coda is a consonant and the tap marker.
internal const val CONTEXT_CHARS = 3 * 2
internal const val MIN_OBSERVATIONS = 3

internal fun hangulStrokes(word: String) = buildString {
    for (ch in word) {
        val parts = HangulParser.disassemble(ch)
        append(parts[0]).append(parts[1])
        parts.getOrNull(2)?.let { codaKeys(it).forEach { k -> append(k).append('T') } }
    }
}

internal class ContextBoundary(private val counts: JSONObject) {
    private fun history(composing: String) =
        hangulStrokes(composing.takeLast(CONTEXT_CHARS / 2).takeLastWhile { it in '가'..'힣' })
            .takeLast(CONTEXT_CHARS)

    fun angleWidth(composing: String, key: String, from: String, to: String, personal: PersonalDictionary? = null): Double {
        val recent = history(composing)
        val index = DensityMap.LETTERS.indexOf(key)
        if (recent.isEmpty() || index < 0) return 0.0
        // Compare raw counts under the same history. Missing vowel rows were pruned, not observed zeros.
        var current = 1.0
        var candidate = 1.0
        for (length in recent.length downTo 2 step 2) {
            val suffix = recent.takeLast(length)
            val a = counts.optJSONObject(suffix + from) ?: continue
            val b = counts.optJSONObject(suffix + to) ?: continue
            val n = a.optInt(key)
            val m = b.optInt(key)
            if (n + m < 20) continue
            current = 8.0 * (n + 1) / (n + m + 2)
            candidate = 8.0 - current
            break
        }
        if (personal != null && personal.enabled) {
            val n = personal.count(recent, from.single(), index)
            val m = personal.count(recent, to.single(), index)
            if (n + m >= MIN_OBSERVATIONS) {
                current += n
                candidate += m
            }
        }
        return MAX_ANGLE * (1 - 2 * current / candidate).coerceAtLeast(0.0)
    }

    fun weights(composing: String, vowel: String?, personal: PersonalDictionary? = null): Weights? {
        val recent = history(composing)
        if (recent.isEmpty()) return null
        val action = if (vowel == null) 'T' else vowel.singleOrNull() ?: return null
        val letters = DensityMap.LETTERS
        val prior = DoubleArray(letters.length) { 1.0 / letters.length }
        var longest: IntArray? = null
        fun blend(row: IntArray) {
            val total = row.sum()
            for (i in prior.indices) prior[i] = (row[i] + 8 * prior[i]) / (total + 8)
        }
        for (length in 2..recent.length step 2) {
            val row = counts.optJSONObject(recent.takeLast(length) + action) ?: continue
            val frequencies = IntArray(letters.length) { row.optInt(letters[it].toString()) }
            if (frequencies.sum() < 20) continue
            longest = frequencies
            blend(frequencies)
        }
        val learned = personal?.frequencies(recent, action)
        learned?.let(::blend)
        if (longest == null && learned == null) return null
        return Weights(prior, longest, learned)
    }

    companion object {
        const val RADIUS = .12
        const val MAX_ANGLE = 2.0
    }

    class Weights(val prior: DoubleArray, private val publicCounts: IntArray?, private val personalCounts: IntArray?) {
        // Each reachable key votes once. Competing mass shrinks the usable strip to zero at 2:1.
        fun choose(owner: Int, distance: DoubleArray): Int {
            var best = owner
            var peak = prior[owner]
            var total = peak
            for (i in distance.indices) {
                if (i == owner || distance[i] > RADIUS) continue
                val weight = prior[i] * exp(-17.4 * distance[i])
                total += weight
                if (weight > peak) {
                    best = i
                    peak = weight
                }
            }
            if (best == owner) return owner
            // Rare rivals still count against confidence, but smoothing alone cannot justify a switch.
            if (maxOf(publicCounts?.get(best) ?: 0, personalCounts?.get(best) ?: 0) < MIN_OBSERVATIONS) return owner
            val confidence = 1 - 2 * (total - peak) / peak
            return if (distance[best] < RADIUS * confidence) best else owner
        }
    }
}
