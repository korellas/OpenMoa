package pe.aioo.openmoa

import android.content.res.Configuration
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.inspector.WindowInspector
import androidx.core.view.allViews
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pe.aioo.openmoa.config.BoardPosition
import pe.aioo.openmoa.config.keyboardHaptics
import pe.aioo.openmoa.view.keytouchlistener.BaseKeyTouchListener
import pe.aioo.openmoa.config.keyboardContext
import pe.aioo.openmoa.config.keyboardHeightPx
import pe.aioo.openmoa.config.keyboardProfile
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.view.EditableKey
import pe.aioo.openmoa.view.KeyboardFrameLayout
import pe.aioo.openmoa.view.keyboardview.ArrowView
import pe.aioo.openmoa.view.keyboardview.NumberView
import pe.aioo.openmoa.view.keyboardview.PhoneView
import pe.aioo.openmoa.view.keyboardview.OpenMoaView
import pe.aioo.openmoa.view.keyboardview.qwerty.QuertyView
import pe.aioo.openmoa.view.message.StringKeyMessage
import pe.aioo.openmoa.view.message.SpecialKey
import pe.aioo.openmoa.view.message.SpecialKeyMessage

class KeyboardFeedbackTest {
    @Test fun arrowRepeatChecksTheEditorOnlyAtPressAndHoldDoesNotAlsoTap() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        val prefs = instrument.targetContext.keyboardPreferences
        val previous = prefs.all["holdDelayMs"] as? Int
        val messages = mutableListOf<SpecialKey>()
        var checks = 0
        fun View.touch(action: Int) {
            val now = SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(now, now, action, width / 2f, height / 2f, 0)
            try { dispatchTouchEvent(event) } finally { event.recycle() }
        }
        try {
            prefs.edit().putInt("holdDelayMs", 200).apply()
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity {
                    val frame = KeyboardFrameLayout(it)
                    frame.onKeyMessage = { key -> messages.add((key as SpecialKeyMessage).key) }
                    frame.setKeyboardView(ArrowView(keyboardContext(it)).apply {
                        canMoveCursor = { ++checks > 1 }
                    })
                    it.setContentView(frame)
                }
                instrument.waitForIdleSync()
                scenario.onActivity {
                    val left = it.findViewById<View>(R.id.leftKey)
                    left.touch(MotionEvent.ACTION_DOWN)
                    left.touch(MotionEvent.ACTION_UP)
                    assertTrue(messages.isEmpty())
                    left.touch(MotionEvent.ACTION_DOWN)
                }
                SystemClock.sleep(320)
                scenario.onActivity {
                    it.findViewById<View>(R.id.leftKey).touch(MotionEvent.ACTION_UP)
                    assertEquals(2, checks)
                    assertTrue(messages.size >= 2 && messages.all { key -> key == SpecialKey.ARROW_LEFT })
                    messages.clear()
                    it.findViewById<View>(R.id.hanjaNumberPunctuationKey).touch(MotionEvent.ACTION_DOWN)
                }
                SystemClock.sleep(320)
                scenario.onActivity {
                    it.findViewById<View>(R.id.hanjaNumberPunctuationKey).touch(MotionEvent.ACTION_UP)
                    assertEquals(listOf(SpecialKey.HANJA), messages)
                }
            }
        } finally {
            val edit = prefs.edit()
            previous?.let { edit.putInt("holdDelayMs", it) } ?: edit.remove("holdDelayMs")
            edit.apply()
        }
    }

    @Test fun keyboardHapticsCanBeMutedWithoutInterruptingInput() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = keyboardContext(instrument.targetContext)
            val prefs = ctx.keyboardPreferences
            val before = prefs.all["keyboardHaptics"] as? Boolean
            var clicks = 0
            var vibrations = 0
            val key = object : View(ctx) {
                override fun performHapticFeedback(feedbackConstant: Int): Boolean {
                    vibrations++
                    return true
                }
            }
            key.setOnClickListener { clicks++ }
            key.setOnTouchListener(BaseKeyTouchListener(ctx))
            fun tap() {
                val now = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(now, now, action, 0f, 0f, 0)
                    key.dispatchTouchEvent(event)
                    event.recycle()
                }
            }
            try {
                prefs.edit().remove("keyboardHaptics").apply()
                tap()
                assertEquals(1, vibrations)
                prefs.keyboardHaptics = false
                tap()
                assertEquals(1, vibrations)
                prefs.keyboardHaptics = true
                tap()
                assertEquals(2, vibrations)
                assertEquals(3, clicks)
            } finally {
                if (before == null) prefs.edit().remove("keyboardHaptics").apply()
                else prefs.keyboardHaptics = before
            }
        }
    }

    @Test fun spaceAndPieupHoldDefaultsHonorSavedBindings() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = keyboardContext(instrument.targetContext)
            val english = QuertyView(ctx)
            val korean = OpenMoaView(ctx)
            val defaults = listOf(korean.findViewById<EditableKey>(R.id.pieupKey) to "ImgBB 사진",
                korean.findViewById<EditableKey>(R.id.spaceKey) to "이모지",
                english.findViewById<EditableKey>(R.id.spaceKey) to "이모지",
                english.findViewById<EditableKey>(R.id.splitSpaceKey) to "이모지")
            val prefs = ctx.keyboardPreferences
            for ((key, expected) in defaults) {
                val function = "${key.keyId}.hold.function"
                val text = "${key.keyId}.hold.text"
                val previousFunction = prefs.getString(function, null)
                val previousText = prefs.getString(text, null)
                try {
                    prefs.edit().remove(function).remove(text).apply()
                    assertEquals(expected, key.assignmentLabel("hold"))
                    prefs.edit().putString(function, "ARROW").apply()
                    assertEquals("방향키", key.assignmentLabel("hold"))
                    prefs.edit().remove(function).putString(text, "직접 지정").apply()
                    assertEquals("직접 지정", key.assignmentLabel("hold"))
                } finally {
                    prefs.edit().putString(function, previousFunction).putString(text, previousText).apply()
                }
            }
        }
    }

    @Test fun englishAutoCapitalizationIsOptInAndPreservesManualShift() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = keyboardContext(instrument.targetContext)
            val prefs = ctx.keyboardPreferences
            val setting = "englishAutoCapitalization"
            val previous = prefs.all[setting] as? Boolean
            try {
                prefs.edit().remove(setting).apply()
                val frame = KeyboardFrameLayout(ctx)
                val board = QuertyView(ctx)
                frame.setKeyboardView(board)
                val q = board.findViewById<android.widget.TextView>(R.id.qKey)
                val shift = board.findViewById<View>(R.id.shiftKey)
                val typed = mutableListOf<String>()
                frame.onKeyMessage = { if (it is StringKeyMessage) typed.add(it.key) }
                fun tap(key: View) {
                    val now = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val event = MotionEvent.obtain(now, now, action, 1f, 1f, 0)
                        key.dispatchTouchEvent(event)
                        event.recycle()
                    }
                }
                board.updateAutomaticShift { true }
                assertEquals("q", q.text.toString())
                tap(shift)
                board.updateAutomaticShift { false }
                tap(q)
                tap(q)
                tap(shift)
                tap(shift)
                board.updateAutomaticShift { false }
                tap(q)
                tap(q)
                assertEquals(listOf("Q", "q", "Q", "Q"), typed)
                tap(shift)
                prefs.edit().putBoolean(setting, true).apply()
                board.updateAutomaticShift { true }
                assertEquals("Q", q.text.toString())
                board.updateAutomaticShift { false }
                assertEquals("q", q.text.toString())
            } finally {
                prefs.edit().apply {
                    if (previous == null) remove(setting) else putBoolean(setting, previous)
                }.apply()
            }
        }
    }

    @Test fun numberPadMatchesWideKoreanPlacement() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val context = instrument.targetContext
            val wide = Configuration(context.resources.configuration).apply { smallestScreenWidthDp = 600 }
            val ctx = keyboardContext(context.createConfigurationContext(wide))
            val prefs = ctx.keyboardPreferences
            val position = "position.wide.ko"
            val width = "boardWidth.wide.ko"
            val margin = "boardMargin.wide.ko"
            val previous = prefs.all
            try {
                prefs.edit().remove("numberPosition.wide").putInt(width, 45).putInt(margin, 8).apply()
                for ((alignment, expectedLeft) in listOf(BoardPosition.LEFT to 80,
                    BoardPosition.CENTER to 275, BoardPosition.RIGHT to 470)) {
                    prefs.edit().putString(position, alignment.name).apply()
                    for (pad in listOf(NumberView(ctx), PhoneView(ctx))) {
                        pad.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY))
                        pad.layout(0, 0, 1000, 360)
                        val grid = pad.findViewById<View>(R.id.constraintLayout)
                        assertEquals(alignment.name, expectedLeft, grid.left)
                        assertEquals(alignment.name, 450, grid.width)
                    }
                }
            } finally {
                prefs.edit().apply {
                    (previous[position] as? String)?.let { putString(position, it) } ?: remove(position)
                    putString("numberPosition.wide", previous["numberPosition.wide"] as? String)
                    for (key in listOf(width, margin)) {
                        (previous[key] as? Int)?.let { putInt(key, it) } ?: remove(key)
                    }
                }.apply()
            }
        }
    }

    @Test fun bottomRowFitsWhenImeHeightIsConstrained() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = keyboardContext(instrument.targetContext)
            val root = android.view.LayoutInflater.from(ctx).inflate(R.layout.open_moa_ime, null)
            val frame = root.findViewById<KeyboardFrameLayout>(R.id.keyboardFrameLayout)
            val board = QuertyView(ctx)
            frame.setKeyboardView(board)
            val requested = frame.layoutParams.height
            root.setPadding(0, 0, 0, 24)
            for (limit in listOf(requested + 100, requested - 40, requested + 100)) {
                root.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST))
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                assertEquals(minOf(requested, limit - root.paddingBottom), frame.height)
                val enter = board.findViewById<View>(R.id.enterKey)
                assertTrue(enter.height > 0 && enter.bottom <= frame.height)
            }
        }
    }

    @Test fun rotatingTheKeyboardKeepsKeySizesOnEachScreen() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val target = instrument.targetContext
            for (short in listOf(360, 640)) {
                fun sizes(width: Int, height: Int): List<Pair<Int, Int>> {
                    val config = Configuration(target.resources.configuration).apply {
                        densityDpi = 160
                        screenWidthDp = width
                        screenHeightDp = height
                        smallestScreenWidthDp = short
                        orientation = if (width < height) Configuration.ORIENTATION_PORTRAIT
                                      else Configuration.ORIENTATION_LANDSCAPE
                    }
                    val ctx = keyboardContext(target.createConfigurationContext(config))
                    val frame = KeyboardFrameLayout(ctx)
                    val h = ctx.keyboardHeightPx(ctx.keyboardProfile)
                    return listOf(OpenMoaView(ctx), QuertyView(ctx), NumberView(ctx), PhoneView(ctx)).map { pad ->
                        frame.setKeyboardView(pad)
                        frame.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                        frame.layout(0, 0, width, h)
                        val grid = pad.findViewById<android.view.ViewGroup>(R.id.constraintLayout)
                        val keys = (0 until grid.childCount).map(grid::getChildAt).filter { it.visibility == View.VISIBLE }
                        if (short == 640 && pad is OpenMoaView) {
                            assertTrue(keys.maxOf { it.right } - keys.minOf { it.left } >= 360)
                        }
                        keys.map { it.width to it.height }
                    }.flatten()
                }
                assertEquals("short side ${short}dp", sizes(short, 840), sizes(840, short))
            }
        }
    }

    @Test fun unfoldedFrameMovesTheActiveBoardAndKeepsEnglishHalvesAtTheEdges() {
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
            val before = prefs.all
            val settings = listOf("position.wide.ko", "position.wide.en", "numberPosition.wide", "boardWidth.wide.ko")
            val frame = KeyboardFrameLayout(ctx)
            fun layout(width: Int = 960) {
                frame.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY))
                frame.layout(0, 0, width, 320)
            }
            fun arrow(direction: String) = frame.allViews.single { it.contentDescription == "자판 ${direction}으로 이동" }
            fun touch(action: Int, x: Float, y: Float) {
                val now = SystemClock.uptimeMillis()
                val event = MotionEvent.obtain(now, now, action, x, y, 0)
                try { frame.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            try {
                prefs.edit().putString(settings[0], "CENTER").putString(settings[1], "SPLIT")
                    .remove(settings[2]).remove(settings[3]).apply()
                for (pad in listOf(OpenMoaView(ctx), NumberView(ctx), PhoneView(ctx))) {
                    frame.setKeyboardView(pad)
                    layout()
                    val left = arrow("왼쪽")
                    val right = arrow("오른쪽")
                    assertEquals(View.VISIBLE, left.visibility)
                    assertEquals(View.VISIBLE, right.visibility)
                    val x = right.x + right.width / 2
                    val y = right.y + right.height / 2
                    touch(MotionEvent.ACTION_DOWN, x, y)
                    touch(MotionEvent.ACTION_MOVE, x + 80, y)
                    val slot = frame.findViewById<View>(R.id.keyboardLayout)
                    assertTrue(slot.translationX in 1f..79f)
                    touch(MotionEvent.ACTION_UP, x + 190, y)
                    layout()
                    val setting = if (pad is OpenMoaView) settings[0] else settings[2]
                    assertEquals("RIGHT", prefs.getString(setting, null))
                    assertTrue(slot.translationX < 0f)
                    prefs.edit().putString(setting, "CENTER").apply()
                }
                frame.setKeyboardView(QuertyView(ctx))
                layout()
                val keys = frame.findViewById<pe.aioo.openmoa.view.KeyLayout>(R.id.constraintLayout)
                val visible = keys.keys.filter { it.visibility == View.VISIBLE }
                assertEquals(0, visible.minOf { it.left })
                assertEquals(frame.width, visible.maxOf { it.right })
                assertEquals(View.INVISIBLE, arrow("오른쪽").visibility)

                // A wide custom board still has room for both actions in the center.
                prefs.edit().putInt(settings[3], 95).apply()
                val pad = NumberView(ctx)
                frame.setKeyboardView(pad)
                layout(640)
                for (button in listOf(arrow("왼쪽"), arrow("오른쪽"))) {
                    assertEquals(View.VISIBLE, button.visibility)
                    assertTrue(button.y + button.height <= frame.findViewById<View>(R.id.keyboardLayout).top)
                }
                arrow("왼쪽").performClick()
                assertEquals("LEFT", prefs.getString(settings[2], null))
                assertEquals("CENTER", prefs.getString(settings[0], null))
            } finally {
                prefs.edit().apply {
                    for (key in settings) when (val old = before[key]) {
                        is Int -> putInt(key, old)
                        is String -> putString(key, old)
                        else -> remove(key)
                    }
                }.apply()
            }
        }
    }

    @Test fun numberPadPlacementAndDigitWidthsOnBothScreens() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = keyboardContext(instrument.targetContext)
            val prefs = ctx.keyboardPreferences
            for (profile in listOf("compact", "wide")) {
                val key = "numberPosition.$profile"
                val previous = prefs.getString(key, null)
                try {
                    val pad = NumberView(ctx).also { it.profile = profile }
                    val grid = pad.findViewById<View>(R.id.constraintLayout)
                    var left = 0
                    for (position in listOf(BoardPosition.LEFT, BoardPosition.RIGHT)) {
                        prefs.edit().putString(key, position.name).apply()
                        pad.requestLayout()
                        pad.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY))
                        pad.layout(0, 0, 1000, 360)
                        if (position == BoardPosition.LEFT) left = grid.left else {
                            assertTrue(grid.left > left)
                            assertEquals(left, pad.width - grid.right)
                        }
                        for ((digit, symbol) in listOf(R.id.oneKey to R.id.plusKey,
                            R.id.fourKey to R.id.dotKey, R.id.nineKey to R.id.slashKey,
                            R.id.zeroKey to R.id.spaceKey)) {
                            assertTrue(pad.findViewById<View>(digit).width > pad.findViewById<View>(symbol).width)
                        }
                    }
                } finally {
                    prefs.edit().putString(key, previous).apply()
                }
            }
        }
    }

    @Test fun previewsShowOnPressAndLingerAfterRelease() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        val prefs = instrument.targetContext.keyboardPreferences
        val setting = "gesturePreview"
        val previous = prefs.all[setting] as? Boolean
        prefs.edit().putBoolean(setting, true).apply()
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { activity ->
                val messages = mutableListOf<String>()
                lateinit var frame: KeyboardFrameLayout
                var downTime = 0L
                fun View.touch(action: Int, x: Float = width / 2f) {
                    val now = SystemClock.uptimeMillis()
                    if (action == MotionEvent.ACTION_DOWN) downTime = now
                    val event = MotionEvent.obtain(downTime, now, action, x, height / 2f, 0)
                    dispatchTouchEvent(event)
                    event.recycle()
                }
                fun visible(key: View, label: String) = WindowInspector.getGlobalWindowViews()
                    .filter { it !== key.rootView }
                    .any { root -> root.allViews.any { (it as? android.widget.TextView)?.text?.toString() == label } }

                activity.onActivity {
                    frame = KeyboardFrameLayout(it)
                    frame.onKeyMessage = { key -> (key as? StringKeyMessage)?.let { messages.add(it.key) } }
                    it.setContentView(frame)
                    frame.setKeyboardView(QuertyView(keyboardContext(it)))
                }
                instrument.waitForIdleSync()
                activity.onActivity {
                    val q = frame.findViewById<View>(R.id.qKey)
                    val w = frame.findViewById<View>(R.id.wKey)
                    q.touch(MotionEvent.ACTION_DOWN)
                    assertTrue("letter should preview on down", visible(q, "q"))
                    q.touch(MotionEvent.ACTION_UP)
                    assertTrue("letter should still preview after release", visible(q, "q"))
                    w.touch(MotionEvent.ACTION_DOWN)
                    assertTrue(visible(w, "w"))
                    assertFalse(visible(q, "q"))
                }
                SystemClock.sleep(250)
                activity.onActivity {
                    val w = frame.findViewById<View>(R.id.wKey)
                    assertTrue("earlier release should not hide the next press", visible(w, "w"))
                    w.touch(MotionEvent.ACTION_CANCEL)
                    assertFalse(visible(w, "w"))
                    frame.setKeyboardView(NumberView(keyboardContext(it)))
                }
                instrument.waitForIdleSync()
                activity.onActivity {
                    val one = frame.findViewById<View>(R.id.oneKey)
                    one.touch(MotionEvent.ACTION_DOWN)
                    assertTrue(visible(one, "1"))
                    one.touch(MotionEvent.ACTION_UP)
                    assertTrue(visible(one, "1"))
                    assertEquals(listOf("q", "1"), messages)
                }
                SystemClock.sleep(250)
                activity.onActivity {
                    val one = frame.findViewById<View>(R.id.oneKey)
                    assertFalse("number preview should expire", visible(one, "1"))
                    prefs.edit().putBoolean(setting, false).apply()
                    one.touch(MotionEvent.ACTION_DOWN)
                    assertFalse(visible(one, "1"))
                    one.touch(MotionEvent.ACTION_UP)
                    assertEquals(listOf("q", "1", "1"), messages)
                    prefs.edit().putBoolean(setting, true).apply()
                    frame.setKeyboardView(OpenMoaView(keyboardContext(it)))
                }
                instrument.waitForIdleSync()
                activity.onActivity {
                    val key = frame.findViewById<View>(R.id.giyeokKey)
                    key.touch(MotionEvent.ACTION_DOWN)
                    key.touch(MotionEvent.ACTION_UP, key.width / 2f + 60 * key.resources.displayMetrics.density)
                    assertTrue("a fast swipe should preview the final Hangul syllable", visible(key, "가"))
                }
            }
        } finally {
            prefs.edit().apply {
                if (previous == null) remove(setting) else putBoolean(setting, previous)
            }.apply()
        }
    }
}
