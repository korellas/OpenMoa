package pe.aioo.openmoa.hangul

import kotlin.math.abs
import kotlin.math.roundToInt

internal class SentenceCalibration(strokes: List<SentenceStroke>,
    useAngle: (String) -> Boolean = { true }, useLength: (String) -> Boolean = { true }) {
    val taps = strokes.filter { it.expectedTap == true && useLength(it.key) }.map { it.distance }
    val swipes = strokes.filter { it.expectedTap == false && useLength(it.key) }.map { it.distance }
    private val prompted = strokes.filter { useAngle(it.key) && it.promptedDirection != null && it.sameKey && it.angles.size == 1 }
        .groupBy({ it.promptedDirection!! }, { it.angles.single() })
    private val releases = strokes.filter { useAngle(it.key) && it.promptedDirection == null }.map { s ->
        s.segmentTargets().zip(s.angles).filter { it.first != null }.groupBy { it.first!! }
            .mapNotNull { (d, samples) -> SwipeCalibration.distributionOf(samples.map { it.second })?.let { d to it.mean } }.toMap()
    }.filter { it.isNotEmpty() }
    fun anglesFor(d: SwipeDirection) = releases.mapNotNull { it[d] } + prompted[d].orEmpty()

    data class Fit(val model: AngleDensity.Model, val before: Int, val after: Int, val checked: Int, val lost: Int, val marginGain: Double) {
        val angles get() = model.angles
        val recommend get() = lost == 0 && (after > before || marginGain >= 2)
    }

    fun fit(current: SwipeAngles, minimum: Int = 3): Fit? {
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
        val model = AngleDensity.fit(current, minimum) { d -> train.mapNotNull { it[d] } + prompted[d].orEmpty() } ?: return null
        val proposal = model.angles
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
            val previous = (i + current.directions.lastIndex) % current.directions.size
            proposal.end(i) != current.end(i) || proposal.end(previous) != current.end(previous)
        }
        val groups = previouslyCorrect.filter { it.key in changedDirections }.groupBy { it.key }.filterValues { it.size >= 2 }
        fun lowerMargin(angles: SwipeAngles) = groups.minOfOrNull { (d, entries) ->
            entries.map { margin(angles,d,it.value) }.sorted()[(entries.size-1)/4]
        } ?: 0.0
        return Fit(model, score(current), score(proposal), observations.size, lost, lowerMargin(proposal) - lowerMargin(current))
    }

    fun length(): Int? {
        if (taps.size < 8 || swipes.size < 8) return null
        val tap = taps.take(taps.size * 3 / 4).max()
        val swipe = swipes.take(swipes.size * 3 / 4).min()
        val value = separatingDistance(tap, swipe) ?: return null
        return value.takeIf { taps.drop(taps.size * 3 / 4).all { v -> v <= it } &&
            swipes.drop(swipes.size * 3 / 4).all { v -> v > it } }
    }
}
