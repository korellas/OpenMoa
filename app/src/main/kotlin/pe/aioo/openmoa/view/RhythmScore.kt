package pe.aioo.openmoa.view

import kotlin.math.hypot
import kotlin.math.roundToInt

internal class RhythmScore {
    enum class Grade(val points: Int) {
        KOOL(100), COOL(90), GOOD(70), POOR(30), BAD(0)
    }

    private val taps = ArrayDeque<Long>()
    private var lastBeat = 0L
    private var hits = 0
    private var precision = 0L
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
        taps.clear()
        combo = 0
        speed = 0
    }

    fun breakCombo(time: Long): Boolean {
        val active = combo > 0 && time - lastBeat < COMBO_MS
        combo = 0
        return active
    }

    fun separator(time: Long): Boolean {
        if (combo == 0 || time - lastBeat >= COMBO_MS) return false
        lastBeat = time
        return true
    }

    fun hit(x: Float, y: Float, time: Long): Grade {
        // Each axis spans one radius from the visible key center to its edge.
        val distance = hypot(2 * x - 1, 2 * y - 1)
        val grade = when {
            distance <= .25f -> Grade.KOOL
            distance <= .50f -> Grade.COOL
            distance <= .75f -> Grade.GOOD
            distance <= .95f -> Grade.POOR
            else -> Grade.BAD
        }
        if (time - lastBeat >= PAUSE_MS) pause()
        if (time - lastBeat >= COMBO_MS) combo = 0
        lastBeat = time
        taps.addLast(time)
        if (taps.size > 5) taps.removeFirst()
        val elapsed = time - taps.first()
        speed = if (elapsed > 0) (60000L * (taps.size - 1) / elapsed).toInt() else 0
        hits++
        precision += grade.points
        combo = if (grade.points >= Grade.GOOD.points) combo + 1 else 0
        maxCombo = maxOf(maxCombo, combo)
        val speedBonus = if (combo > 1) (speed - 100).coerceIn(0, 300) / 600f else 0f
        val comboBonus = (combo - 1).coerceIn(0, 25) * .01f
        total += (grade.points * (1 + speedBonus + comboBonus)).roundToInt()
        return grade
    }

    companion object {
        const val COMBO_MS = 800L
        const val PAUSE_MS = 2000L
    }
}
