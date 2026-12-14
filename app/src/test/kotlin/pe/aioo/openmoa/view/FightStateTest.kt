package pe.aioo.openmoa.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pe.aioo.openmoa.hangul.HangulAssembler
import pe.aioo.openmoa.hangul.SwipeDirection.*
import pe.aioo.openmoa.view.FightState.Move
import pe.aioo.openmoa.view.RhythmScore.Grade

class FightStateTest {
    private val fight = FightState()

    @Test fun consecutiveHorizontalSwipesStepOncePerPairAndStopAtRowEnds() {
        fight.typed("ㅇ", "어", LEFT, 100)
        assertEquals(false, fight.facingLeft)
        fight.typed("엉", "어어", LEFT, 300)
        assertEquals(true, fight.facingLeft)
        assertEquals(0, fight.slot)
        fight.typed("어어", "어어어", LEFT, 500)
        fight.typed("어어어", "어어어어", LEFT, 700)
        assertEquals(0, fight.slot)
        repeat(10) { i ->
            val word = "아".repeat(i + 1)
            fight.typed(word, word + "아", RIGHT, 900L + 100 * i)
            assertEquals(minOf(4, (i + 1) / 2), fight.slot)
        }
        assertEquals(false, fight.facingLeft)
    }

    @Test fun onlyWordLengthSelectsTheAttackEvenForFormerCommands() {
        for (directions in listOf(
            listOf(DOWN, DOWN_RIGHT, RIGHT, UP, DOWN, LEFT, UP_RIGHT),
            listOf(DOWN, DOWN_LEFT, LEFT, DOWN, RIGHT, UP, LEFT),
            List(7) { RIGHT }
        )) {
            val word = "가나다라마바사"
            val moves = directions.mapIndexed { i, swipe ->
                fight.typed(word.take(i), word.take(i + 1), swipe, i * 170L)
            }
            assertEquals(listOf(Move.JAB, Move.HEAVY, Move.KICK, Move.WAVE, Move.RISE, Move.RISE, Move.MAX), moves)
        }
    }

    @Test fun guardFollowsTheReleasedFingerAndSuperBreaksThrough() {
        fight.press(Grade.GOOD, 1)
        fight.press(Grade.COOL, 0)
        fight.release(1)
        assertEquals(Move.JAB, fight.typed("ㄱ", "구", DOWN, 100))
        assertEquals(true, fight.guarded)
        fight.release(0)
        assertEquals(Move.HEAVY, fight.typed("국", "구그", DOWN_RIGHT, 240))
        assertEquals(false, fight.guarded)
        fight.press(Grade.GOOD, 0)
        fight.release(0)
        assertEquals(Move.MAX, fight.typed("가나다라마바", "가나다라마바사", RIGHT, 400))
        assertEquals(false, fight.guarded)
    }

    @Test fun pausesNewWordsAndMissesInterruptSteps() {
        fight.typed("ㄱ", "가", RIGHT, 220)
        assertEquals(Move.HEAVY, fight.typed("각", "가가", RIGHT, 220 + RhythmScore.COMBO_MS))
        assertEquals(1, fight.slot)
        fight.typed("ㄱ", "가", RIGHT, 1100)
        assertEquals(1, fight.slot)
        fight.press(Grade.BAD, 0)
        fight.release(0)
        assertNull(fight.typed("각", "가가", RIGHT, 1200))
        fight.press(Grade.GOOD, 0)
        fight.release(0)
        fight.typed("가각", "가가가", RIGHT, 1300)
        assertEquals(1, fight.slot)
    }

    private fun type(jamo: String): List<Move> {
        val assembler = HangulAssembler()
        var word = ""
        return jamo.mapNotNull {
            val before = word
            word = word.dropLast(assembler.getUnresolved().orEmpty().length)
            val resolved = assembler.appendJamo(it.toString())
            word += resolved.orEmpty() + assembler.getUnresolved().orEmpty()
            fight.typed(before, word)
        }
    }

    @Test fun oneAttackPerSyllableIncludingTheLastBeforeSpace() {
        assertEquals(listOf(Move.JAB, Move.HEAVY, Move.KICK, Move.WAVE, Move.RISE),
            type("ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ"))
        assertEquals(listOf(Move.JAB), type("ㅎㅏㄴ"))
    }

    @Test fun codaSplitsButVowelAndCodaChangesDoNotAdvance() {
        assertEquals(listOf(Move.JAB, Move.HEAVY), type("ㄱㅏㅂㅅㅏ"))
        assertNull(fight.typed("고", "과"))
        assertNull(fight.typed("값", "갑"))
        assertEquals(Move.HEAVY, fight.typed("갑", "가바"))
        assertEquals(Move.KICK, fight.typed("한그ㅅ", "한그사"))
    }

    @Test fun currentWordDrivesTheMoveAfterDeletionOrSeparator() {
        assertEquals(Move.RISE, fight.typed("fight", "fighte"))
        assertEquals(Move.MAX, fight.typed("fighte", "fighter"))
        assertEquals(Move.MAX, fight.typed("fighter", "fighters"))
        assertEquals(Move.WAVE, fight.typed("fig", "figh"))
        assertNull(fight.typed("fighters", ""))
        assertEquals(Move.JAB, fight.typed("", "A"))
    }

    @Test fun missedTouchStaysHurtEvenWhenAnotherFingerHasAlreadyLanded() {
        assertEquals(Move.POOR, fight.press(Grade.POOR, 1))
        assertNull(fight.press(Grade.KOOL, 0))
        fight.release(1)
        assertNull(fight.typed("", "ㄱ"))
        assertNull(fight.typed("ㄱ", "가"))
        fight.release(0)
        assertEquals(Move.HEAVY, fight.typed("간", "가나"))
        assertEquals(Move.BAD, fight.press(Grade.BAD, 1))
        fight.release(1)
        assertNull(fight.typed("a", "ab"))
    }
}
