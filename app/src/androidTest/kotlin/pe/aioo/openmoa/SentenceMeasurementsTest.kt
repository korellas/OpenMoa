package pe.aioo.openmoa

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import pe.aioo.openmoa.stats.KeyContact
import pe.aioo.openmoa.stats.SentenceMeasurements

class SentenceMeasurementsTest {
    @Test fun oldStrokesHaveNoInventedCoordinatesAndResetOnlyClearsTheSelectedScope() {
        val prefs = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("test_sentence_upgrade", Context.MODE_PRIVATE)
        prefs.edit().clear().putInt("sentence.compact.BOTH.count", 1)
            .putString("sentence.compact.BOTH.0", """["작","ㅈ","ㅏ",[10,15],23]""").commit()
        val cover = SentenceMeasurements(prefs, "compact.BOTH")
        val unfolded = SentenceMeasurements(prefs, "wide.BOTH")
        assertFalse(cover.read().single().retried)
        assertTrue(cover.contacts().isEmpty())
        val miss = KeyContact("ㄴ", .5f, .1f, "ㅈ", .5f, 1.1f)
        unfolded.add(miss)
        cover.recordBackspace()
        cover.clear()
        assertEquals(0, cover.deletes)
        assertTrue(cover.read().isEmpty())
        assertEquals(listOf(miss), unfolded.contacts())
        unfolded.markRetained(listOf(0))
        assertEquals(listOf(miss.copy(retained = true)), unfolded.contacts())
    }
}
