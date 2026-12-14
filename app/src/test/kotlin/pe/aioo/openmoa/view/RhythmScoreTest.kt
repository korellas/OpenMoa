package pe.aioo.openmoa.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pe.aioo.openmoa.hangul.HangulAssembler
import pe.aioo.openmoa.view.RhythmScore.Grade

class RhythmScoreTest {
    @Test fun aSwipeCountsBothConsonantAndVowelWithoutAnArtificialMultiplier() {
        val score = RhythmScore()
        val assembler = HangulAssembler()
        fun swipe(keys: String, down: Long, up: Long) {
            score.hit(.5f, .5f, down)
            for (key in keys) {
                val before = assembler.getUnresolved()
                val resolved = assembler.appendJamo(key.toString())
                score.hangul(before, resolved, assembler.getUnresolved(), up)
            }
        }
        swipe("ㄱㅏ", 100, 250)
        swipe("ㄴㅏ", 498, 692)
        swipe("ㄷㅏ", 922, 1100)
        assertEquals(6L, score.strokes)
        assertEquals(1000L, score.typingMs)
        assertEquals(360, score.hangulSpeed)
        assertEquals(3, score.combo)
        swipe("ㄲㅘ", 1120, 1247)
        assertEquals(9L, score.strokes)
        assertEquals(471, score.hangulSpeed)
    }

    @Test fun koreanAverageUsesJamoAndActiveTimeAcrossPauses() {
        val score = RhythmScore()
        score.hit(.5f, .5f, 100)
        score.hangul(null, null, "ㅎ", 210)
        score.hangul("ㅎ", null, "하", 212)
        score.hit(.5f, .5f, 564)
        score.hangul("하", null, "한", 683)
        assertEquals(309, score.hangulSpeed)
        score.pause()
        score.hit(.5f, .5f, 4000)
        score.hangul("한", "한", "ㄱ", 4110)
        score.hangul("ㄱ", null, "과", 4113)
        assertEquals(517, score.hangulSpeed)
        score.endHangulRun()
        score.hit(.5f, .5f, 4800)
        score.hit(.5f, .5f, 5220)
        score.hangul("과", null, "관", 5340)
        assertEquals(515, score.hangulSpeed)
    }

    @Test fun doubleCodaAndResyllabificationDoNotCountTheSameKeyTwice() {
        val score = RhythmScore()
        score.hit(.5f, .5f, 0)
        score.hangul(null, null, "갑", 500)
        score.hangul("갑", null, "값", 800)
        score.hangul("값", "갑", "사", 1000)
        assertEquals(300, score.hangulSpeed)
    }

    @Test fun comboExpiresBeforeTheScoreSummary() {
        val score = RhythmScore()
        val gap = RhythmScore.COMBO_MS
        score.hit(.5f, .5f, 0)
        score.hit(.5f, .5f, gap - 1)
        assertEquals(2, score.combo)
        assertFalse(score.separator(2 * gap - 1))
        score.hit(.5f, .5f, 2 * gap - 1)
        assertEquals(1, score.combo)
        assertEquals(2, score.maxCombo)
        assertTrue(score.speed > 0)
    }

    @Test fun separatorExtendsOnlyAnActiveComboWithoutAddingHits() {
        val score = RhythmScore()
        score.hit(.5f, .5f, 0)
        assertTrue(score.separator(500))
        assertEquals(1, score.combo)
        assertEquals(100L, score.total)
        score.hit(.5f, .5f, 1000)
        assertEquals(2, score.combo)
        assertEquals(60, score.speed)
    }

    @Test fun repeatedDeleteBreaksOnceAndKeepsTheScoreAndRecord() {
        val score = RhythmScore()
        score.hit(.5f, .5f, 0)
        score.hit(.5f, .5f, 150)
        val total = score.total
        assertTrue(score.breakCombo(250))
        assertFalse(score.breakCombo(300))
        assertEquals(1, score.count(Grade.BAD))
        assertEquals(2, score.count(Grade.KOOL))
        assertFalse(score.separator(350))
        assertEquals(0, score.combo)
        score.hit(.5f, .5f, 400)
        assertEquals(1, score.combo)
        assertEquals(2, score.maxCombo)
        assertEquals(total + 100, score.total)
    }

    @Test fun centerToEdgeJudgmentsAndCombo() {
        val score = RhythmScore()
        assertEquals(Grade.KOOL, score.hit(.5f, .5f, 0))
        assertEquals(Grade.COOL, score.hit(.5f, .25f, 300))
        assertEquals(Grade.GOOD, score.hit(.875f, .5f, 600))
        assertEquals(3, score.combo)
        assertEquals(Grade.POOR, score.hit(.1f, .5f, 900))
        assertEquals(0, score.combo)
        assertEquals(3, score.maxCombo)
        val total = score.total
        assertEquals(Grade.BAD, score.hit(.9f, .9f, 1200))
        assertEquals(total, score.total)
        assertEquals(58, score.accuracy)
    }

    @Test fun speedAndComboRewardConsistentHitsWithoutChangingAccuracy() {
        fun sequence(gap: Long) = RhythmScore().apply {
            repeat(6) { hit(.5f, .5f, gap * it) }
        }
        val fast = sequence(150)
        val slow = sequence(600)
        assertEquals(400, fast.speed)
        assertEquals(100, slow.speed)
        assertEquals(slow.accuracy, fast.accuracy)
        assertTrue(fast.total > slow.total)
        assertTrue(slow.total > 600)
        assertEquals(fast.total, sequence(50).total)
        val total = fast.total
        fast.hit(.5f, .5f, 750 + RhythmScore.PAUSE_MS)
        assertEquals(0, fast.speed)
        assertEquals(1, fast.combo)
        assertEquals(6, fast.maxCombo)
        assertEquals(total + 100, fast.total)
    }
}
