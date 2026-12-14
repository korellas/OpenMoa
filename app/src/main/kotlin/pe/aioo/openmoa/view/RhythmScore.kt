package pe.aioo.openmoa.view

import com.github.kimkevin.hangulparser.HangulParser
import pe.aioo.openmoa.hangul.codaKeys
import kotlin.math.hypot
import kotlin.math.roundToInt

internal class RhythmScore {
    enum class Grade(val points: Int, val color: Int) {
        KOOL(100, 0xff00ebdb.toInt()), COOL(90, 0xff448aff.toInt()), GOOD(70, 0xffffbf00.toInt()),
        POOR(30, 0xffff702e.toInt()), BAD(0, 0xffff2466.toInt())
    }

    private val taps = ArrayDeque<Long>()
    private var lastBeat = 0L
    private var hits = 0
    private var precision = 0L
    private val counts = IntArray(Grade.entries.size)
    fun count(grade: Grade) = counts[grade.ordinal]
    private var lastHangul: Long? = null
    var typingMs = 0L
        private set
    var strokes = 0L
        private set
    val hangulSpeed get() = average(strokes, typingMs)

    fun hangul(before: String?, resolved: String?, after: String?, time: Long) {
        if (taps.isEmpty()) return
        val previous = lastHangul?.takeIf { time - it < PAUSE_MS } ?: lastBeat
        typingMs += (time - previous).coerceAtLeast(0)
        lastHangul = time
        strokes += (keystrokes(resolved) + keystrokes(after) - keystrokes(before)).coerceAtLeast(0)
    }

    // Count the change in the composing syllable, including compound vowels and final consonants.
    private fun keystrokes(text: String?): Int {
        var sum = 0
        for (ch in text.orEmpty()) {
            val parts = if (ch in '가'..'힣') HangulParser.disassemble(ch) else listOf(ch.toString())
            for (part in parts) sum += when (part) {
                "ㅘ", "ㅙ", "ㅚ", "ㅝ", "ㅞ", "ㅟ", "ㅢ" -> 2
                "ㆍ", "ᆢ" -> 0
                else -> codaKeys(part).size
            }
        }
        return sum
    }

    fun endHangulRun() { lastHangul = null }

    val accuracy get() = if (hits == 0) 0 else (precision.toDouble() / hits).roundToInt()
    var combo = 0
        private set
    var maxCombo = 0
        private set
    var speed = 0
        private set
    var total = 0L
        private set

    fun pause() {
        endHangulRun()
        taps.clear()
        combo = 0
        speed = 0
    }

    fun breakCombo(time: Long): Boolean {
        val active = combo > 0 && time - lastBeat < COMBO_MS
        if (active) counts[Grade.BAD.ordinal]++
        combo = 0
        return active
    }

    fun separator(time: Long): Boolean {
        if (combo == 0 || time - lastBeat >= COMBO_MS) return false
        lastBeat = time
        return true
    }

    fun hit(x: Float, y: Float, time: Long): Grade {
        val grade = gradeAt(x, y)
        if (time - lastBeat >= PAUSE_MS) pause()
        if (time - lastBeat >= COMBO_MS) combo = 0
        lastBeat = time
        taps.addLast(time)
        if (taps.size > 5) taps.removeFirst()
        val elapsed = time - taps.first()
        speed = if (elapsed > 0) (60000L * (taps.size - 1) / elapsed).toInt() else 0
        hits++
        counts[grade.ordinal]++
        precision += grade.points
        combo = if (grade.points >= Grade.GOOD.points) combo + 1 else 0
        maxCombo = maxOf(maxCombo, combo)
        val speedBonus = if (combo > 1) (speed - 100).coerceIn(0, 300) / 600f else 0f
        val comboBonus = (combo - 1).coerceIn(0, 25) * .01f
        total += (grade.points * (1 + speedBonus + comboBonus)).roundToInt()
        return grade
    }

    companion object {
        fun gradeAt(x: Float, y: Float): Grade {
            // Each axis spans one radius from the visible key center to its edge.
            val distance = hypot(2 * x - 1, 2 * y - 1)
            return when {
                distance <= .25f -> Grade.KOOL
                distance <= .50f -> Grade.COOL
                distance <= .75f -> Grade.GOOD
                distance <= .95f -> Grade.POOR
                else -> Grade.BAD
            }
        }

        fun average(strokes: Long, typingMs: Long) =
            if (typingMs < 500) 0 else (strokes * 60000.0 / typingMs).roundToInt()

        const val COMBO_MS = 800L
        const val PAUSE_MS = 2000L
    }
}
