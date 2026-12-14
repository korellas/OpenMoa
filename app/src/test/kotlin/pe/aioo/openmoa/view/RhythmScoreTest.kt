package pe.aioo.openmoa.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pe.aioo.openmoa.view.RhythmScore.Grade

class RhythmScoreTest {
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
