package pe.aioo.openmoa.view

import pe.aioo.openmoa.hangul.SwipeDirection
import pe.aioo.openmoa.hangul.SwipeDirection.*
import pe.aioo.openmoa.view.RhythmScore.Grade

internal class FightState {
    companion object {
        const val SLOT_COUNT = 5
    }

    enum class Move(val row: Int, val peak: Int, val durationMs: Int, vararg val frames: Int) {
        JAB(1, 2, 245, 0, 1, 2, 3, 4, 5),
        HEAVY(2, 2, 300, 0, 1, 2, 3, 4, 5, 6, 7),
        KICK(3, 3, 300, 0, 1, 2, 3, 4, 5, 6, 7),
        WAVE(4, 2, 380, 0, 1, 2, 3, 4, 5),
        RISE(5, 4, 380, 0, 1, 2, 3, 4, 5, 6, 7),
        MAX(6, 6, 500, 0, 1, 2, 3, 4, 5, 6, 7, 5, 4, 0),
        POOR(7, 0, 175, 0, 1, 2, 1, 0),
        BAD(7, 0, 245, 4, 5, 6, 6, 7, 4, 1, 0)
    }

    // DOWN is graded in screen coordinates. The matching UP can emit both a consonant and a vowel.
    private val grades = arrayOfNulls<Grade>(32)
    private var released: Grade? = null
    var guarded = false
        private set
    var slot = 1
        private set
    var facingLeft = false
        private set
    private var previous: SwipeDirection? = null
    private var lastSwipe = 0L

    fun clearStep() {
        previous = null
    }

    fun press(grade: Grade, pointer: Int): Move? {
        val reaction = when (grade) {
            Grade.BAD -> Move.BAD
            Grade.POOR -> Move.POOR
            else -> null
        }
        grades[pointer] = grade
        if (reaction != null) clearStep()
        return reaction
    }

    fun release(pointer: Int) {
        released = grades[pointer]
        grades[pointer] = null
    }

    private fun Char.syllable() = this in '가'..'힣' || this in 'a'..'z' || this in 'A'..'Z'

    // The IME's composing word already reflects coda splits, deletions and word boundaries.
    fun typed(before: String, after: String, swipe: SwipeDirection? = null, now: Long = 0L): Move? {
        if (released == Grade.POOR || released == Grade.BAD || after.isEmpty() || !after.last().syllable()) return null
        if (after.length <= before.length && before.last().syllable()) return null
        var count = 0
        for (i in after.indices.reversed()) {
            if (after[i].syllable() && ++count == 7) break
        }
        val horizontal = swipe?.takeIf { it == LEFT || it == RIGHT }
        if (count > 1 && horizontal != null && previous == horizontal && now - lastSwipe < RhythmScore.COMBO_MS) {
            facingLeft = horizontal == LEFT
            slot = (slot + if (facingLeft) -1 else 1).coerceIn(0, SLOT_COUNT - 1)
            clearStep()
        } else {
            previous = horizontal
            lastSwipe = now
        }
        val move = when (count) {
            1 -> Move.JAB
            2 -> Move.HEAVY
            3 -> Move.KICK
            4 -> Move.WAVE
            5, 6 -> Move.RISE
            else -> Move.MAX
        }
        guarded = released == Grade.GOOD && move != Move.MAX
        return move
    }
}
