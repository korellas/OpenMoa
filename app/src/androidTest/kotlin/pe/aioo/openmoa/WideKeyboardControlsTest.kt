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
import pe.aioo.openmoa.config.keyboardHeightPx
import pe.aioo.openmoa.config.calibrationHand
import pe.aioo.openmoa.view.ContactBoard
import pe.aioo.openmoa.view.KeyLayout
import pe.aioo.openmoa.view.KeyboardFrameLayout
import pe.aioo.openmoa.view.keyboardview.OpenMoaView
import pe.aioo.openmoa.view.keyboardview.qwerty.QuertyView

class WideKeyboardControlsTest {
    @Test fun calibrationUsesTheLiveKeyboardWidthAndTouchScopeInLandscape() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val target = instrument.targetContext
            val wide = Configuration(target.resources.configuration).apply {
                densityDpi = 160
                smallestScreenWidthDp = 640
                screenWidthDp = 960
                screenHeightDp = 640
                orientation = Configuration.ORIENTATION_LANDSCAPE
            }
            val ctx = keyboardContext(target.createConfigurationContext(wide))
            val prefs = ctx.keyboardPreferences
            val previous = prefs.all
            val position = "position.wide.ko"
            val width = "boardWidth.wide.ko"
            val legacy = "originalBoardProportions"
            try {
                prefs.edit().remove(width).putBoolean(legacy, false).apply()
                val frame = KeyboardFrameLayout(ctx)
                val side = ctx.resources.getDimensionPixelSize(R.dimen.keyboard_frame_side)
                frame.setPadding(side, ctx.resources.getDimensionPixelSize(R.dimen.keyboard_frame_top),
                    side, ctx.resources.getDimensionPixelSize(R.dimen.keyboard_frame_bottom))
                for (dock in listOf("RIGHT", "SPLIT", "FULL")) {
                    prefs.edit().putString(position, dock).apply()
                    frame.setKeyboardView(OpenMoaView(ctx))
                    val w = ctx.resources.displayMetrics.widthPixels
                    val h = ctx.keyboardHeightPx("wide")
                    frame.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                    frame.layout(0, 0, w, h)
                    val live = frame.findViewById<KeyLayout>(R.id.constraintLayout)
                    val preview = ContactBoard(ctx, "wide", prefs.calibrationHand(), emptyList()).board
                    assertEquals(dock, live.touchMapScope, preview.touchMapScope)
                    assertEquals(dock, live.adaptive.boxes, preview.adaptive.boxes)
                }
            } finally {
                val edit = prefs.edit().putString(position, previous[position] as? String)
                (previous[width] as? Int)?.let { edit.putInt(width, it) } ?: edit.remove(width)
                (previous[legacy] as? Boolean)?.let { edit.putBoolean(legacy, it) } ?: edit.remove(legacy)
                assertTrue(edit.commit())
            }
        }
    }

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
                val height = ctx.keyboardHeightPx("wide")
                frame.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                frame.layout(0, 0, w, height)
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
                prefs.edit().remove("heightDp.wide").remove("boardWidth.wide.ko")
                    .putString(ko, "CENTER").putString(en, "SPLIT").putBoolean(hand, true).apply()
                assertEquals(252, ctx.keyboardHeightPx("wide"))
                frame.setKeyboardView(OpenMoaView(ctx))
                layout(960)
                val key = frame.findViewById<View>(R.id.giyeokKey)
                val landscapeSize = key.width to key.height
                val tools = frame.cursorTools
                val pad = tools.allViews.single { it.contentDescription == "커서패드" }
                val select = tools.allViews.filterIsInstance<TextView>().single { it.text == "선택" }
                assertTrue(pad.right < frame.width / 2 && select.left > frame.width / 2)
                assertEquals(pad.height, select.height)
                assertEquals(pad.top, select.top)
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
                assertEquals(landscapeSize, key.width to key.height)
                val edit = tools.allViews.filterIsInstance<TextView>().single { it.text == "편집" }
                assertEquals(View.VISIBLE, edit.visibility)
                assertTrue(edit.right < 320 && pad.left > 320 && pad.width >= 48)

                assertEquals(pad.width, edit.width)
                assertEquals(pad.top, edit.top)
                prefs.edit().putString(ko, "SPLIT").apply()
                frame.requestLayout()
                layout(960)
                val consonants = listOf(R.id.bieupKey, R.id.digeutKey, R.id.giyeokKey, R.id.siotKey)
                    .map { frame.findViewById<View>(it).width }
                assertTrue(consonants.max() - consonants.min() <= 1)
                prefs.edit().putString(ko, "CENTER").putInt("boardWidth.wide.en", 78).apply()
                frame.setKeyboardView(QuertyView(ctx))
                layout(960)
                val handle = frame.allViews.single { it.contentDescription == "영문 자판 합치기" }
                val q = frame.findViewById<View>(R.id.qKey)
                val splitKeyWidth = q.width
                val space = frame.findViewById<View>(R.id.spaceKey)
                assertEquals(space.right, handle.left)
                assertTrue(handle.right <= frame.findViewById<View>(R.id.splitSpaceKey).left)
                assertEquals(space.top, handle.top)
                drag(handle, 120, MotionEvent.ACTION_CANCEL)
                assertEquals("SPLIT", prefs.getString(en, null))
                drag(handle, 160, MotionEvent.ACTION_UP)
                layout(960)
                assertEquals("FULL", prefs.getString(en, null))
                val board = frame.findViewById<View>(R.id.constraintLayout)
                assertEquals(960, board.width)
                assertEquals(252, board.height)
                assertEquals(space.right, handle.left)
                assertEquals(frame.findViewById<View>(R.id.commaQuestionDotExclamationKey).left, handle.right)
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

                prefs.edit().putBoolean("originalBoardProportions", true).putInt("splitGap.wide.en", 4).apply()
                layout(640)
                val letters = listOf(R.id.qKey, R.id.pKey, R.id.aKey, R.id.lKey, R.id.zKey, R.id.mKey)
                    .map { frame.findViewById<View>(it) }
                assertTrue(letters.maxOf { it.width } - letters.minOf { it.width } <= 1)
                assertTrue(letters.all { it.height in 50..51 })
                assertEquals(48, handle.width)
                assertTrue(handle.right <= frame.findViewById<View>(R.id.splitSpaceKey).left)
            } finally {
                val restore = prefs.edit().apply {
                    for (key in listOf(ko, en, hand, "boardWidth.wide.en", "boardWidth.wide.en.full",
                        "heightDp.wide", "boardWidth.wide.ko", "originalBoardProportions", "splitGap.wide.en")) when (val value = saved[key]) {
                        is String -> putString(key, value)
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                        else -> remove(key)
                    }
                }
                assertTrue(restore.commit())
            }
        }
    }
}
