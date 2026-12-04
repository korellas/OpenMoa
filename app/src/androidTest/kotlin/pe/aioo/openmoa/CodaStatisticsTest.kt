package pe.aioo.openmoa

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import pe.aioo.openmoa.stats.InputStatistics

class CodaStatisticsTest {
    @Test fun distinguishesFormationResolutionAndImmediateSameBaseRetypes() {
        val prefs = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("test_coda_statistics", Context.MODE_PRIVATE)
        val stats = InputStatistics(prefs)
        stats.clear()
        fun tap(base: String, result: String, scope: String = "both") =
            stats.codaInput(null, base, result, scope)

        val stroke = pe.aioo.openmoa.stats.KeyStroke("ㅌ", "compact", null, null, emptyList(), false, 0, 0, 80, 80,
            100, plainTap = true, tapCell = "ㅌ" to 3)
        stats.codaInput(null, "느", "늩", "both", stroke, "ㅌ")
        stats.codaDeleted("늩", "느")
        stats.codaInput(null, "느", "는", "both", stroke.copy(key = "ㄴ", tapCell = "ㄴ" to 40), "ㄴ")
        stats.codaInput("는", null, "ㅂ", null)
        tap("으", "읕")
        stats.codaInput("으", null, "티", null)
        tap("하", "할")
        stats.codaInput(null, null, "핥", null)
        tap("으", "읕")
        stats.codaDeleted("읕", "으")
        stats.resetSession()
        tap("으", "은")
        stats.codaDeleted("은", "으")
        tap("으", "읕", "left")
        stats.finishCoda("읕")

        val counts = InputStatistics(prefs).codaCounts("both")
        assertEquals(1L, counts["tapCells"]?.get("ㅌ/3/ㅌ/ㅌ"))
        assertEquals(mapOf("ㅌ/3/ㅌ/ㅌ/ㄴ" to 1L), counts["retypedCells"])
        assertEquals(mapOf("늩→는" to 1L), counts["retyped"])
        assertEquals(mapOf("는" to 1L), counts["resolved"])
        assertEquals(2L, counts["formed"]?.get("읕"))
        assertEquals(mapOf("읕" to 1L), stats.codaCounts("left")["resolved"])
    }
}
