package pe.aioo.openmoa.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pe.aioo.openmoa.view.RhythmScore.Grade

class KeyBeamStyleTest {
    @Test
    fun `beam rises 0_6 key heights plus extra above the key`() {
        assertEquals(30 + 9, KeyBeamStyle.reach(faceTop = 200, faceHeight = 50, extraPx = 9f, lifts = true))
    }

    @Test
    fun `beam never rises past the top of the keyboard`() {
        assertEquals(10, KeyBeamStyle.reach(faceTop = 10, faceHeight = 50, extraPx = 9f, lifts = true))
        assertEquals(0, KeyBeamStyle.reach(faceTop = 0, faceHeight = 50, extraPx = 9f, lifts = true))
    }

    @Test
    fun `POOR and BAD stay inside the key`() {
        assertFalse(KeyBeamStyle.of(Grade.POOR).lifts)
        assertFalse(KeyBeamStyle.of(Grade.BAD).lifts)
        assertEquals(0, KeyBeamStyle.reach(200, 50, 9f, KeyBeamStyle.of(Grade.BAD).lifts))
    }

    @Test
    fun `strong grades are the brightest and longest`() {
        val kool = KeyBeamStyle.of(Grade.KOOL)
        Grade.entries.forEach { grade ->
            val spec = KeyBeamStyle.of(grade)
            assertTrue(spec.strength <= kool.strength)
            assertTrue(spec.durationMs <= kool.durationMs)
        }
    }

    @Test
    fun `every grade has a dark and a light color`() {
        Grade.entries.forEach { grade ->
            KeyBeamStyle.color(grade, night = true)
            KeyBeamStyle.color(grade, night = false)
        }
        assertEquals(RhythmStyle.DARK.getValue(Grade.KOOL).glow, KeyBeamStyle.color(Grade.KOOL, night = true))
    }

    @Test
    fun `scale rises from half to full then drifts slightly`() {
        assertEquals(KeyBeamStyle.RISE_FROM, KeyBeamStyle.scaleAt(0f), 1e-6f)
        assertEquals(1f, KeyBeamStyle.scaleAt(KeyBeamStyle.RISE_PART), 1e-6f)
        assertEquals(1f + KeyBeamStyle.OVERSHOOT, KeyBeamStyle.scaleAt(1f), 1e-6f)
    }

    @Test
    fun `alpha holds while rising and reaches zero at the end`() {
        assertEquals(1f, KeyBeamStyle.alphaAt(0f), 0f)
        assertEquals(1f, KeyBeamStyle.alphaAt(KeyBeamStyle.RISE_PART / 2), 0f)
        assertEquals(0f, KeyBeamStyle.alphaAt(1f), 1e-6f)
    }
}
