package pe.aioo.openmoa.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import pe.aioo.openmoa.view.RhythmScore.Grade
import pe.aioo.openmoa.view.SentenceTally.Rank

class RhythmStampTest {
    private fun tally(vararg grades: Grade) = grades.fold(SentenceTally()) { t, g -> t.add(g) }

    @Test
    fun `percent shows one decimal`() {
        val stamp = RhythmStamp(tally(Grade.KOOL, Grade.KOOL, Grade.COOL, Grade.COOL, Grade.GOOD), "")
        assertEquals(Rank.A, stamp.rank)
        assertEquals("90.0%", stamp.percent)
    }

    @Test
    fun `percent rounds down so an A never reads 95_0`() {
        // 99 KOOL + 101 COOL = 18990 / 200 = 94.95: rank A, so it must not show 95.0%.
        val grades = Array(99) { Grade.KOOL } + Array(101) { Grade.COOL }
        val stamp = RhythmStamp(tally(*grades), "")
        assertEquals(Rank.A, stamp.rank)
        assertEquals("94.9%", stamp.percent)
    }

    @Test
    fun `keyframe interpolates between stops and clamps at both ends`() {
        val at = floatArrayOf(0f, .5f, 1f)
        val values = floatArrayOf(0f, 10f, 0f)
        assertEquals(0f, StampStyle.keyframe(-1f, at, values), 0f)
        assertEquals(5f, StampStyle.keyframe(.25f, at, values), 1e-5f)
        assertEquals(10f, StampStyle.keyframe(.5f, at, values), 1e-5f)
        assertEquals(0f, StampStyle.keyframe(2f, at, values), 0f)
    }

    @Test
    fun `stamp settles at scale 1 tilted 7 degrees`() {
        assertEquals(1f, StampStyle.keyframe(1f, StampStyle.STAMP_AT, StampStyle.STAMP_SCALE), 0f)
        assertEquals(-7f, StampStyle.keyframe(1f, StampStyle.STAMP_AT, StampStyle.STAMP_ROTATE), 0f)
        assertEquals(-12f, StampStyle.keyframe(1f, StampStyle.FLOP_AT, StampStyle.FLOP_ROTATE), 0f)
    }

    @Test
    fun `mismatched keyframes are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            StampStyle.keyframe(.5f, floatArrayOf(0f, 1f), floatArrayOf(0f))
        }
    }
}
