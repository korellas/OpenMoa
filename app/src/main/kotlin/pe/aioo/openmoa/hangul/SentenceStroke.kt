package pe.aioo.openmoa.hangul

import com.github.kimkevin.hangulparser.HangulParser
import kotlin.math.cos

internal data class ReturnSample(val intended: Boolean, val distanceDp: Float)

/** Retained only until release, when the editor can align the touch with the prompt. */
internal class SentenceGestureTrace(private val startX: Float, private val startY: Float,
    private val angles: SwipeAngles, private val threshold: Float, private val returnThreshold: Float,
    private val density: Float) {
    private val points = mutableListOf<Pair<Float, Float>>()

    fun add(x: Float, y: Float) { points.add(x to y) }

    fun sample(targetVowel: String): ReturnSample? {
        fun replay(entry: Boolean): ReturnSample? {
            val probe = MoeumGestureProcessor(startX, startY, angles, threshold, returnThreshold, targetVowel, entry)
            for ((x, y) in points) probe.update(x, y)
            return probe.returnSample(density)
        }
        // A gesture can both enter the target on a return and drift back after reaching it.
        val release = replay(false)
        if (release != null && release.distanceDp > 0f) return release
        return replay(true) ?: release
    }
}

internal data class SentenceStroke(
    val target: Char?,
    val key: String,
    val vowel: String?,
    val angles: List<Double>,
    val distance: Float,
    val retried: Boolean = false,
    val expectedTap: Boolean? = null,
    val contactIndex: Int? = null,
    val expectedCoda: String? = null,
    val appliedCoda: String? = null,
    val promptedDirection: SwipeDirection? = null,
    val shadowVowel: String? = null, // Empty for a candidate tap, null when no comparison ran.
    val returnSample: ReturnSample? = null,
) {
    private val jamo = target?.let { HangulParser.disassemble(it) }
    val intendedVowel = jamo?.get(1)
    val intendedKey = jamo?.first()
    val sameKey = key == intendedKey
    val matches = sameKey && vowel == intendedVowel

    // The prompt supplies the intended vowel even when the recognizer chose a different one.
    fun initialDirection(): SwipeDirection? {
        val angle = angles.firstOrNull() ?: return null
        if (!sameKey) return null
        promptedDirection?.let { return it }
        val basic = when (intendedVowel) {
            "ㅢ" -> "ㅡ"
            else -> intendedVowel
        }
        val directions = SwipeCalibration.directions.filter { it.vowel.take(1) == basic }
        if (directions.size == 2) {
            val side = if (cos(Math.toRadians(angle)) < 0) "L" else "R"
            return directions.first { it.vowel.endsWith(side) }
        }
        if (directions.size == 1) return directions.first()
        val first = vowelExercises.firstOrNull { it.vowel == intendedVowel }?.route?.substringBefore(' ')
        return SwipeCalibration.directions.find { it.arrow == first }
    }

    /** Consecutive samples in the same octant belong to one leg of a stroke.
     * A path with extra or missing turns still has a known initial direction. */
    fun segmentTargets(): List<SwipeDirection?> {
        val first = initialDirection() ?: return List(angles.size) { null }
        val route = vowelExercises.firstOrNull { it.vowel == intendedVowel }?.route
            ?.split(' ')?.map { arrow -> SwipeCalibration.directions.first { it.arrow == arrow } }
            ?: listOf(first)
        val octants = angles.map { ((SwipeAngles.wrap(it) + 22.5) / 45).toInt() % 8 }
        var leg = 0
        val legs = octants.mapIndexed { i, octant ->
            if (i > 0 && octants[i - 1] != octant) leg++
            leg
        }
        return legs.mapIndexed { i, step ->
            when {
                step == 0 -> first
                leg + 1 != route.size -> null
                intendedVowel == "ㅢ" -> if (cos(Math.toRadians(angles[i])) < 0) SwipeDirection.UP_LEFT else SwipeDirection.UP_RIGHT
                else -> route[step]
            }
        }
    }

    companion object {
        fun canFinishSyllable(entered: Char, target: Char): Boolean {
            if (target !in '가'..'힣') return false
            val wanted = HangulParser.disassemble(target)
            if (entered !in '가'..'힣') return entered.toString() == wanted.first()
            val actual = HangulParser.disassemble(entered)
            if (actual.take(2) != wanted.take(2)) return false
            val ending = actual.getOrNull(2)?.let(::codaKeys).orEmpty()
            return wanted.getOrNull(2)?.let(::codaKeys).orEmpty().take(ending.size) == ending
        }

        fun touchTarget(prompt: String, typed: CharSequence, start: Int, end: Int): String? {
            return pendingCoda(prompt, typed, start, end) ?: targetAt(prompt, typed, start, end)?.let { HangulParser.disassemble(it).first() }
        }

        fun pendingCoda(prompt: String, typed: CharSequence, start: Int, end: Int): String? {
            if (start != end || start !in 0..typed.length) return null
            if (start > 0 && typed[start - 1] in '가'..'힣') {
                val pos = targetIndex(prompt, typed, start - 1, start - 1)
                val expected = pos?.let { HangulParser.disassemble(prompt[it]) }
                val actual = HangulParser.disassemble(typed[start - 1])
                if (expected?.size == 3 && actual.take(2) == expected.take(2)) {
                    val wanted = codaKeys(expected[2])
                    val entered = actual.getOrNull(2)?.let(::codaKeys).orEmpty()
                    if (wanted.take(entered.size) == entered && entered.size < wanted.size)
                        return wanted[entered.size]
                }
            }
            return null
        }

        fun targetAt(prompt: String, typed: CharSequence, start: Int, end: Int): Char? =
            targetIndex(prompt, typed, start, end)?.let(prompt::get)

        fun targetIndex(prompt: String, typed: CharSequence, start: Int, end: Int): Int? {
            if (start != end || start !in 0..typed.length) return null
            val before = typed.subSequence(0, start).toString()
            fun syllableAt(i: Int) = i.takeIf { i in prompt.indices && prompt[i] in '가'..'힣' }
            return PassageAlignment.compare(prompt, before)?.anchoredCursor?.let(::syllableAt)
        }
    }
}

internal typealias SentenceStrokeReceiver = (String, List<Double>, String?, Float, String?, String?, SentenceGestureTrace?) -> Unit
