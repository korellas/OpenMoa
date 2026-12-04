package pe.aioo.openmoa

import android.view.View
import android.widget.TextView
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import pe.aioo.openmoa.config.KeyDimension
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.view.EditableKey

class SettingsNavigationTest {
    private fun SettingsActivity.choose(label: String) {
        val root = findViewById<android.view.ViewGroup>(android.R.id.content)
        val text = root.descendants.filterIsInstance<TextView>().first { it.text.toString() == label }
        generateSequence<View>(text) { it.parent as? View }.first { it.isClickable }.performClick()
    }

    @Test fun restoringKeyShapePreservesBindingsAndUndoSurvivesRecreation() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            var width = ""
            var hold = ""
            var previousWidth: Int? = null
            var previousHold: String? = null
            try {
                scenario.onActivity { activity ->
                    activity.choose("자판 편집")
                    activity.choose("영문 자판")
                    val key = activity.findViewById<EditableKey>(R.id.vKey)
                    width = key.geometryPrefix + KeyDimension.WIDTH.name
                    hold = "${key.keyId}.hold.text"
                    val prefs = activity.keyboardPreferences
                    previousWidth = if (prefs.contains(width)) prefs.getInt(width, 100) else null
                    previousHold = prefs.getString(hold, null)
                    prefs.edit().putInt(width, 115).putString(hold, "테스트").apply()
                    key.performClick()
                    activity.choose("이 화면의 크기·위치·글자 크기 복원")
                    assertFalse(prefs.contains(width))
                    assertEquals("테스트", prefs.getString(hold, null))
                }
                scenario.recreate()
                scenario.onActivity { activity ->
                    val prefs = activity.keyboardPreferences
                    activity.choose("마지막 변경 되돌리기")
                    assertEquals(115, prefs.getInt(width, 0))
                    activity.choose("키 동작 복원 · 두 화면")
                    assertFalse(prefs.contains(hold))
                    assertEquals(115, prefs.getInt(width, 0))
                    activity.choose("마지막 변경 되돌리기")
                    assertEquals("테스트", prefs.getString(hold, null))
                }
            } finally {
                scenario.onActivity { activity ->
                    if (width.isNotEmpty() && hold.isNotEmpty()) {
                        val edit = activity.keyboardPreferences.edit().putString(hold, previousHold)
                        previousWidth?.let { edit.putInt(width, it) } ?: edit.remove(width)
                        edit.apply()
                    }
                }
            }
        }
    }
}
