package pe.aioo.openmoa

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pe.aioo.openmoa.stats.InputStatistics
import pe.aioo.openmoa.view.RhythmScore
import pe.aioo.openmoa.view.RhythmScore.Grade

class RhythmStatisticsTest {
    @Test fun recentSessionReplacesCountsButPreservesTheRecordAndTotals() {
        val prefs = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("test_rhythm", Context.MODE_PRIVATE)
        val stats = InputStatistics(prefs)
        stats.clear()
        stats.recordRhythm(RhythmScore().apply {
            hit(.5f, .5f, 0)
            hit(.5f, .5f, 250)
            breakCombo(350)
        })
        stats.recordRhythm(RhythmScore().apply {
            hit(.5f, .25f, 0)
            hangul(null, null, "한", 650)
        })
        stats.recordRhythm(RhythmScore())
        val saved = InputStatistics(prefs)
        assertEquals(2L, saved.rhythmBest)
        assertEquals(1L, saved.rhythmMax)
        assertEquals(3L, saved.rhythmStrokes)
        assertEquals(650L, saved.rhythmMs)
        assertEquals(0L, saved.recent(Grade.KOOL))
        assertEquals(1L, saved.recent(Grade.COOL))
        assertEquals(2L, saved.lifetime(Grade.KOOL))
        assertEquals(1L, saved.lifetime(Grade.BAD))
        assertTrue(saved.totals().isEmpty())
        saved.clear()
        assertEquals(0L, saved.rhythmBest)
        assertEquals(0L, saved.lifetime(Grade.KOOL))
    }
}
