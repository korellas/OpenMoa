package pe.aioo.openmoa

import android.graphics.Rect
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import pe.aioo.openmoa.config.*
import pe.aioo.openmoa.stats.InputStatistics
import pe.aioo.openmoa.view.EditableKey
import pe.aioo.openmoa.view.KeyLayout

class KeyboardLayoutTest {
    @Test fun profileGeometryAndTouchBoundsFollowTheSameLayout() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = keyboardContext(instrument.targetContext)
            val board = LayoutInflater.from(ctx).inflate(R.layout.open_moa_view, null) as KeyLayout
            board.profile = "layout-test"
            val key = board.findViewById<EditableKey>(R.id.giyeokKey)
            val prefs = ctx.keyboardPreferences
            fun bounds(): Rect {
                board.requestLayout()
                board.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY))
                board.layout(0, 0, 1000, 500)
                return Rect().also { key.getHitRect(it) }
            }
            val position = "position.${board.profile}"
            val width = key.geometryPrefix + KeyDimension.WIDTH.name
            val offset = key.geometryPrefix + KeyDimension.X.name
            try {
                val full = bounds()
                prefs.edit().putString(position, BoardPosition.LEFT.name).apply()
                val left = bounds()
                prefs.edit().putString(position, BoardPosition.RIGHT.name).apply()
                assertTrue(bounds().left > left.left)
                prefs.edit().putString(position, BoardPosition.SPLIT.name).apply()
                val split = bounds()
                assertTrue(split.left >= 570)
                prefs.edit().remove(position).putInt(width, 70).putInt(offset, 5).apply()
                val moved = bounds()
                assertTrue(moved.width() < full.width())
                assertTrue(moved.centerX() > full.centerX())
                assertEquals(moved, bounds())
                for (mode in BoardPosition.values()) {
                    prefs.edit().putString(position, mode.name).putInt("boardWidth.${board.profile}.ko", 65)
                        .putInt(width, 160).putInt(offset, 80)
                        .putInt(key.geometryPrefix + KeyDimension.HEIGHT.name, 160)
                        .putInt(key.geometryPrefix + KeyDimension.Y.name, 60).apply()
                    bounds()
                    val rects = board.keys.map { item -> Rect().also { item.getHitRect(it) } }.toList()
                    for ((i, rect) in rects.withIndex()) {
                        assertTrue(rect.width() > 0 && rect.height() > 0)
                        assertTrue(rects.drop(i + 1).none { Rect.intersects(rect, it) })
                    }
                    assertTrue(rects.maxOf { it.right } - rects.minOf { it.left } <= 650)
                }
            } finally {
                prefs.edit().remove(position).remove(width).remove(offset).remove("boardWidth.${board.profile}.ko")
                    .remove(key.geometryPrefix + KeyDimension.Y.name)
                    .remove(key.geometryPrefix + KeyDimension.HEIGHT.name).apply()
            }
        }
    }

    @Test fun unfoldedBoardsHaveIndependentPositionsAndTwoEnglishSpaceKeys() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = keyboardContext(instrument.targetContext)
            for (layout in listOf(R.layout.open_moa_view, R.layout.querty_view)) {
                val board = LayoutInflater.from(ctx).inflate(layout, null) as KeyLayout
                board.profile = "wide"
                board.measure(View.MeasureSpec.makeMeasureSpec(2448, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(650, View.MeasureSpec.EXACTLY))
                board.layout(0, 0, 2448, 650)
                if (layout == R.layout.open_moa_view) {
                    assertTrue(board.keys.minOf { it.left } in 1280..1330)
                    assertTrue(board.keys.maxOf { it.right } in 2300..2340)
                } else {
                    val left = board.findViewById<View>(R.id.spaceKey)
                    val right = board.findViewById<View>(R.id.splitSpaceKey)
                    assertEquals(View.VISIBLE, right.visibility)
                    assertTrue(right.width > 0 && right.height == left.height)
                    // Face insets add to the shared-space touch gap in the reference layout.
                    assertTrue(right.left - left.right in 415..445)
                    val five = board.findViewById<View>(R.id.fiveKey)
                    val six = board.findViewById<View>(R.id.sixKey)
                    assertTrue(six.left - five.right in 565..595)
                }
            }
        }
    }

    @Test fun fastSwipeRecognizesMovementAtReleaseOnKeyWithLongPress() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = keyboardContext(instrument.targetContext)
            val view = pe.aioo.openmoa.view.keyboardview.OpenMoaView(ctx)
            val board = view.findViewById<KeyLayout>(R.id.constraintLayout)
            val key = board.findViewById<EditableKey>(R.id.giyeokKey)
            var vowel: String? = null
            board.practiceStroke = { _, _, resolved, _ -> vowel = resolved; true }
            val now = android.os.SystemClock.uptimeMillis()
            fun send(action: Int, x: Float) {
                val event = android.view.MotionEvent.obtain(now, now + action, action, x, 20f, 0)
                key.dispatchTouchEvent(event)
                event.recycle()
            }
            send(android.view.MotionEvent.ACTION_DOWN, 20f)
            send(android.view.MotionEvent.ACTION_UP, 20f + 30 * ctx.resources.displayMetrics.density)
            assertEquals("ㅏ", vowel)
        }
    }

    @Test fun bothLayersRouteIndependentPointersFromOriginalDownThroughRelease() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = keyboardContext(instrument.targetContext)
            val view = pe.aioo.openmoa.view.keyboardview.OpenMoaView(ctx)
            val board = view.findViewById<KeyLayout>(R.id.constraintLayout)
            board.profile = "pointer-test"
            board.onSentenceDown = { _,_,_ -> }
            val seen = mutableListOf<String>()
            board.practiceStroke = { key,_,_,_ -> seen += key; true }
            fun layout() {
                board.requestLayout()
                board.measure(View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(500,View.MeasureSpec.EXACTLY))
                board.layout(0,0,1000,500)
            }
            layout()
            val storage = "adaptiveRules.${board.adaptiveScope}"
            val before = board.adaptive.boxes.getValue("ㄷ")
            val start = android.os.SystemClock.uptimeMillis()
            val d = android.view.MotionEvent.ACTION_DOWN
            val u = android.view.MotionEvent.ACTION_UP
            val second = 1 shl android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT
            fun send(action: Int, vararg xy: Pair<Float,Float>) {
                val props = Array(xy.size) { i -> android.view.MotionEvent.PointerProperties().apply { id = i } }
                val coords = Array(xy.size) { i -> android.view.MotionEvent.PointerCoords().apply { x=xy[i].first; y=xy[i].second } }
                val e = android.view.MotionEvent.obtain(start,android.os.SystemClock.uptimeMillis(),action,xy.size,
                    props,coords,0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0)
                board.dispatchTouchEvent(e)
                e.recycle()
            }
            try {
                ctx.keyboardPreferences.edit().putStringSet(storage,setOf("ㄷ|ㄸ|TOP|5","ㄱ|ㄲ|TOP|5","ㄷ|ㅈ|LEFT|5")).apply()
                layout()
                assertEquals(2,board.layers.visible.size)
                assertEquals(1,board.layers.virtual.size)
                val donor = board.keys.first { it.defaultLabel == "ㄷ" }
                assertTrue(donor.top > before.t)
                val first = before.l+1f to (before.b+before.t)/2f
                val other = board.keys.first { it.defaultLabel == "ㅅ" }
                val finger = (other.left+other.right)/2f to (other.top+other.bottom)/2f
                send(d,first)
                send(android.view.MotionEvent.ACTION_POINTER_DOWN or second,first,finger)
                send(android.view.MotionEvent.ACTION_POINTER_UP or second,first,finger)
                send(u,first.first+70 to first.second)
                assertEquals(listOf("ㅅ","ㅈ"),seen)
                send(d,first)
                send(android.view.MotionEvent.ACTION_CANCEL,first)
                assertEquals(2,seen.size)
            } finally { ctx.keyboardPreferences.edit().remove(storage).apply() }
        }
    }

    @Test fun codaRuleChangesOnlyPlainTapsDuringCompositionAndKeepsEveryKeyInPlace() {
        val inst = InstrumentationRegistry.getInstrumentation()
        inst.runOnMainSync {
            val ctx = keyboardContext(inst.targetContext)
            val view = pe.aioo.openmoa.view.keyboardview.OpenMoaView(ctx)
            val board = view.findViewById<KeyLayout>(R.id.constraintLayout)
            board.profile = "coda-test"
            val assembler = pe.aioo.openmoa.hangul.HangulAssembler()
            board.acceptsSimpleCoda = { assembler.acceptsSimpleCoda }
            val frame = pe.aioo.openmoa.view.KeyboardFrameLayout(ctx)
            frame.setKeyboardView(view)
            var committed = ""
            frame.onKeyMessage = { message ->
                if (message is pe.aioo.openmoa.view.message.StringKeyMessage)
                    committed += assembler.appendJamo(message.key, message.codaCandidate).orEmpty()
            }
            fun layout() {
                board.requestLayout()
                board.measure(View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(500,View.MeasureSpec.EXACTLY))
                board.layout(0,0,1000,500)
            }
            fun rects() = board.keys.map { Rect(it.left,it.top,it.right,it.bottom) }.toList()
            layout()
            val before = rects()
            val storage = "codaRules.${board.adaptiveScope}"
            val common = "adaptiveRules.${board.adaptiveScope}"
            try {
                ctx.keyboardPreferences.edit().putStringSet(storage,setOf("ㅌ|ㄴ|TOP|9")).apply()
                layout()
                assertEquals(before,rects())
                val t = board.keys.single { it.defaultLabel == "ㅌ" }
                val x = t.left + t.width / 2f
                fun release(depth: Float, dx: Float = 0f) {
                    val time = android.os.SystemClock.uptimeMillis()
                    for ((action,offset) in listOf(android.view.MotionEvent.ACTION_DOWN to 0f,
                        android.view.MotionEvent.ACTION_UP to dx)) {
                        val event = android.view.MotionEvent.obtain(time,time+action,action,x+offset,t.top+t.height*depth,0)
                        board.dispatchTouchEvent(event)
                        event.recycle()
                    }
                }
                fun start(initial: String = "ㅇ") {
                    committed = ""
                    assembler.clear()
                    assembler.appendJamo(initial)
                    assembler.appendJamo("ㅡ")
                }
                start()
                release(.07f)
                assertEquals("은",assembler.getUnresolved())
                assertEquals("으",assembler.appendJamo("ㅣ"))
                assertEquals("티",assembler.getUnresolved())
                start()
                release(.5f)
                assertEquals("읕",assembler.getUnresolved())
                start()
                release(.07f, 40 * ctx.resources.displayMetrics.density)
                assertEquals("으타",committed + assembler.getUnresolved())
                ctx.keyboardPreferences.edit().putStringSet(common, setOf("ㅌ|ㄴ|TOP|5")).apply()
                board.onSentenceDown = { _,_,_ -> }
                layout()
                start("ㄴ")
                release(.07f)
                assertEquals("는", assembler.getUnresolved())
                start("ㄴ")
                release(.5f)
                assertEquals("늩", assembler.getUnresolved())
                assertEquals(before, rects())
            } finally { ctx.keyboardPreferences.edit().remove(storage).remove(common).apply() }
        }
    }

    @Test fun savedNieunBoundaryRestoresRowAlignmentAndStillRoutesTheTouch() {
        val inst = InstrumentationRegistry.getInstrumentation()
        inst.runOnMainSync {
            val ctx = keyboardContext(inst.targetContext)
            fun openBoard() = pe.aioo.openmoa.view.keyboardview.OpenMoaView(ctx)
                .findViewById<KeyLayout>(R.id.constraintLayout).apply {
                    profile = "saved-boundary-test"
                    onSentenceDown = { _, _, _ -> }
                    measure(View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(500,View.MeasureSpec.EXACTLY))
                    layout(0,0,1000,500)
                }
            fun rectangles(board: KeyLayout) = board.keys.associate { key ->
                key.id to Rect(key.left,key.top,key.right,key.bottom)
            }
            val before = openBoard()
            val pref = "touchBoundary.${before.profile}.${before.inputHand}"
            try {
                ctx.keyboardPreferences.edit().putString(pref,"ㄴ|ㅈ|TOP|15").apply()
                val board = openBoard()
                assertEquals(rectangles(before),rectangles(board))
                val n = board.keys.single { it.defaultLabel == "ㄴ" }
                val x = n.left + n.width / 2f
                val observed = mutableListOf<String>()
                board.practiceStroke = { key, _, _, _ -> observed.add(key); true }
                for (depth in listOf(.10f,.25f)) {
                    val time = android.os.SystemClock.uptimeMillis()
                    for (action in listOf(android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP)) {
                        val event = android.view.MotionEvent.obtain(time,time + action,action,x,n.top + n.height * depth,0)
                        board.dispatchTouchEvent(event)
                        event.recycle()
                    }
                }
                assertEquals(listOf("ㅈ","ㄴ"),observed)
            } finally { ctx.keyboardPreferences.edit().remove(pref).apply() }
        }
    }

    @Test fun privateFieldsExcludeStatistics() {
        val info = EditorInfo()
        for (variation in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)) {
            info.inputType = InputType.TYPE_CLASS_TEXT or variation
            assertFalse(InputStatistics.allowed(info))
        }
        info.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        assertFalse(InputStatistics.allowed(info))
        info.inputType = InputType.TYPE_CLASS_TEXT
        assertTrue(InputStatistics.allowed(info))
        info.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        assertFalse(InputStatistics.allowed(info))
    }
}
