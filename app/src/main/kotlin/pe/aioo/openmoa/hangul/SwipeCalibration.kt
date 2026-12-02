package pe.aioo.openmoa.hangul

import kotlin.math.*

/** One observation per released finger. Keep the last rounds out of the fit. */
internal class SwipeCalibration(samples: DoubleArray = doubleArrayOf()) {
    val samples = samples.toMutableList()
    val complete get() = samples.size == ROUNDS * directions.size
    val target get() = directionAt(samples.size)

    private fun directionAt(step: Int) = directions[(step % directions.size + step / directions.size * 3) % directions.size]
    fun record(angle: Double): Boolean {
        if (complete || !angle.isFinite()) return false
        samples.add(SwipeAngles.wrap(angle))
        return true
    }

    fun observations(direction: SwipeDirection) = samples.filterIndexed { i, _ -> directionAt(i) == direction }
    fun checkScore(angles: SwipeAngles) = samples.indices.drop(TRAIN * directions.size).count {
        angles.classify(samples[it]).first == directionAt(it)
    }

    data class Distribution(val mean: Double, val deviation: Double)

    fun distribution(direction: SwipeDirection) = distributionOf(observations(direction))

    fun recommendation(): SwipeAngles? {
        if (!complete) return null
        val centers = directions.map { d ->
            val reference = d.ordinal * 45.0
            val offsets = observations(d).take(TRAIN).map { offset(it, reference) }.sorted()
            if (offsets.count { abs(it) <= 60 } < TRAIN / 2 + 1) return null
            reference + (offsets[TRAIN / 2 - 1] + offsets[TRAIN / 2]) / 2
        }
        val ends = DoubleArray(centers.size)
        for (i in ends.indices) {
            val next = if (i == centers.lastIndex) centers.first() + 360 else centers[i + 1]
            if (next - centers[i] < 12) return null
            ends[i] = SwipeAngles.wrap((centers[i] + next) / 2)
        }
        return SwipeAngles.fromEnds(ends)
    }

    companion object {
        fun distributionOf(samples: List<Double>): Distribution? {
            val angles = samples.map(Math::toRadians)
            if (angles.isEmpty()) return null
            val x = angles.map(::cos).average()
            val y = angles.map(::sin).average()
            val r = hypot(x, y).coerceAtMost(1.0)
            if (r < 0.000001) return null
            return Distribution(SwipeAngles.wrap(Math.toDegrees(atan2(y, x))), Math.toDegrees(sqrt(-2 * ln(r))))
        }

        const val ROUNDS = 8
        fun balancedStrokes(strokes: List<Map<SwipeDirection, Double>>): SwipeCalibration? {
            // Every release belongs to one partition, even when its compound vowel has several legs.
            val train = directions.associateWith { mutableListOf<Double>() }
            val check = directions.associateWith { mutableListOf<Double>() }
            for (stroke in strokes) {
                val training = stroke.keys.any { train.getValue(it).size < TRAIN }
                val group = if (training) train else check
                val limit = if (training) TRAIN else ROUNDS - TRAIN
                for ((direction, angle) in stroke) {
                    val values = group.getValue(direction)
                    if (values.size < limit) values.add(angle)
                }
            }
            val groups = directions.associateWith { train.getValue(it) + check.getValue(it) }
            if (groups.values.any { it.size < ROUNDS }) return null
            val session = SwipeCalibration()
            repeat(ROUNDS) { round ->
                repeat(directions.size) {
                    val samples = groups.getValue(session.target)
                    session.record(samples[samples.size - ROUNDS + round])
                }
            }
            return session
        }
        const val TRAIN = 6
        val directions = SwipeDirection.values()
        private fun offset(angle: Double, reference: Double) = SwipeAngles.wrap(angle - reference + 180) - 180
    }
}

internal data class VowelExercise(val syllable: String, val key: String, val vowel: String, val route: String)

internal val vowelExercises = listOf(
    VowelExercise("쇄", "ㅅ", "ㅙ", "↑ → ←"), VowelExercise("궤", "ㄱ", "ㅞ", "↓ ← →"),
    VowelExercise("의", "ㅇ", "ㅢ", "↘ ↖"), VowelExercise("쾌", "ㅋ", "ㅙ", "↑ → ←"),
    VowelExercise("과", "ㄱ", "ㅘ", "↑ →"), VowelExercise("쇠", "ㅅ", "ㅚ", "↑ ↓"),
    VowelExercise("워", "ㅇ", "ㅝ", "↓ ←"), VowelExercise("귀", "ㄱ", "ㅟ", "↓ ↑"),
    VowelExercise("개", "ㄱ", "ㅐ", "→ ←"), VowelExercise("야", "ㅇ", "ㅑ", "→ ← →"),
    VowelExercise("얘", "ㅇ", "ㅒ", "→ ← → ←"), VowelExercise("게", "ㄱ", "ㅔ", "← →"),
    VowelExercise("여", "ㅇ", "ㅕ", "← → ←"), VowelExercise("예", "ㅇ", "ㅖ", "← → ← →"),
    VowelExercise("교", "ㄱ", "ㅛ", "↑ ↓ ↑"), VowelExercise("휴", "ㅎ", "ㅠ", "↓ ↑ ↓")
)

/** Alternating taps and strokes. Distances are peak displacements from touch-down, in dp. */
internal class LengthCalibration(saved: List<Float> = emptyList()) {
    val samples = saved.toMutableList()
    val complete get() = samples.size >= ROUNDS * 2
    val expectsTap get() = samples.size % 2 == 0
    val taps get() = samples.filterIndexed { i, _ -> i % 2 == 0 }
    val swipes get() = samples.filterIndexed { i, _ -> i % 2 == 1 }

    fun recommendation(): Int? {
        if (!complete) return null
        return separatingDistance(taps.max(), swipes.min())
    }

    companion object { const val ROUNDS = 8 }
}

// A tap may reach the threshold. A recognized swipe must exceed it.
internal fun separatingDistance(tap: Float, swipe: Float): Int? {
    val midpoint = ((tap + swipe) / 2).roundToInt().coerceAtLeast(1)
    val threshold = minOf(midpoint, kotlin.math.ceil(swipe).toInt() - 1)
    return threshold.takeIf { it >= 1 && it >= tap && it < swipe }
}

internal fun syllable(key: String, vowel: String?) = HangulAssembler().run {
    appendJamo(key)
    if (vowel != null) appendJamo(vowel.take(1))
    getUnresolved()
}
