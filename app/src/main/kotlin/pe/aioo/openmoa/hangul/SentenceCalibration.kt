package pe.aioo.openmoa.hangul

import kotlin.math.abs
import kotlin.math.roundToInt

internal class SentenceCalibration(strokes: List<SentenceStroke>,
    useAngle: (String) -> Boolean = { true }, useLength: (String) -> Boolean = { true }) {
    val taps = strokes.filter { it.expectedTap == true && useLength(it.key) }.map { it.distance }
    val swipes = strokes.filter { it.expectedTap == false && useLength(it.key) }.map { it.distance }
    private val releases = strokes.filter { useAngle(it.key) }.map { s ->
        s.segmentTargets().zip(s.angles).filter { it.first != null }.groupBy { it.first!! }
            .mapNotNull { (d, samples) -> SwipeCalibration.distributionOf(samples.map { it.second })?.let { d to it.mean } }.toMap()
    }.filter { it.isNotEmpty() }
    fun anglesFor(d: SwipeDirection) = releases.mapNotNull { it[d] }

    data class Fit(val angles: SwipeAngles, val before: Int, val after: Int, val checked: Int, val lost: Int, val marginGain: Double) {
        val recommend get() = lost == 0 && (after > before || marginGain >= 2)
    }

    fun fit(current: SwipeAngles): Fit? {
        // Keep all legs of a release together. A periodic split can put every occurrence
        // of one direction in training when the same short phrase is typed repeatedly.
        val counts = releases.flatMap { it.keys }.groupingBy { it }.eachCount()
        val train = mutableListOf<Map<SwipeDirection, Double>>()
        val check = mutableListOf<Map<SwipeDirection, Double>>()
        val groupsByDirection = releases.groupBy { row -> row.keys.minBy { counts.getValue(it) } }
        for (group in groupsByDirection.values) {
            val heldOut = if (group.size >= 5) maxOf(2, group.size / 4) else 0
            train.addAll(group.dropLast(heldOut))
            check.addAll(group.takeLast(heldOut))
        }
        val centers = current.directions.map { d ->
            val values = train.mapNotNull { it[d] }
            val dist = SwipeCalibration.distributionOf(values)
            dist?.mean?.takeIf { values.size >= 3 && dist.deviation <= 25 &&
                abs(SwipeAngles.wrap(it - d.ordinal * 45.0 + 180) - 180) <= 35 }
        }
        val proposal = SwipeAngles.fromEnds(DoubleArray(centers.size, current::end))
        var fitted = false
        for (i in centers.indices) {
            val next = (i + 1) % centers.size
            val a = centers[i] ?: continue
            val b = centers[next] ?: continue
            if (check.count { current.directions[i] in it } < 2 || check.count { current.directions[next] in it } < 2) continue
            val gap = SwipeAngles.wrap(b - a)
            if (gap !in 12.0..90.0) continue
            proposal.move(i, a + gap / 2)
            fitted = true
        }
        if (!fitted) return null
        fun score(angles: SwipeAngles) = check.sumOf { row -> row.count { (d,v) -> angles.classify(v).first == d } }
        val observations = check.flatMap { it.entries }
        val previouslyCorrect = observations.filter { (d,v) -> current.classify(v).first == d }
        val lost = previouslyCorrect.count { (d,v) -> proposal.classify(v).first != d }
        fun margin(angles: SwipeAngles, d: SwipeDirection, value: Double): Double {
            val offset = abs(SwipeAngles.wrap(value - angles.center(d.ordinal) + 180) - 180)
            return angles.width(d.ordinal) / 2 - offset
        }
        // Use the weakest supported direction so that one frequent vowel cannot dominate the fit.
        val changedDirections = current.directions.filterIndexed { i, _ ->
            val previous = (i + centers.lastIndex) % centers.size
            proposal.end(i) != current.end(i) || proposal.end(previous) != current.end(previous)
        }
        val groups = previouslyCorrect.filter { it.key in changedDirections }.groupBy { it.key }.filterValues { it.size >= 2 }
        fun lowerMargin(angles: SwipeAngles) = groups.minOfOrNull { (d, entries) ->
            entries.map { margin(angles,d,it.value) }.sorted()[(entries.size-1)/4]
        } ?: 0.0
        return Fit(proposal, score(current), score(proposal), observations.size, lost, lowerMargin(proposal) - lowerMargin(current))
    }

    fun length(): Int? {
        if (taps.size < 8 || swipes.size < 8) return null
        val tap = taps.take(taps.size * 3 / 4).max()
        val swipe = swipes.take(swipes.size * 3 / 4).min()
        val value = ((tap + swipe) / 2).roundToInt().coerceAtLeast(1)
        return value.takeIf { it > tap && it <= swipe && taps.drop(taps.size * 3 / 4).all { v -> v < it } &&
            swipes.drop(swipes.size * 3 / 4).all { v -> v >= it } }
    }
}
