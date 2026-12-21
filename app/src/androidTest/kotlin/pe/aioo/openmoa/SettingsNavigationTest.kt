package pe.aioo.openmoa

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.SeekBar
import android.widget.TextView
import android.widget.EditText
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import pe.aioo.openmoa.config.manualLengthKey
import pe.aioo.openmoa.hangul.LengthCalibration
import pe.aioo.openmoa.hangul.SentenceStroke
import pe.aioo.openmoa.stats.SentenceMeasurements
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import pe.aioo.openmoa.config.KeyDimension
import pe.aioo.openmoa.config.SPLIT_ENGLISH_WIDTH
import pe.aioo.openmoa.config.calibrationHand
import pe.aioo.openmoa.config.keyboardProfile
import pe.aioo.openmoa.config.keyDistancePx
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.config.splitEnglishWidth
import pe.aioo.openmoa.view.ContactBoard
import pe.aioo.openmoa.stats.KeyContact
import pe.aioo.openmoa.stats.DensityMap
import pe.aioo.openmoa.view.EditableKey

class SettingsNavigationTest {
    @Test fun guidedTrialRestoresManualLengthAfterRecreation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.keyboardPreferences
        val hand = prefs.calibrationHand()
        val profile = context.keyboardProfile
        val scope = "$profile.$hand"
        val manual = manualLengthKey(profile, hand)
        val length = "distance.$scope.*"
        val store = context.getSharedPreferences("practice_samples", 0)
        check(store.all.keys.none { it.startsWith("sentence.$scope.") })
        check(!prefs.contains(length) && !prefs.contains(manual) && !prefs.contains("lengthEnabled.$scope"))
        val records = SentenceMeasurements(store, scope)
        try {
            prefs.edit().putInt(manual, 24).apply()
            repeat(LengthCalibration.ROUNDS) {
                records.add(SentenceStroke(null, "ㄱ", null, emptyList(), 3f, expectedTap = true))
                records.add(SentenceStroke(null, "ㄱ", null, emptyList(), 17f, expectedTap = false))
            }
            val intent = Intent(context, PracticeActivity::class.java)
                .putExtra("guidedProfile", profile).putExtra("showResult", true)
            ActivityScenario.launch<PracticeActivity>(intent).use { scenario ->
                scenario.onActivity {
                    assertEquals(24, prefs.getInt(manual, 0))
                    assertFalse(prefs.contains(length))
                    val views = it.findViewById<android.view.ViewGroup>(android.R.id.content)
                    val input = views.descendants.filterIsInstance<EditText>().single()
                    val prompt = (input.parent as android.view.ViewGroup).let { page ->
                        (page.getChildAt(page.indexOfChild(input) - 1) as TextView).text
                    }
                    input.setText(prompt)
                    it.choose("보정 적용하기")
                    assertEquals(10, prefs.getInt(length, 0))
                    assertFalse(prefs.contains(manual))
                }
                scenario.recreate()
                scenario.onActivity {
                    val views = it.findViewById<android.view.ViewGroup>(android.R.id.content)
                    views.descendants.filterIsInstance<EditText>().single().setText("ㅋ")
                    it.choose("오류율 비교하기")
                    assertTrue(views.descendants.filterIsInstance<TextView>().any { v -> v.text.contains("오류가 늘었어요") })
                    it.choose("이전 설정으로 복원")
                    assertEquals(24, prefs.getInt(manual, 0))
                    assertFalse(prefs.contains(length))
                    assertTrue(records.count > 0)
                }
            }
        } finally {
            prefs.edit().remove(manual).remove(length).apply()
            records.clear()
        }
    }

    @Test fun calibrationSwitchesRestoreSavedValuesIndependently() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val prefs = activity.keyboardPreferences
                val profile = activity.keyboardProfile
                val hand = prefs.calibrationHand()
                val scope = "$profile.$hand"
                fun board() = ContactBoard(activity, profile, hand, emptyList()).board
                val layout = board()
                val edge = layout.adaptive.edges.first { it.target == "ㄴ" }
                val rules = "codaRules.${layout.adaptiveScope}"
                val length = "distance.$scope.ㄴ"
                val previous = prefs.all
                val keys = listOf(rules, length, "adaptiveEnabled.$scope", "codaEnabled.$scope", "lengthEnabled.$scope")
                try {
                    prefs.edit().putStringSet(rules, setOf(edge.encode())).putInt(length, 47)
                        .putBoolean("adaptiveEnabled.$scope", false).remove("codaEnabled.$scope")
                        .remove("lengthEnabled.$scope").apply()
                    activity.choose("타점과 긋기 조정")
                    assertTrue(board().codaBoundaries.isEmpty())
                    activity.choose("홑받침 전용 경계 사용")
                    assertTrue(edge in board().codaBoundaries)
                    val calibrated = activity.keyDistancePx(profile, "ㄴ", hand)
                    activity.choose("긋기 길이 보정 사용")
                    assertTrue(activity.keyDistancePx(profile, "ㄴ", hand) != calibrated)
                    assertTrue(edge in board().codaBoundaries)
                    assertEquals(47, prefs.getInt(length, 0))
                    activity.choose("홑받침 전용 경계 사용")
                    assertTrue(board().codaBoundaries.isEmpty())
                    activity.choose("긋기 길이 보정 사용")
                    assertEquals(calibrated, activity.keyDistancePx(profile, "ㄴ", hand), 0f)
                    assertEquals(setOf(edge.encode()), prefs.getStringSet(rules, null))
                    assertFalse(prefs.getBoolean("adaptiveEnabled.$scope", true))
                } finally {
                    val edit = prefs.edit()
                    for (key in keys) when (val old = previous[key]) {
                        is Boolean -> edit.putBoolean(key, old)
                        is Int -> edit.putInt(key, old)
                        is Set<*> -> edit.putStringSet(key, old.filterIsInstance<String>().toSet())
                        else -> edit.remove(key)
                    }
                    edit.apply()
                }
            }
        }
    }

    private fun KeyboardSettingsScreen.choose(label: String) {
        val root = findViewById<android.view.ViewGroup>(android.R.id.content)
        val text = root.descendants.filterIsInstance<TextView>().first { it.text.toString() == label }
        generateSequence<View>(text) { it.parent as? View }.first { it.isClickable }.performClick()
    }

    @Test fun correctionStatisticsAndPersonalSettingsOpenDirectlyAndSurviveRecreation() {
        fun SettingsActivity.labels() = findViewById<android.view.ViewGroup>(android.R.id.content)
            .descendants.filterIsInstance<TextView>().map { it.text.toString() }.toSet()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { it.choose("보정 효과 통계") }
            scenario.recreate()
            scenario.onActivity {
                val labels = it.labels()
                assertTrue(labels.containsAll(listOf("평소 입력 기록하기", "적용", "직후 삭제", "자음 경계", "첫 긋기", "되돌림")))
                assertFalse("리듬 기록" in labels)
            }
        }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.choose("문맥 보정과 개인 사전")
                assertTrue(it.labels().containsAll(listOf("개인 사전 학습 및 사용", "긋기·되돌림 각도 미세 보정")))
            }
        }
    }

    @Test fun detailShowsRecordedTouchesOnTheAppliedMap() {
        fun SettingsActivity.map() = findViewById<android.view.ViewGroup>(android.R.id.content)
            .descendants.filterIsInstance<ContactBoard>().single()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            var counter = ""
            var model = ""
            var priorCount: Long? = null
            var priorTotal = 0L
            var priorModel: String? = null
            try {
                scenario.onActivity { activity ->
                    val root = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
                    assertFalse(root.descendants.any { it is ContactBoard })
                    activity.choose("타점과 긋기 조정")
                    activity.choose("타점 지도 보기")
                    val map = activity.map()
                    val board = map.board
                    priorTotal = map.ordinaryCount("ㄷ")
                    val bins = activity.getSharedPreferences("gesture_counts", 0)
                    counter = "touch.${board.touchMapScope}.ㄷ.0"
                    model = board.ordinaryPref
                    priorCount = if (bins.contains(counter)) bins.getLong(counter, 0) else null
                    priorModel = activity.keyboardPreferences.getString(model, null)
                    val cells = board.densityCells.values
                    val size = (cells.maxOf { it.column } + 1) * (cells.maxOf { it.row } + 1) * DensityMap.SIDE * DensityMap.SIDE
                    val owners = ByteArray(size) { DensityMap.LETTERS.indexOf('ㅇ').toByte() }
                    activity.keyboardPreferences.edit().putString(model, java.util.Base64.getEncoder().encodeToString(owners)).apply()
                    bins.edit().putLong(counter, (priorCount ?: 0L) + 7L).apply()
                }
                scenario.recreate()
                scenario.onActivity { activity ->
                    val map = activity.map()
                    assertTrue(map.isShown && map.ordinary)
                    assertEquals(priorTotal + 7L, map.ordinaryCount("ㄷ"))
                    assertEquals(priorTotal + 7L, map.touchCounts()["ㄷ"])
                    assertTrue(map.contentDescription.contains("평소 입력 지도"))
                    val key = map.board.keys.single { it.defaultLabel == "ㄷ" }
                    assertEquals("ㅇ", map.board.resolvedKey(key.x + key.width / 2f, key.y + key.height / 2f)?.defaultLabel)
                    activity.choose("측정 문장 ${map.plottedCount}회")
                    assertFalse(map.ordinary)
                    assertTrue(map.board.usingDensity)
                }
            } finally {
                scenario.onActivity { activity ->
                    if (model.isNotEmpty()) {
                        activity.keyboardPreferences.edit().putString(model, priorModel).apply()
                        val edit = activity.getSharedPreferences("gesture_counts", 0).edit()
                        priorCount?.let { edit.putLong(counter, it) } ?: edit.remove(counter)
                        edit.apply()
                    }
                }
            }
        }
    }

    @Test fun measuredFrequencyUsesTheHitEvenWhenThePromptAskedForAnotherKey() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.choose("타점과 긋기 조정")
                activity.choose("타점 지도 보기")
                val home = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
                    .descendants.filterIsInstance<ContactBoard>().single()
                val misses = List(4) { KeyContact("ㄷ", .5f, .5f, "ㅈ", null, null) }
                val hit = KeyContact("ㅈ", .5f, .5f, "ㅈ", .5f, .5f)
                val map = ContactBoard(activity, home.board.profile, home.board.inputHand, misses + hit, groupByTarget = false)
                assertEquals(mapOf("ㄷ" to 4L, "ㅈ" to 1L), map.touchCounts())
            }
        }
    }

    @Test fun splitEnglishWidthSurvivesRecreationAndUndoRestoresTheDefault() {
        val prefs = InstrumentationRegistry.getInstrumentation().targetContext.keyboardPreferences
        val position = "position.wide.en"
        val oldPosition = prefs.getString(position, null)
        val oldWidth = prefs.all[SPLIT_ENGLISH_WIDTH] as? Int
        try {
            prefs.edit().putString(position, "SPLIT").remove(SPLIT_ENGLISH_WIDTH).apply()
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun slider(activity: SettingsActivity) = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
                    .descendants.filterIsInstance<SeekBar>().single { it.contentDescription == "분할 키 너비" }
                scenario.onActivity { activity ->
                    activity.choose("키 편집")
                    if (activity.keyboardProfile != "wide") activity.choose("펼친 화면")
                    activity.choose("영문 자판")
                    val args = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 100f) }
                    assertTrue(slider(activity).performAccessibilityAction(
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args))
                    assertEquals(100, prefs.splitEnglishWidth)
                }
                scenario.recreate()
                scenario.onActivity { activity ->
                    assertEquals(100, slider(activity).progress)
                    activity.choose("마지막 변경 되돌리기")
                    assertFalse(prefs.contains(SPLIT_ENGLISH_WIDTH))
                    assertEquals(prefs.splitEnglishWidth, slider(activity).progress)
                }
            }
        } finally {
            val edit = prefs.edit().putString(position, oldPosition)
            if (oldWidth != null) edit.putInt(SPLIT_ENGLISH_WIDTH, oldWidth) else edit.remove(SPLIT_ENGLISH_WIDTH)
            assertTrue(edit.commit())
        }
    }

    @Test fun restoringKeyShapePreservesBindingsAndUndoSurvivesRecreation() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            var width = ""
            var hold = ""
            var previousWidth: Int? = null
            var previousHold: String? = null
            try {
                scenario.onActivity { activity ->
                    activity.choose("키 편집")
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
