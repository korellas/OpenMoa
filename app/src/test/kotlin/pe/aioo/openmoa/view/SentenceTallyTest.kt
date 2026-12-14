package pe.aioo.openmoa.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pe.aioo.openmoa.view.RhythmScore.Grade
import pe.aioo.openmoa.view.SentenceTally.Badge
import pe.aioo.openmoa.view.SentenceTally.Rank

class SentenceTallyTest {
    private fun tally(vararg grades: Grade) = grades.fold(SentenceTally()) { t, g -> t.add(g) }

    @Test
    fun `empty tally has no score, rank F and no badge`() {
        val empty = SentenceTally()
        assertEquals(0, empty.hits)
        assertEquals(0f, empty.score, 0f)
        assertEquals(Rank.F, empty.rank)
        assertNull(empty.badge)
        assertFalse(empty.isStampable)
    }

    @Test
    fun `add returns a new tally and leaves the old one unchanged`() {
        val first = SentenceTally()
        val second = first.add(Grade.KOOL)
        assertEquals(0, first.hits)
        assertEquals(1, second.hits)
        assertEquals(1, second.count(Grade.KOOL))
    }

    @Test
    fun `score is the weighted share of grade points`() {
        val mixed = tally(Grade.KOOL, Grade.COOL, Grade.GOOD, Grade.POOR, Grade.BAD)
        assertEquals((100 + 90 + 70 + 30 + 0) / 5f, mixed.score, 0.001f)
    }

    @Test
    fun `rank thresholds are inclusive`() {
        assertEquals(Rank.S, Rank.of(95f))
        assertEquals(Rank.A, Rank.of(94.99f))
        assertEquals(Rank.A, Rank.of(90f))
        assertEquals(Rank.B, Rank.of(80f))
        assertEquals(Rank.C, Rank.of(70f))
        assertEquals(Rank.D, Rank.of(60f))
        assertEquals(Rank.F, Rank.of(59.9f))
    }

    @Test
    fun `half KOOL half COOL is S`() {
        assertEquals(Rank.S, tally(Grade.KOOL, Grade.COOL, Grade.KOOL, Grade.COOL).rank)
    }

    @Test
    fun `all COOL is A but never S`() {
        val cool = tally(Grade.COOL, Grade.COOL, Grade.COOL, Grade.COOL, Grade.COOL)
        assertEquals(Rank.A, cool.rank)
        assertEquals(Badge.FULL_COMBO, cool.badge)
    }

    @Test
    fun `all KOOL earns ALL KOOL`() {
        val kool = tally(Grade.KOOL, Grade.KOOL, Grade.KOOL, Grade.KOOL, Grade.KOOL)
        assertEquals(Rank.S, kool.rank)
        assertEquals(Badge.ALL_KOOL, kool.badge)
    }

    @Test
    fun `a POOR or BAD removes the badge but keeps the rank`() {
        val poor = tally(Grade.KOOL, Grade.KOOL, Grade.KOOL, Grade.KOOL, Grade.KOOL,
            Grade.KOOL, Grade.KOOL, Grade.KOOL, Grade.KOOL, Grade.POOR)
        assertTrue(poor.isBroken)
        assertNull(poor.badge)
        assertEquals(Rank.A, poor.rank)
    }

    @Test
    fun `GOOD keeps the combo and the FULL COMBO badge`() {
        val good = tally(Grade.KOOL, Grade.GOOD, Grade.KOOL, Grade.GOOD, Grade.KOOL)
        assertFalse(good.isBroken)
        assertEquals(Badge.FULL_COMBO, good.badge)
    }

    @Test
    fun `edge hits sink to F`() {
        val edges = tally(Grade.GOOD, Grade.POOR, Grade.GOOD, Grade.POOR, Grade.KOOL, Grade.POOR, Grade.GOOD, Grade.POOR)
        assertEquals(Rank.F, edges.rank)
    }

    @Test
    fun `stamp needs five judgments`() {
        assertFalse(tally(Grade.KOOL, Grade.KOOL, Grade.KOOL, Grade.KOOL).isStampable)
        assertTrue(tally(Grade.KOOL, Grade.KOOL, Grade.KOOL, Grade.KOOL, Grade.BAD).isStampable)
    }

    @Test
    fun `every rank but S borrows a grade color`() {
        assertNull(Rank.S.ink)
        assertEquals(listOf(Grade.KOOL, Grade.COOL, Grade.GOOD, Grade.POOR, Grade.BAD),
            Rank.entries.drop(1).map { it.ink })
    }
}
