package pe.aioo.openmoa

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import pe.aioo.openmoa.stats.InputStatistics
import pe.aioo.openmoa.stats.KeyStroke

class VowelRetryTest {
    @Test fun correctionLookupFindsStoredCountsOnBothScreens() {
        val prefs = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("test_correction", Context.MODE_PRIVATE)
        val stats = InputStatistics(prefs)
        stats.clear()
        for (profile in listOf("compact", "wide")) {
            val first = KeyStroke("ㄷ", profile, "오른쪽", null, emptyList(), false, 0, 0, 80, 80, 100)
            stats.stroke(first)
            stats.backspace(200, "ㄷ")
            stats.stroke(first.copy(key = "ㄱ", x = 80, time = 300))
            val pair = stats.totals().single { it.key.startsWith(InputStatistics.correctionPrefix(profile)) }
            assertEquals("ㄷ 오른쪽 → ㄱ", pair.key.removePrefix(InputStatistics.correctionPrefix(profile)))
        }
    }

    @Test fun countsScopedDeleteRetypesAndKeepsTheOriginalFinalLeg() {
        val prefs = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("test_vowel_retry", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val stats = InputStatistics(prefs)
        val wae = KeyStroke("ㅇ", "compact", null, null, emptyList(), false, 0, 0, 80, 80,
            100, vowel = "ㅙ", distributionScope = "both", finalAngle = 180.0, finalThresholdRatio = 1.25f)
        val yeo = wae.copy(time = 400, vowel = "ㅕ", finalAngle = 135.0)
        fun retryCount() = stats.vowelEvidence("both", "ㅇ", "ㅙ", "retyped")
        stats.stroke(wae)
        stats.backspace(200, "왜")
        stats.backspace(250, "ㅇ")
        stats.stroke(yeo)
        assertEquals(1L, retryCount())
        assertEquals(1L, stats.vowelEvidence("both", "ㅇ", "ㅙ", "retyped", "finalDirection.4"))
        assertEquals(1250L, stats.vowelEvidence("both", "ㅇ", "ㅙ", "retyped", "thresholdPermilleSum"))
        stats.backspace(500, "여")
        stats.stroke(wae.copy(time = 650))
        assertEquals(1L, stats.vowelEvidence("both", "ㅇ", "ㅕ", "retyped"))
        stats.stroke(yeo.copy(time = 800))
        for (next in listOf(yeo.copy(time = 1800), yeo.copy(key = "ㄱ"), yeo.copy(distributionScope = "left"), wae.copy(time = 400))) {
            stats.stroke(wae)
            stats.backspace(210, "왜")
            stats.stroke(next)
        }
        stats.stroke(wae)
        stats.backspace(200, "왜")
        stats.resetSession()
        stats.stroke(yeo)
        stats.stroke(wae)
        stats.backspace(200, "외")
        stats.stroke(yeo)
        stats.stroke(wae)
        stats.backspace(200, "왜")
        stats.backspace(300, "ㅇ")
        stats.backspace(350, null)
        stats.stroke(yeo)
        assertEquals(1L, retryCount())
        assertEquals(0L, stats.vowelEvidence("left", "ㅇ", "ㅙ", "retyped"))
        assertEquals(1L, InputStatistics(prefs).vowelEvidence("both", "ㅇ", "ㅙ", "retyped"))
    }
}
