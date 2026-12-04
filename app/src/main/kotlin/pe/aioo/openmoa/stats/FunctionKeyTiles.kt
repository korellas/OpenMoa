package pe.aioo.openmoa.stats

import kotlin.math.abs
import kotlin.math.exp

internal data class TouchMass(val x: Float, val y: Float, val weight: Double)

/** Begin with the consonant map. Only a shared edge involving a function key can override it. */
internal fun functionKeyTiles(names: List<String>, boxes: Map<String, KeyBox>, letters: Set<String>,
                              train: List<KeyContact>, base: DensityMap?): ByteArray {
    val samples = train.mapNotNull { c ->
        val target = c.intended ?: return@mapNotNull null
        val p = c.physical ?: return@mapNotNull null
        val box = boxes[p.key] ?: return@mapNotNull null
        target to TouchMass(box.l + p.x * box.width, box.t + p.y * box.height, 1.0)
    }.groupBy({ it.first }, { it.second })
    return edgeTiles(names, boxes, letters, samples, base)
}

internal fun edgeTiles(names: List<String>, boxes: Map<String, KeyBox>, letters: Set<String>,
                       samples: Map<String, List<TouchMass>>, base: DensityMap?,
                       requireBothSides: Boolean = false): ByteArray {
    val side = DensityMap.SIDE
    val ids = names.withIndex().associate { it.value to it.index }
    val owners = ByteArray(names.size * side * side)
    val strongest = FloatArray(owners.size)
    for ((index, key) in names.withIndex()) {
        for (y in 0 until side) for (x in 0 until side) {
            val owner = base?.keyAt(key, (x + .5f) / side, (y + .5f) / side) ?: key
            owners[(index * side + y) * side + x] = ids.getValue(owner).toByte()
        }
    }
    // Estimate normal bias locally along the shared edge. Four centered observations
    // shrink sparse estimates towards the existing boundary. Work is done at fitting time.
    fun bias(key: String, vertical: Boolean, along: Float): Float {
        val box = boxes.getValue(key)
        val normalSize = if (vertical) box.width else box.height
        val tangentSize = if (vertical) box.height else box.width
        var sum = 0.0
        var weight = 4.0
        for (c in samples[key].orEmpty()) {
            val x = c.x
            val y = c.y
            if (x !in box.l-box.width*.25f..box.r+box.width*.25f ||
                y !in box.t-box.height*.25f..box.b+box.height*.25f) continue
            val offset = if (vertical) x - (box.l + box.r)*.5f else y - (box.t + box.b)*.5f
            val delta = ((if (vertical) y else x) - along) / (tangentSize * .35)
            val w = exp(-.5 * delta * delta) * c.weight
            sum += w * offset.coerceIn(-normalSize*.5f, normalSize*.5f)
            weight += w
        }
        return (sum / weight).toFloat()
    }
    for ((i, donor) in names.withIndex()) for ((j, target) in names.withIndex()) {
        if (i == j || donor in letters && target in letters) continue
        if (requireBothSides && (samples[donor].isNullOrEmpty() || samples[target].isNullOrEmpty())) continue
        val a = boxes.getValue(donor)
        val b = boxes.getValue(target)
        val vertical = a.r == b.l || a.l == b.r
        if (!vertical && a.t != b.b && a.b != b.t) continue
        val start = if (vertical) maxOf(a.t,b.t) else maxOf(a.l,b.l)
        val end = if (vertical) minOf(a.b,b.b) else minOf(a.r,b.r)
        if (end <= start) continue
        val targetBefore = if (vertical) b.r == a.l else b.b == a.t
        val size = if (vertical) a.width else a.height
        val limit = minOf(size, if (vertical) b.width else b.height) * .2f
        for (t in 0 until side) {
            val fraction = (t + .5f) / side
            val along = if (vertical) a.t + fraction * a.height else a.l + fraction * a.width
            if (along < start || along >= end) continue
            val shift = (bias(donor,vertical,along) + bias(target,vertical,along)) * .5f
            if ((shift > 0) != targetBefore) continue
            for (n in 0 until side) {
                val remaining = minOf(abs(shift), limit) / size - (n + .5f) / side
                if (remaining <= 0f) break
                val normal = if (targetBefore) n else side - 1 - n
                val cell = i * side * side + if (vertical) t * side + normal else normal * side + t
                if (remaining > strongest[cell]) {
                    strongest[cell] = remaining
                    owners[cell] = j.toByte()
                }
            }
        }
    }
    return owners
}
