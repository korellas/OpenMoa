package pe.aioo.openmoa

import android.content.Intent
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.view.descendants
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import pe.aioo.openmoa.config.*
import pe.aioo.openmoa.hangul.SentenceStroke
import pe.aioo.openmoa.stats.*
import pe.aioo.openmoa.view.ContactBoard
import pe.aioo.openmoa.view.KeyLayout

class SentenceFeedbackTest {
    @Test fun olderSpaceCaptionsCompareUsingTheSameKeyAsThePrompt() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = ctx.getSharedPreferences("space_contact_test", 0)
        val records = SentenceMeasurements(prefs, "history")
        val rows = listOf(
            """["띄어쓰기",0.6,0.4,"␣",0.6,0.4]""",
            """["␣",0.6,0.4,"␣",0.6,0.4]""",
            """["띄어쓰기",0.6,0.4,null,null,null]""",
            """["띄어쓰기",0.6,0.4,"ㅍ",0.5,1.1]""",
            """["ㅍ",0.5,0.9,"␣",0.4,-0.1]"""
        )
        try {
            prefs.edit().putString("sentence.history.touch.0", rows.joinToString("\n"))
                .putInt("sentence.history.touch.count", rows.size).apply()
            val contacts = records.contacts()
            assertEquals(listOf("␣", "␣", "␣", "␣", "ㅍ"), contacts.map { it.key })
            assertEquals(listOf("␣", "␣", null, "ㅍ", "␣"), contacts.map { it.intended })
        } finally {
            records.clear()
        }
    }

    @Test fun uncertainTouchesOfferATwoKeySentenceAndOnlyVerifiedDataChangesHitTesting() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val prefs = ctx.keyboardPreferences
        val scope = "${ctx.keyboardProfile}.BOTH"
        val store = ctx.getSharedPreferences("practice_samples", 0)
        val records = SentenceMeasurements(store,scope)
        check(records.contacts().isEmpty())
        val previousHand = prefs.getString("anglePreset",null)
        prefs.edit().putString("anglePreset","BOTH").commit()
        val activity = inst.startActivitySync(Intent(ctx,PracticeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("showResult",true)) as PracticeActivity
        var ruleKey = ""
        var challengeKey = ""
        try {
            inst.runOnMainSync {
                val views = activity.findViewById<ViewGroup>(android.R.id.content)
                views.descendants.filterIsInstance<Button>().single { it.text == "타점 지도와 보정 상세 보기" }.performClick()
                val board = views.descendants.filterIsInstance<ContactBoard>().single().board
                ruleKey = "adaptiveRules.${board.adaptiveScope}"
                challengeKey = "challenge.${board.adaptiveScope}"
                fun touch(key: String, x: Float, expected: String?, source: String) {
                    records.add(KeyContact(key,x,.5f,expected,null,null,physical = PhysicalTouch(key,x,.5f,board.layoutId,source)))
                }
                repeat(4) { touch("ㄷ",.02f,null,"old") }
                activity.finish()
            }
            inst.waitForIdleSync()
            val result = inst.startActivitySync(Intent(ctx,PracticeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("showResult",true)) as PracticeActivity
            inst.runOnMainSync {
                val root = result.findViewById<ViewGroup>(android.R.id.content)
                assertFalse(root.descendants.filterIsInstance<Button>().any { it.text.contains("경계 확인 문장") })
                root.descendants.filterIsInstance<Button>().single { it.text == "타점 지도와 보정 상세 보기" }.performClick()
                val board = root.descendants.filterIsInstance<ContactBoard>().single().board
                val button = root.descendants.filterIsInstance<Button>().single { it.text == "ㄷ · ㅈ 경계 확인 문장 (선택)" }
                assertTrue(board.layers.virtual.isEmpty())
                button.performClick()
                val challenge = store.getString(challengeKey,null)!!
                val input = root.descendants.filterIsInstance<EditText>().single()
                for ((key,x,target,prompt) in listOf(
                    listOf("ㄷ","0.02","ㅈ","A"),listOf("ㄷ","0.04","ㅈ","A"),listOf("ㄷ","0.01","ㅈ","B"),
                    listOf("ㄷ","0.1","ㄷ","B"),listOf("ㅈ","0.93","ㅈ","B"))) {
                    records.add(KeyContact(key,x.toFloat(),.5f,target,null,null,physical = PhysicalTouch(key,x.toFloat(),.5f,board.layoutId,prompt)))
                }
                input.setText(challenge)
                root.descendants.filterIsInstance<Button>().single { it.text == "경계 확인 결과 보기" }.performClick()
                val active = root.descendants.filterIsInstance<ContactBoard>().single().board
                assertEquals("ㅈ",active.layers.virtual.single().target)
                assertTrue(root.descendants.filterIsInstance<TextView>().any {
                    it.text.startsWith("방금 확인한 ㄷ · ㅈ") && it.text.contains("키별 입력 경계 보정")
                })
                assertTrue(prefs.getStringSet(ruleKey,emptySet())!!.isNotEmpty())
                result.finish()
            }
        } finally {
            records.clear()
            store.edit().remove(challengeKey).commit()
            prefs.edit().remove(ruleKey).putString("anglePreset",previousHand).commit()
        }
    }

    @Test fun selectingMeasurementHandAndApplyingSentenceRecommendationsUpdatesLiveSettings() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val display = ctx.keyboardProfile
        val scope = "$display.LEFT"
        val prefs = ctx.keyboardPreferences
        val records = SentenceMeasurements(ctx.getSharedPreferences("practice_samples", 0), scope)
        val ownPrefs = listOf("anglePreset","calibrated.$scope.*","distance.$scope.*","touchBoundary.$scope")
        val old = prefs.all.filterKeys { it in ownPrefs }
        check(records.count == 0 && records.contacts().isEmpty()) { "This test requires an unused left-hand measurement profile" }
        fun start(result: Boolean) = inst.startActivitySync(Intent(ctx,PracticeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("showResult",result)) as PracticeActivity
        try {
            prefs.edit().putString("anglePreset","RIGHT").apply()
            val entry = start(false)
            inst.runOnMainSync {
                val views = entry.findViewById<ViewGroup>(android.R.id.content)
                assertFalse(views.descendants.any { it is EditText })
                views.descendants.filterIsInstance<RadioButton>().first { it.text == AnglePreset.LEFT.label }.performClick()
                val input = views.descendants.filterIsInstance<EditText>().single()
                input.requestFocus()
                input.setText("작으")
                input.setSelection(input.length())
                val measurementBoard = ContactBoard(ctx, display, AnglePreset.LEFT, emptyList()).board
                val tieut = measurementBoard.keys.single { it.defaultLabel == "ㅌ" }
                PracticeActivity.contact!!.invoke(measurementBoard, tieut.x + tieut.width / 2, tieut.y + 1)
                PracticeActivity.sample!!.invoke("ㅌ", emptyList(), null, 1f, null, null)
                val wrong = records.contacts().single()
                assertEquals(TouchRole.SIMPLE_CODA, wrong.role)
                assertTrue(wrong.plainCodaTap)
                assertEquals("ㄴ", wrong.intended)
                val stroke = records.read().single()
                assertEquals(0, stroke.contactIndex)
                assertEquals("ㄴ", stroke.expectedCoda)
                assertEquals("ㅌ", stroke.key)
                input.setText("작은")
                input.setSelection(input.length())
                val space = measurementBoard.keys.single { it.id == R.id.spaceKey }
                PracticeActivity.contact!!.invoke(measurementBoard, space.x + space.width / 2, space.y + space.height / 2)
                val spaceHit = records.contacts().last()
                assertEquals(space.defaultLabel, spaceHit.intended)
                assertEquals(spaceHit.intended, spaceHit.key)
                records.clear()
                input.setText("작ㄴ다배 위에서")
                val marked = input.text.getSpans(0, input.length(), android.text.style.ForegroundColorSpan::class.java)
                    .map { input.text.getSpanStart(it) }
                assertEquals(listOf(1, 2), marked.sorted())
                input.setText("작은 배 위에서")
                assertEquals(0, input.text.getSpans(0,input.length(),android.text.style.ForegroundColorSpan::class.java).size)
                views.descendants.filterIsInstance<RadioButton>().first { it.text == AnglePreset.RIGHT.label }.performClick()
                views.descendants.filterIsInstance<RadioButton>().first { it.text == AnglePreset.LEFT.label }.performClick()
                assertEquals("작은 배 위에서", views.descendants.filterIsInstance<EditText>().single().text.toString())
                assertEquals(AnglePreset.RIGHT, prefs.calibrationHand())
                entry.finish()
            }
            repeat(8) { i ->
                listOf("가","그","가", if(i%2==0) "가" else "그").forEach { syllable ->
                    records.add(SentenceStroke(syllable[0],"ㄱ",null,listOf(if(syllable=="가") 24.0 else 55.0),17f,expectedTap=false))
                }
                records.add(SentenceStroke(null,"ㄱ",null, emptyList(),3f,expectedTap=true))
                records.add(KeyContact("ㄷ",.5f,.45f,"ㄷ",.5f,.45f))
                if (i%2 == 0) records.add(KeyContact("ㄷ",.03f,.5f,"ㅈ",1.03f,.5f))
            }
            prefs.edit().putString("anglePreset","LEFT").apply()
            val result = start(true)
            inst.runOnMainSync {
                val views = result.findViewById<ViewGroup>(android.R.id.content)
                fun board() = views.descendants.filterIsInstance<ContactBoard>().single().board
                fun bounds(b: KeyLayout): Rect = Rect().also { b.findViewById<View>(R.id.jieutKey).getHitRect(it) }
                assertTrue(views.descendants.filterIsInstance<ContactBoard>().none())
                assertTrue(views.descendants.filterIsInstance<Button>().none { it.text == "확률 타점 판정 비교" })
                views.descendants.filterIsInstance<Button>().single { it.text == "타점 지도와 보정 상세 보기" }.performClick()
                val before = bounds(board())
                fun status(title: String) = views.descendants.filterIsInstance<TextView>().first { it.text.startsWith("$title   ") }.text.toString()
                assertTrue(status("타점 보정").contains("추천 대기"))
                assertTrue(status("긋기 각도 보정").contains("후보 대기"))
                fun anglePlot() = views.descendants.filterIsInstance<pe.aioo.openmoa.view.CalibrationPlot>().single()
                assertNotNull(anglePlot().proposed)
                val heat = views.descendants.filterIsInstance<Switch>().single { it.text == "터치 밀도 히트맵" }
                val evaluated = requireNotNull(records.shadowEnds)
                val trainingCount = records.trainingCount
                records.add(SentenceStroke('가', "ㄱ", "ㅡ", listOf(24.0), 17f,
                    expectedTap = false, shadowVowel = "ㅏ"))
                heat.performClick()
                views.descendants.filterIsInstance<Button>().single { it.text == "타점 지도와 보정 상세 접기" }.performClick()
                views.descendants.filterIsInstance<Button>().single { it.text == "타점 지도와 보정 상세 보기" }.performClick()
                assertEquals(trainingCount, records.trainingCount)
                assertEquals(evaluated, records.shadowEnds)
                assertTrue(views.descendants.filterIsInstance<TextView>().any {
                    it.text.contains("후속 문장 모음 1회") && it.text.contains("회복 1회 · 새 오타 0회")
                })
                assertFalse(views.descendants.filterIsInstance<ContactBoard>().single().heatmap)
                views.descendants.filterIsInstance<Button>().single { it.text == "왼손용 · 공통 측정 각도 적용" }.performClick()
                assertEquals(evaluated, prefs.getString("calibrated.$scope.*", null))
                views.descendants.filterIsInstance<Button>().single { it.text == "공통 이전 각도로 되돌리기" }.performClick()
                assertFalse(prefs.contains("calibrated.$scope.*"))
                views.descendants.filterIsInstance<Button>().single { it.text == "왼손용 · 공통 측정 각도 적용" }.performClick()
                assertFalse(prefs.contains("distance.$scope.*"))
                val apply = views.descendants.filterIsInstance<Button>().single { it.text.startsWith("왼손용에 적용") }
                assertTrue(apply.text.contains("터치 경계"))
                apply.performClick()
                assertEquals(10,prefs.keyDistance(display,"ㄱ"))
                assertEquals(pe.aioo.openmoa.hangul.SwipeDirection.RIGHT, prefs.keyAngles(display,"ㄱ").classify(24.0).first)
                assertTrue(status("타점 보정").contains("적용 중"))
                assertTrue(status("키별 입력 경계").contains("ㄷ→ㅈ"))
                assertTrue(status("키별 입력 경계").contains("저장한 보정"))
                assertTrue(status("긋기 각도 보정").contains("적용 중"))
                assertNull(anglePlot().proposed)
                assertTrue(board().boundaryAdjusted)
                assertEquals(before, bounds(board()))
                assertEquals("ㅈ", board().resolvedKey(before.right + 0.5f, before.exactCenterY())?.defaultLabel)
                val preview = views.descendants.filterIsInstance<ContactBoard>().single()
                fun probe(view: View, x: Float, y: Float) {
                    val time = android.os.SystemClock.uptimeMillis()
                    val down = android.view.MotionEvent.obtain(time, time, android.view.MotionEvent.ACTION_DOWN, x, y, 0)
                    view.onTouchEvent(down)
                    down.action = android.view.MotionEvent.ACTION_CANCEL
                    view.onTouchEvent(down)
                    down.recycle()
                    view.performClick()
                }
                val w = preview.board.width
                val h = preview.board.height
                preview.layout(0, 0, w, h)
                probe(preview, before.right + .5f, before.exactCenterY())
                assertTrue(views.descendants.filterIsInstance<TextView>().any { it.text.startsWith("표시된 키 ㄷ · 일반 입력 ㅈ") })
                assertEquals("ㄷ", preview.selectedKey)
                val plot = anglePlot()
                plot.layout(0, 0, 800, 400)
                val axis = pe.aioo.openmoa.view.AngleAxis(plot.width,plot.resources.displayMetrics.density)
                probe(plot, axis.x(90.0), 100f)
                assertTrue(views.descendants.filterIsInstance<TextView>().any { it.text.startsWith("90.0° → → ㅏ") })
                views.descendants.filterIsInstance<Button>().single { it.text == "전체 키 보기" }.performClick()
                assertNull(preview.selectedKey)
                assertFalse(prefs.contains("distance.$display.RIGHT.*"))
                result.finish()
            }
        } finally {
            records.clear()
            val edit = prefs.edit()
            ownPrefs.forEach { edit.remove(it) }
            for ((k,v) in old) when(v) { is String -> edit.putString(k,v); is Int -> edit.putInt(k,v) }
            edit.commit()
        }
    }
}
