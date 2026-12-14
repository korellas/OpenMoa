package pe.aioo.openmoa.view

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pe.aioo.openmoa.view.RhythmScore.Grade
import pe.aioo.openmoa.view.RhythmStyle.Tier

class OklabTest {
    private fun hex(argb: Int) = String.format("#%06X", argb and 0xFFFFFF)
    private fun channels(argb: Int) = intArrayOf(argb shr 16 and 0xFF, argb shr 8 and 0xFF, argb and 0xFF)
    private fun assertNear(expected: String, actual: Int, tolerance: Int = 1) {
        val e = channels(expected.removePrefix("#").toInt(16))
        val a = channels(actual)
        assertTrue("expected $expected but was ${hex(actual)}", e.indices.all { kotlin.math.abs(e[it] - a[it]) <= tolerance })
    }

    @Test fun `white and black convert exactly`() {
        assertEquals(0xFFFFFFFF.toInt(), Oklab.toArgb(Oklch(1f, 0f, 0f)))
        assertEquals(0xFF000000.toInt(), Oklab.toArgb(Oklch(0f, 0f, 0f)))
    }

    @Test fun `palette colors match the guide hex values`() {
        assertNear("#07E5D5", Oklab.toArgb(Oklch(0.83f, 0.145f, 186f)))   // dark KOOL bottom
        assertNear("#0B8E7F", Oklab.toArgb(Oklch(0.58f, 0.102f, 182f)))   // light KOOL mid
        assertNear("#CE1750", Oklab.toArgb(Oklch(0.55f, 0.21f, 12f)))     // light BAD mid
    }

    @Test fun `alpha is written to the top byte`() {
        assertEquals(0x80, Oklab.toArgb(Oklch(0.5f, 0f, 0f), alpha = 0.5f) ushr 24 and 0xFF)
    }

    @Test fun `gradient keeps end colors and spans the given range`() {
        val ink = requireNotNull(RhythmStyle.DARK[Grade.KOOL])
        val stops = Oklab.gradient(ink.fill, ink.at)
        assertEquals(Oklab.DEFAULT_STEPS, stops.colors.size)
        assertEquals(ink.at.first(), stops.positions.first(), 1e-6f)
        assertEquals(ink.at.last(), stops.positions.last(), 1e-6f)
        assertEquals(Oklab.toArgb(ink.fill.first()), stops.colors.first())
        assertEquals(Oklab.toArgb(ink.fill.last()), stops.colors.last())
    }

    @Test fun `blue to white stays blue in the middle instead of turning purple`() {
        val stops = Oklab.gradient(listOf(Oklch(0.45f, 0.18f, 267f), Oklch(1f, 0f, 0f)), floatArrayOf(0f, 1f), steps = 3)
        val (r, g, b) = channels(stops.colors[1]).toList()
        assertTrue("middle ${hex(stops.colors[1])} should lean blue, not red", b > r && g >= r - 8)
    }

    @Test fun `hue loop starts and ends on the same color`() {
        val loop = Oklab.hueLoop(RhythmStyle.RAINBOW_DARK)
        assertEquals(loop.colors.first(), loop.colors.last())
        assertArrayEquals(floatArrayOf(0f, 1f), floatArrayOf(loop.positions.first(), loop.positions.last()), 1e-6f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `gradient rejects mismatched positions`() {
        Oklab.gradient(listOf(Oklch(0.5f, 0f, 0f), Oklch(0.6f, 0f, 0f)), floatArrayOf(0f))
    }

    @Test fun `every grade has dark and light tokens`() {
        Grade.values().forEach { grade ->
            assertTrue("dark $grade", RhythmStyle.DARK.containsKey(grade))
            assertTrue("light $grade", RhythmStyle.LIGHT.containsKey(grade))
            assertTrue("size $grade", RhythmStyle.GRADE_SIZE_DP.containsKey(grade))
        }
    }

    @Test fun `combo transitions fire once at purple gold and rainbow`() {
        assertEquals(listOf(5, 10, 20), (0..120).filter(RhythmStyle::isTierEntry))
        assertEquals(Tier.BASE, RhythmStyle.tier(4))
        assertEquals(Tier.PURPLE, RhythmStyle.tier(5))
        assertEquals(Tier.GOLD, RhythmStyle.tier(10))
        assertEquals(Tier.GOLD, RhythmStyle.tier(19))
        for (count in listOf(20, 30, 50, 100)) {
            val tier = RhythmStyle.tier(count)
            assertEquals(Tier.RAINBOW, tier)
            assertEquals(listOf(Grade.KOOL, Grade.COOL), Grade.entries.filter(tier::colorsGrade))
        }
        assertTrue(Grade.entries.none(Tier.GOLD::colorsGrade))
    }
}
