package pe.aioo.openmoa.stats

import kotlin.math.abs

internal class TrialCount {
    var checked = 0
        private set
    var originalErrors = 0
        private set
    var gained = 0
        private set
    var lost = 0
        private set

    fun record(current: String, candidate: String, intended: String) {
        checked++
        if (current != intended) originalErrors++
        if (current != intended && candidate == intended) gained++
        if (current == intended && candidate != intended) lost++
    }
}

internal class SpatialTrialResult {
    val onset = TrialCount()
    val coda = TrialCount()
    val codaByTarget = mutableMapOf<String, TrialCount>()
}

private class Offset {
    var count = 0
    var x = 0.0
    var y = 0.0
    fun add(dx: Double, dy: Double) {
        count++
        x += dx
        y += dy
    }
}

/** Replay the first visit to each passage using only earlier completed passages. */
internal fun AdaptiveTouch.spatialTrial(contacts: List<KeyContact>, layout: String,
    appliedCodas: Map<Int, String> = emptyMap()): SpatialTrialResult {
    val result = SpatialTrialResult()
    val neighbours = edges.groupBy({ it.donor }, { it.target })
    val keyOffsets = mutableMapOf<String, Offset>()
    val rowOffsets = mutableMapOf<Int, Offset>()
    val seen = mutableSetOf<String>()
    val samples = (maxOf(0, contacts.size - 1600) until contacts.size).filter { i ->
        val c = contacts[i]
        val p = c.physical
        p != null && p.layout == layout && p.prompt.isNotBlank() && p.prompt != "-1" &&
            p.x.isFinite() && p.y.isFinite() && c.intended in neighbours && c.key in neighbours &&
            p.key in neighbours && (c.role == TouchRole.ONSET || c.role == TouchRole.SIMPLE_CODA && c.plainCodaTap)
    }
    var start = 0
    while (start < samples.size) {
        val passage = contacts[samples[start]].physical!!.prompt
        var end = start + 1
        while (end < samples.size && contacts[samples[end]].physical!!.prompt == passage) end++
        val evaluate = keyOffsets.isNotEmpty() && passage !in seen
        val block = samples.subList(start, end)
        if (evaluate) for (index in block) {
            val c = contacts[index]
            val p = c.physical!!
            val source = boxes.getValue(p.key)
            val intended = c.intended!!
            val x = source.l + p.x * source.width
            val y = source.t + p.y * source.height
            val current = appliedCodas[index] ?: c.key!!
            fun cost(key: String): Double {
                val box = boxes.getValue(key)
                val row = rowOffsets[box.t]
                val offset = keyOffsets[key]
                // Shrink each key toward its row, and sparse rows toward the printed center.
                val prior = 6.0
                val weight = (offset?.count ?: 0) + prior
                val rowWeight = prior / ((row?.count ?: 0) + prior)
                val dx = ((offset?.x ?: 0.0) + rowWeight * (row?.x ?: 0.0)) / weight
                val dy = ((offset?.y ?: 0.0) + rowWeight * (row?.y ?: 0.0)) / weight
                val rx = (x - box.l - (.5 + dx) * box.width) / source.width
                val ry = (y - box.t - (.5 + dy) * box.height) / source.height
                return rx * rx + ry * ry
            }
            var choice = current
            if (current == p.key) {
                val best = neighbours.getValue(p.key).minBy { cost(it) }
                // Equal priors, shared Gaussian spread of 0.22 key widths/heights.
                if (cost(current) - cost(best) > 2 * .22 * .22 * kotlin.math.ln(2.0)) choice = best
            }
            if (c.role == TouchRole.SIMPLE_CODA) {
                result.coda.record(current, choice, intended)
                result.codaByTarget.getOrPut(intended, ::TrialCount).record(current, choice, intended)
            } else result.onset.record(current, choice, intended)
        }
        for (index in block) {
            val c = contacts[index]
            val p = c.physical!!
            val source = boxes.getValue(p.key)
            val intended = c.intended!!
            val x = source.l + p.x * source.width
            val y = source.t + p.y * source.height
            val target = boxes.getValue(intended)
            val dx = (x - target.l) / target.width - .5
            val dy = (y - target.t) / target.height - .5
            // Distant substitutions also arise from sentence alignment errors.
            if (abs(dx) > .75 || abs(dy) > .75) continue
            keyOffsets.getOrPut(intended, ::Offset).add(dx, dy)
            rowOffsets.getOrPut(target.t, ::Offset).add(dx, dy)
        }
        seen.add(passage)
        start = end
    }
    return result
}
