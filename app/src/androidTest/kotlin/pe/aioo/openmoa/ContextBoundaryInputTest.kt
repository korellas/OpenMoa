package pe.aioo.openmoa

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import pe.aioo.openmoa.config.keyboardContext
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.hangul.ContextBoundary
import pe.aioo.openmoa.hangul.PersonalDictionary
import pe.aioo.openmoa.stats.DensityMap
import pe.aioo.openmoa.stats.ContextCorrection
import pe.aioo.openmoa.stats.InputStatistics
import pe.aioo.openmoa.view.KeyLayout
import pe.aioo.openmoa.view.EditableKey
import pe.aioo.openmoa.view.contextHit
import pe.aioo.openmoa.view.KeyboardFrameLayout
import pe.aioo.openmoa.view.keyboardview.OpenMoaView
import pe.aioo.openmoa.view.message.StringKeyMessage

class ContextBoundaryInputTest {
    @Test fun onlyOneImmediateBackspaceCountsAndClearingRemovesTheCounts() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = ctx.getSharedPreferences("test_context_counts", Context.MODE_PRIVATE)
        val stats = InputStatistics(prefs)
        stats.clear()
        try {
            val kind = ContextCorrection.FIRST_SWIPE
            stats.correctionApplied(kind, 0)
            stats.backspace(100, null)
            stats.backspace(200, null)
            stats.correctionApplied(kind, 300)
            stats.backspace(301 + InputStatistics.RETRY_MS, null)
            stats.correctionApplied(kind, 2000)
            stats.resetSession()
            stats.backspace(2010, null)
            stats.correctionApplied(ContextCorrection.RETURN, 2500)
            stats.correctionApplied(ContextCorrection.CONSONANT, 2600)
            stats.backspace(2700, null)
            assertEquals(3L, InputStatistics(prefs).applied(kind))
            assertEquals(1L, stats.deleted(kind))
            assertEquals(0L, stats.deleted(ContextCorrection.RETURN))
            assertEquals(1L, stats.deleted(ContextCorrection.CONSONANT))
            assertTrue(stats.totals().isEmpty())
            stats.correctionApplied(kind, 3000)
            InputStatistics(prefs).clear()
            stats.backspace(3050, null)
            assertTrue(prefs.all.isEmpty())
        } finally {
            stats.clear()
        }
    }

    @Test fun personalCountsRequireConsentAndRepetitionAndCanBeCleared() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = ctx.getSharedPreferences("test_personal_dictionary", Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        try {
            val dictionary = PersonalDictionary(prefs)
            val model = ContextBoundary(JSONObject())
            repeat(4) { dictionary.learn("사다") }
            assertTrue(prefs.all.isEmpty())
            dictionary.enabled = true
            repeat(2) { dictionary.learn("사다") }
            assertNull(model.weights("사", "ㅏ", dictionary))
            assertEquals(0.0, model.angleWidth("사", "ㄷ", "ㅡ", "ㅏ", dictionary), 0.0)
            dictionary.learn("사다")
            assertTrue(model.angleWidth("사", "ㄷ", "ㅡ", "ㅏ", dictionary) > 0)
            val learned = model.weights("사", "ㅏ", PersonalDictionary(prefs))!!.prior
            assertTrue(learned[DensityMap.LETTERS.indexOf('ㄷ')] > learned[DensityMap.LETTERS.indexOf('ㄹ')])
            assertNull(model.weights("사", null, dictionary))
            assertNull(model.weights("사", "ㅗ", dictionary))
            assertTrue(prefs.all.values.all { it is Int || it is Boolean })
            dictionary.enabled = false
            assertNull(model.weights("사", "ㅏ", dictionary))
            assertEquals(0.0, model.angleWidth("사", "ㄷ", "ㅡ", "ㅏ", dictionary), 0.0)
            repeat(4) { dictionary.learn("사라") }
            dictionary.enabled = true
            assertArrayEquals(learned, model.weights("사", "ㅏ", dictionary)!!.prior, 0.0)
            dictionary.clear()
            assertTrue(dictionary.enabled)
            assertNull(model.weights("사", "ㅏ", dictionary))
        } finally {
            prefs.edit().clear().apply()
        }
    }

    @Test fun angleCorrectionUsesTheLastLegAndNeverChangesTheConsonant() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        val ctx = keyboardContext(instrument.targetContext)
        val model = ContextBoundary(JSONObject(ctx.assets.open("moa-actions.json").bufferedReader().use { it.readText() }))
        assertEquals(0.0, model.angleWidth("안", "ㄷ", "ㅚ", "ㅙ"), 0.0)
        assertEquals(0.0, model.angleWidth("모", "ㄹ", "ㅏ", "ㅡ"), 0.0)
        instrument.runOnMainSync {
            val frame = KeyboardFrameLayout(ctx)
            val view = OpenMoaView(ctx)
            frame.setKeyboardView(view)
            val board = view.findViewById<KeyLayout>(R.id.constraintLayout)
            board.profile = "angle-context-test"
            board.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY))
            board.layout(0, 0, 1080, 700)
            val messages = mutableListOf<StringKeyMessage>()
            frame.onKeyMessage = { if (it is StringKeyMessage) messages.add(it) }
            fun check(key: String, vowel: String, corrected: Boolean, vararg path: Pair<Int, Int>, x: Float = .5f) {
                messages.clear()
                val target = board.keys.single { it.defaultLabel == key }
                val start = SystemClock.uptimeMillis()
                fun send(action: Int, dx: Int, dy: Int) {
                    val event = MotionEvent.obtain(start, start, action, target.left + target.width * x + dx,
                        target.top + target.height / 2f + dy, 0)
                    board.dispatchTouchEvent(event)
                    event.recycle()
                }
                send(MotionEvent.ACTION_DOWN, 0, 0)
                for ((dx, dy) in path) send(MotionEvent.ACTION_MOVE, dx, dy)
                send(MotionEvent.ACTION_UP, path.last().first, path.last().second)
                assertEquals(listOf(key, vowel), messages.map { it.key })
                assertEquals(corrected, messages.first().corrected)
            }
            check("ㄹ", "ㅡ", false, 120 to 52)
            check("ㄷ", "ㅐ", false, 70 to -100, -30 to -2)
            var composing = "사"
            board.contextAngle = { key, from, to -> model.angleWidth(composing, key, from, to) }
            check("ㄹ", "ㅏ", true, 120 to 52)
            assertEquals(listOf(ContextCorrection.FIRST_SWIPE), messages.mapNotNull { it.correction })
            check("ㄹ", "ㅡ", false, 120 to 52, x = .96f)
            assertTrue(messages.none { it.correction != null })
            check("ㄹ", "ㅡ", false, 120 to 70)
            composing = "안"
            check("ㄷ", "ㅚ", true, 70 to -100, -30 to -2)
            assertEquals(listOf(ContextCorrection.RETURN), messages.mapNotNull { it.correction })
        }
    }

    @Test fun sameSwipeUsesCompositionAndRespectsTheCenterAndCancel() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        val ctx = keyboardContext(instrument.targetContext)
        val model = ContextBoundary(JSONObject(ctx.assets.open("moa-actions.json").bufferedReader().use { it.readText() }))
        assertNull(model.weights("", "ㅏ"))
        assertNull(model.weights("사 ", "ㅏ"))
        val edge = DoubleArray(DensityMap.LETTERS.length) { Double.POSITIVE_INFINITY }
        edge[DensityMap.LETTERS.indexOf('ㄹ')] = .015625
        val h = DensityMap.LETTERS.indexOf('ㅎ')
        assertEquals(h, model.weights("보", "ㅗ")!!.choose(h, edge))
        instrument.runOnMainSync {
            val frame = KeyboardFrameLayout(ctx)
            val view = OpenMoaView(ctx)
            frame.setKeyboardView(view)
            val board = view.findViewById<KeyLayout>(R.id.constraintLayout)
            board.profile = "context-test"
            fun layoutBoard() {
                board.requestLayout()
                board.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY))
                board.layout(0, 0, 1080, 700)
            }
            layoutBoard()
            val messages = mutableListOf<StringKeyMessage>()
            frame.onKeyMessage = { if (it is StringKeyMessage) messages.add(it) }
            val key = board.findViewById<EditableKey>(R.id.ieungKey)
            fun swipe(fraction: Float, end: Int = MotionEvent.ACTION_UP): List<String> {
                messages.clear()
                val start = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, end)) {
                    val dx = if (action == MotionEvent.ACTION_DOWN) 0f else key.width * .75f
                    val e = MotionEvent.obtain(start, start, action, key.left + key.width*fraction + dx,
                        key.top + key.height/2f, 0)
                    board.dispatchTouchEvent(e)
                    e.recycle()
                }
                return messages.map { it.key }
            }
            assertEquals(listOf("ㅇ","ㅏ"), swipe(.96f))
            board.contextWeights = { model.weights("사", it) }
            assertEquals(listOf("ㄹ","ㅏ"), swipe(.96f))
            assertEquals(listOf(ContextCorrection.CONSONANT), messages.mapNotNull { it.correction })
            assertEquals(listOf("ㅇ","ㅏ"), swipe(.5f))
            assertTrue(swipe(.96f, MotionEvent.ACTION_CANCEL).isEmpty())

            val pref = "touchBoundary.${board.profile}.${board.inputHand}"
            val prefs = ctx.keyboardPreferences
            val saved = prefs.getString(pref, null)
            try {
                board.onSentenceDown = { _, _, _ -> }
                for (percent in listOf(1, 5)) {
                    prefs.edit().putString(pref, "ㄹ|ㅇ|LEFT|$percent").apply()
                    layoutBoard()
                    assertEquals(percent, board.virtualBoundaries.first().percent)
                    val y = key.top + key.height / 2f
                    for (dx in -key.width / 6..key.width / 6) {
                        val x = key.right + dx + .5f
                        val existing = board.resolvedKey(x, y)!!
                        assertNull("percent=$percent dx=$dx", board.contextHit(existing, x, y, "ㅏ"))
                    }
                    swipe(1.002f)
                    assertEquals("ㅇ", messages.first().key)
                    assertTrue(messages.first().corrected)
                    assertTrue(messages.none { it.correction != null })
                    swipe(.5f)
                    assertFalse(messages.first().corrected)
                }
            } finally {
                prefs.edit().putString(pref, saved).apply()
            }
        }
    }
}
