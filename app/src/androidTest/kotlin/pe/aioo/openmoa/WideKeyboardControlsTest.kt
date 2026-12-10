package pe.aioo.openmoa

import android.content.res.Configuration
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.core.view.allViews
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import pe.aioo.openmoa.config.keyboardContext
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.view.KeyboardFrameLayout
import pe.aioo.openmoa.view.keyboardview.OpenMoaView
import pe.aioo.openmoa.view.keyboardview.qwerty.QuertyView

class WideKeyboardControlsTest {
    @Test fun centerControlsRespectHandChoiceAndSplitGesturesRoundTrip() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val target = instrument.targetContext
            val wide = Configuration(target.resources.configuration).apply {
                densityDpi = 160
                smallestScreenWidthDp = 640
                screenWidthDp = 960
                screenHeightDp = 640
            }
            val ctx = keyboardContext(target.createConfigurationContext(wide))
            val prefs = ctx.keyboardPreferences
            val saved = prefs.all
            val frame = KeyboardFrameLayout(ctx)
            fun layout(w: Int) {
                frame.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(280, View.MeasureSpec.EXACTLY))
                frame.layout(0, 0, w, 280)
            }
            fun drag(view: View, dx: Int, finish: Int) {
                val start = SystemClock.uptimeMillis()
                val x = view.width / 2f
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, finish)) {
                    val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action,
                        if (action == MotionEvent.ACTION_DOWN) x else x + dx, view.height / 2f, 0)
                    try { view.dispatchTouchEvent(event) } finally { event.recycle() }
                }
            }
            val ko = "position.wide.ko"
            val en = "position.wide.en"
            val hand = "cursorPadOnLeft"
            try {
                prefs.edit().putString(ko, "CENTER").putString(en, "SPLIT").putBoolean(hand, true).apply()
                frame.setKeyboardView(OpenMoaView(ctx))
                layout(960)
                val tools = frame.cursorTools
                val pad = tools.allViews.single { it.contentDescription == "커서패드" }
                val select = tools.allViews.filterIsInstance<TextView>().single { it.text == "선택" }
                assertTrue(pad.right < frame.width / 2 && select.left > frame.width / 2)
                val steps = mutableListOf<Pair<Int, Boolean>>()
                tools.moveCursor = { code, extend -> steps.add(code to extend) }
                select.performClick()
                drag(pad, -36, MotionEvent.ACTION_UP)
                assertEquals(List(3) { KeyEvent.KEYCODE_DPAD_LEFT to true }, steps)
                drag(pad, 12, MotionEvent.ACTION_UP)
                assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT to false, steps.last())
                tools.hasSelection = true
                assertEquals("복사", select.text)
                prefs.edit().putBoolean(hand, false).apply()
                layout(640)
                val edit = tools.allViews.filterIsInstance<TextView>().single { it.text == "편집" }
                assertEquals(View.VISIBLE, edit.visibility)
                assertTrue(edit.right < 320 && pad.left > 320 && pad.width >= 48)

                prefs.edit().putInt("boardWidth.wide.en", 78).apply()
                frame.setKeyboardView(QuertyView(ctx))
                layout(960)
                val handle = frame.allViews.single { it.contentDescription == "영문 자판 합치기" }
                val q = frame.findViewById<View>(R.id.qKey)
                val splitKeyWidth = q.width
                drag(handle, 120, MotionEvent.ACTION_CANCEL)
                assertEquals("SPLIT", prefs.getString(en, null))
                drag(handle, 160, MotionEvent.ACTION_UP)
                layout(960)
                assertEquals("FULL", prefs.getString(en, null))
                val board = frame.findViewById<View>(R.id.constraintLayout)
                assertEquals(960, board.width)
                assertEquals(0, q.left)
                assertEquals(board.width, frame.findViewById<View>(R.id.pKey).right)
                assertEquals(frame.findViewById<View>(R.id.tKey).right, frame.findViewById<View>(R.id.yKey).left)
                assertTrue(q.width > splitKeyWidth)
                assertEquals(View.INVISIBLE, frame.findViewById<View>(R.id.splitSpaceKey).visibility)
                assertEquals("영문 자판 분할", handle.contentDescription)
                handle.performClick()
                layout(960)
                assertEquals("SPLIT", prefs.getString(en, null))
                assertEquals(View.VISIBLE, frame.findViewById<View>(R.id.splitSpaceKey).visibility)
                assertEquals(splitKeyWidth, q.width)
                assertEquals("CENTER", prefs.getString(ko, null))
            } finally {
                prefs.edit().apply {
                    for (key in listOf(ko, en, hand, "boardWidth.wide.en", "boardWidth.wide.en.full")) when (val value = saved[key]) {
                        is String -> putString(key, value)
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                        else -> remove(key)
                    }
                }.apply()
            }
        }
    }
}
