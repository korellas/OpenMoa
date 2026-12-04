package pe.aioo.openmoa

import android.os.Bundle
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import pe.aioo.openmoa.config.keyboardContext
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.stats.DensityMap
import pe.aioo.openmoa.view.KeyLayout
import pe.aioo.openmoa.view.keyboardview.OpenMoaView
import java.util.Base64

/** Install each store APK with -r on the same test device and pass its version as upgradeStage. */
class CalibrationUpgradeTest {
    @Test fun savedBoundarySurvivesStoreUpgrades() {
        val stage = InstrumentationRegistry.getArguments().getString("upgradeStage")
        assumeTrue(stage in listOf("1.34", "1.35", "1.36"))
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = keyboardContext(instrument.targetContext)
            assertEquals(stage, ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName)
            val prefs = ctx.keyboardPreferences
            val stats = ctx.getSharedPreferences("gesture_counts", android.content.Context.MODE_PRIVATE)
            val fixtures = listOf("upgrade-measured" to "1.34", "upgrade-later" to "1.35", "upgrade-ordinary" to "1.35")
            for ((profile, seedVersion) in fixtures) {
                val board = OpenMoaView(ctx).findViewById<KeyLayout>(
                    ctx.resources.getIdentifier("constraintLayout", "id", ctx.packageName))
                board.profile = profile
                fun layout() {
                    board.requestLayout()
                    board.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY))
                    board.layout(0, 0, 1000, 500)
                }
                layout()
                val counter = "touch.${board.touchMapScope}.ㄷ.0"
                when (stage) {
                    "1.34" -> assertTrue(stats.edit().putLong(counter, 4L).commit())
                    "1.35" -> assertTrue(stats.edit().putLong(counter, 3L).commit())
                    "1.36" -> assertEquals(7L, stats.getLong(counter, 0L))
                }
                if (stage == seedVersion) {
                    val size = (board.densityCells.values.maxOf { it.column } + 1) *
                        (board.densityCells.values.maxOf { it.row } + 1) * DensityMap.SIDE * DensityMap.SIDE
                    val owners = ByteArray(size) { DensityMap.LETTERS.indexOf('ㅇ').toByte() }
                    val pref = if (profile == "upgrade-ordinary") board.ordinaryPref else board.densityPref
                    assertTrue(prefs.edit().putString(pref, Base64.getEncoder().encodeToString(owners)).commit())
                    layout()
                }
                val expectedActive = stage == seedVersion || stage == "1.36"
                assertEquals("$stage ${board.densityPref} applied · stored ${prefs.all.keys.filter { it.startsWith("densityMap.v1.$profile.") || it.startsWith("layout135Restored.$profile.") }}", expectedActive, board.usingDensity)
                val key = board.keys.single { it.defaultLabel == "ㄷ" }
                val owner = board.resolvedKey((key.left + key.right) / 2f, (key.top + key.bottom) / 2f)
                assertEquals("$stage $profile actual DOWN", if (expectedActive) "ㅇ" else "ㄷ", owner?.defaultLabel)
                instrument.sendStatus(0, Bundle().apply {
                    putString("boundary", "$stage $profile ${board.layoutId} -> ${owner?.defaultLabel}")
                })
            }
        }
    }
}
