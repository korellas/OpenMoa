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
import pe.aioo.openmoa.stats.DensityMap
import pe.aioo.openmoa.stats.InputStatistics
import pe.aioo.openmoa.stats.isPrivateInput
import pe.aioo.openmoa.view.EditableKey
import pe.aioo.openmoa.view.KeyLayout

class KeyboardLayoutTest {
    @Test fun returnLengthUsesItsOwnKeyAndRespectsTheLengthCorrectionSwitch() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = ctx.keyboardPreferences
        val profile = "return-test"
        val hand = AnglePreset.BOTH
        val setting = "returnDistance.$profile.$hand.ㅇ"
        val enabled = "lengthEnabled.$profile.$hand"
        val outward = 12f * ctx.resources.displayMetrics.density
        try {
            prefs.edit().putInt(setting, 21).apply()
            assertEquals(21f * ctx.resources.displayMetrics.density, ctx.keyReturnDistancePx(profile, "ㅇ", hand, outward), .001f)
            assertEquals(outward, ctx.keyReturnDistancePx(profile, "ㄱ", hand, outward), .001f)
            prefs.edit().putBoolean(enabled, false).apply()
            assertEquals(outward, ctx.keyReturnDistancePx(profile, "ㅇ", hand, outward), .001f)
        } finally {
            prefs.edit().remove(setting).remove(enabled).apply()
        }
    }

    @Test fun scopedManualValuesOverrideAndRestoreMeasuredKeys() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = ctx.keyboardPreferences
        val profile = "manual-test"
        val hand = AnglePreset.BOTH
        val angle = manualAngleKey(profile, hand)
        val length = manualLengthKey(profile, hand)
        val calibrated = "calibrated.$profile.$hand.ㄴ"
        val distance = "distance.$profile.$hand.ㄴ"
        try {
            val edges = "20,65,110,155,200,245,290,335"
            prefs.edit().putString(calibrated, edges).putInt(distance, 12).apply()
            prefs.edit().putString(angle, "25,70,115,160,205,250,295,340").putInt(length, 24).apply()
            assertEquals(25.0, prefs.keyAngles(profile, "ㄴ", hand).end(0), .001)
            assertEquals(24f, ctx.keyDistanceDp(profile, "ㄴ", hand), .001f)
            assertEquals(24f, ctx.keyDistanceDp(profile, "ㅈ", hand), .001f)
            assertEquals(prefs.swipeAngles(AnglePreset.LEFT).end(0),
                prefs.keyAngles(profile, "ㄴ", AnglePreset.LEFT).end(0), .001)
            prefs.edit().remove(angle).remove(length).apply()
            assertEquals(20.0, prefs.keyAngles(profile, "ㄴ", hand).end(0), .001)
            assertEquals(12f, ctx.keyDistanceDp(profile, "ㄴ", hand), .001f)
        } finally {
            prefs.edit().remove(angle).remove(length).remove(calibrated).remove(distance).apply()
        }
    }

    @Test fun symbolDigitsShareEnglishHitRectsAndFaceSize() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = keyboardContext(instrument.targetContext)
            val prefs = ctx.keyboardPreferences
            val profile = "digit-test"
            val original = "originalBoardProportions"
            val previous = prefs.all[original] as? Boolean
            val position = "position.$profile.en"
            val edit = "$profile.en.threeKey.WIDTH"
            try {
                prefs.edit().putInt(edit, 125).apply()
                for (legacy in listOf(true, false)) for (mode in BoardPosition.entries) {
                    prefs.edit().putBoolean(original, legacy).putString(position, mode.name).apply()
                    fun digits(layout: Int): Map<Int, Pair<Rect, Float>> {
                        val board = LayoutInflater.from(ctx).inflate(layout, null) as KeyLayout
                        board.profile = profile
                        board.measure(View.MeasureSpec.makeMeasureSpec(1003, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(503, View.MeasureSpec.EXACTLY))
                        board.layout(0, 0, 1003, 503)
                        return board.keys.filter { it.text.singleOrNull()?.isDigit() == true }.associate {
                            it.id to (Rect().also(it::getHitRect) to it.textSize)
                        }
                    }
                    val letters = digits(R.layout.querty_view)
                    assertEquals(10, letters.size)
                    assertEquals("$mode legacy=$legacy", letters, digits(R.layout.punctuation_view))
                }
            } finally {
                val restore = prefs.edit().remove(position).remove(edit)
                if (previous == null) restore.remove(original) else restore.putBoolean(original, previous)
                restore.apply()
            }
        }
    }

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
                    val left = board.keys.minOf { it.left }
                    val right = board.keys.maxOf { it.right }
                    assertEquals(1.62, (right - left).toDouble() / board.height, .03)
                    assertTrue(left > board.width - right)
                } else {
                    val left = board.findViewById<View>(R.id.spaceKey)
                    val right = board.findViewById<View>(R.id.splitSpaceKey)
                    assertEquals(View.VISIBLE, right.visibility)
                    assertTrue(right.width > 0 && right.height == left.height)
                    // Face insets add to the shared-space touch gap in the reference layout.
                    val spaceGap = right.left - left.right
                    val five = board.findViewById<View>(R.id.fiveKey)
                    val six = board.findViewById<View>(R.id.sixKey)
                    val numberGap = six.left - five.right
                    val q = board.findViewById<View>(R.id.qKey)
                    assertEquals(q.height * 1.3f, q.width.toFloat(), 1f)
                    if (ctx.originalBoardProportions) {
                        assertTrue(spaceGap > 0 && numberGap > spaceGap)
                    } else {
                        assertTrue(spaceGap > 0 && numberGap > spaceGap)
                        assertTrue(kotlin.math.abs(five.width - six.width) <= 1)
                        val a = board.findViewById<View>(R.id.aKey)
                        assertTrue(kotlin.math.abs((a.left-q.left) - q.width/4f) <= 1f)
                    }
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

    @Test fun shadowVowelUsesTheSameGestureWithoutChangingTheLiveVowel() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = keyboardContext(instrument.targetContext)
            val view = pe.aioo.openmoa.view.keyboardview.OpenMoaView(ctx)
            val board = view.findViewById<KeyLayout>(R.id.constraintLayout)
            board.profile = "shadow-test"
            board.measurementHand = { AnglePreset.BOTH }
            val records = pe.aioo.openmoa.stats.SentenceMeasurements(ctx.getSharedPreferences("practice_samples", 0),
                "shadow-test.BOTH")
            val key = board.findViewById<EditableKey>(R.id.giyeokKey)
            var actual: String? = null
            var candidate: String? = null
            board.sentenceReceiver = { { _, _, _, _, _, predicted, _ -> candidate = predicted } }
            board.practiceStroke = { _, _, vowel, _ -> actual = vowel; true }
            fun swipe() {
                val now = android.os.SystemClock.uptimeMillis()
                // 30° is ↘ normally and → with the test candidate's 40° boundary.
                for ((action, x, y) in listOf(Triple(0,20f,20f), Triple(1,220f,135f))) {
                    val event = android.view.MotionEvent.obtain(now, now + action, action, x, y, 0)
                    key.dispatchTouchEvent(event)
                    event.recycle()
                }
            }
            try {
                records.setAngleTrial(ctx.keyboardPreferences.keyAngles(board.profile, "ㄱ", AnglePreset.BOTH).sectorEdges().joinToString(","),
                    "40,68,112,158,202,248,292,338", 0, emptySet())
                swipe()
                assertEquals("ㅡ", actual)
                assertEquals("ㅏ", candidate)
                records.clear()
                swipe()
                assertEquals("ㅡ", actual)
                assertNull(candidate)
            } finally {
                records.clear()
            }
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
                val cells = board.densityCells
                val tileCount = (1 + cells.values.maxOf { it.column }) * (1 + cells.values.maxOf { it.row })
                val bytes = ByteArray(tileCount * DensityMap.SIDE * DensityMap.SIDE) { DensityMap.LETTERS.indexOf('ㅌ').toByte() }
                ctx.keyboardPreferences.edit().putString(board.densityPref, java.util.Base64.getEncoder().encodeToString(bytes)).apply()
                layout()
                assertTrue(board.usingDensity)
                start("ㄴ")
                release(.07f)
                assertEquals("는", assembler.getUnresolved())
                assertEquals("느", assembler.appendJamo("ㅣ"))
                assertEquals("티", assembler.getUnresolved())
                assertEquals(before, rects())
            } finally { ctx.keyboardPreferences.edit().remove(storage).remove(common).remove(board.densityPref).apply() }
        }
    }

    @Test fun densityCorrectionPersistsUntilRemovedAndMigratesPreviousTrials() {
        val inst = InstrumentationRegistry.getInstrumentation()
        inst.runOnMainSync {
            val ctx = keyboardContext(inst.targetContext)
            val board = pe.aioo.openmoa.view.keyboardview.OpenMoaView(ctx)
                .findViewById<KeyLayout>(R.id.constraintLayout)
            board.profile = "density-test"
            board.onSentenceDown = { _,_,_ -> }
            fun layout() {
                board.requestLayout()
                board.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY))
                board.layout(0,0,1000,500)
            }
            layout()
            val pref = board.densityPref
            val key = board.keys.single { it.defaultLabel == "ㄷ" }
            val rect = Rect().also(key::getHitRect)
            val cells = board.densityCells
            val width = (1+cells.values.maxOf { it.column })*DensityMap.SIDE
            val height = (1+cells.values.maxOf { it.row })*DensityMap.SIDE
            val bytes = ByteArray(width*height) { DensityMap.LETTERS.indexOf('ㅇ').toByte() }
            val prefs = ctx.keyboardPreferences
            try {
                prefs.edit().putString(pref,java.util.Base64.getEncoder().encodeToString(bytes))
                    .putLong("$pref.until",System.currentTimeMillis()+60000).apply()
                layout()
                assertEquals(rect,Rect().also(key::getHitRect))
                assertTrue(board.usingDensity)
                val space = board.keys.first { it.id == R.id.spaceKey }
                assertSame(space,board.resolvedKey(space.left+1f,space.top+1f))
                var pressed = ""
                board.practiceStroke = { target,_,_,_ -> pressed = target; true }
                val time = android.os.SystemClock.uptimeMillis()
                for (action in listOf(android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP)) {
                    val event = android.view.MotionEvent.obtain(time,time+action,action,rect.exactCenterX(),rect.exactCenterY(),0)
                    board.dispatchTouchEvent(event)
                    event.recycle()
                }
                assertEquals("ㅇ",pressed)
                assertFalse(prefs.contains("$pref.until"))
                layout()
                assertTrue(board.usingDensity)
                prefs.edit().remove(pref).apply()
                layout()
                assertFalse(board.usingDensity)
                prefs.edit().putString(pref,java.util.Base64.getEncoder().encodeToString(bytes))
                    .putLong("$pref.until",System.currentTimeMillis()-1).apply()
                layout()
                assertSame(key,board.resolvedKey(rect.exactCenterX(),rect.exactCenterY()))
            } finally { prefs.edit().remove(pref).remove("$pref.until").apply() }
        }
    }

    @Test fun spaceBoundaryRoutesFromItsNeighbourAndGuidedTapsSuppressCommands() {
        val inst = InstrumentationRegistry.getInstrumentation()
        inst.runOnMainSync {
            val ctx = keyboardContext(inst.targetContext)
            val view = pe.aioo.openmoa.view.keyboardview.OpenMoaView(ctx)
            val board = view.findViewById<KeyLayout>(R.id.constraintLayout)
            val frame = pe.aioo.openmoa.view.KeyboardFrameLayout(ctx)
            frame.setKeyboardView(view)
            val output = mutableListOf<pe.aioo.openmoa.view.message.BaseKeyMessage>()
            frame.onKeyMessage = { output.add(it) }
            board.profile = "function-test"
            board.onSentenceDown = { _, _, _ -> }
            fun layout() {
                view.measure(View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(500,View.MeasureSpec.EXACTLY))
                view.layout(0,0,1000,500)
            }
            layout()
            val pref = board.densityPref
            val space = board.keys.first { it.id == R.id.spaceKey }.defaultLabel
            val contacts = List(24) { pe.aioo.openmoa.stats.KeyContact(space,.5f,.12f,space,null,null,
                physical = pe.aioo.openmoa.stats.PhysicalTouch(space,.5f,.12f,board.layoutId,"keytap.$space")) }
            val map = DensityMap.replay(board.densityCells, board.layoutId, contacts, boxes = board.adaptive.boxes)!!.map
            fun tap(x: Float, y: Float) {
                val time = android.os.SystemClock.uptimeMillis()
                for (action in listOf(android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP)) {
                    val event = android.view.MotionEvent.obtain(time,time+action,action,x+board.left,y+board.top,0)
                    view.dispatchTouchEvent(event)
                    event.recycle()
                }
            }
            try {
                ctx.keyboardPreferences.edit().putString(pref,map.encode()).apply()
                board.requestLayout()
                layout()
                val letter = board.keys.first { it.defaultLabel == "ㅊ" }
                tap(letter.left+letter.width*.5f, letter.bottom-1f)
                assertEquals(" ", (output.single() as pe.aioo.openmoa.view.message.StringKeyMessage).key)
                var captured = 0
                board.targetTap = { _,_,_ -> captured++; true }
                for (key in board.keys.filter { it.id in setOf(R.id.spaceKey,R.id.enterKey,R.id.iKey) }) {
                    tap(key.left+key.width*.5f,key.top+key.height*.5f)
                }
                assertEquals(3,captured)
                assertEquals(1,output.size)
            } finally { ctx.keyboardPreferences.edit().remove(pref).apply() }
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
            val debugPref = DEBUG_BOUNDARY_FEEDBACK
            val previousDebug = ctx.keyboardPreferences.all[debugPref] as? Boolean
            try {
                ctx.keyboardPreferences.edit().putString(pref,"ㄴ|ㅈ|TOP|15").putBoolean(debugPref,false).apply()
                val board = openBoard()
                assertEquals(rectangles(before),rectangles(board))
                val n = board.keys.single { it.defaultLabel == "ㄴ" }
                val x = n.left + n.width / 2f
                val observed = mutableListOf<String>()
                board.practiceStroke = { key, _, _, _ -> observed.add(key); true }
                val target = board.keys.single { it.defaultLabel == "ㅈ" }
                val pixels = android.graphics.Bitmap.createBitmap(board.width, board.height, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(pixels)
                fun checkMarker(expected: Boolean) {
                    pixels.eraseColor(android.graphics.Color.TRANSPARENT)
                    board.draw(canvas)
                    fun redAt(x: Int, y: Int): Boolean {
                        val color = pixels.getPixel(x,y)
                        return android.graphics.Color.red(color) - android.graphics.Color.green(color) > 70
                    }
                    val center = target.left + target.width / 2
                    assertEquals(expected, redAt(center, target.bottom - target.height / 7))
                    assertFalse(redAt(center, target.top + target.height / 3))
                    assertFalse(redAt(n.left + n.width / 2, n.bottom - n.height / 7))
                    assertFalse(redAt(0,0))
                }
                for ((debug, depth) in listOf(false to .10f, true to .10f, true to .25f)) {
                    ctx.keyboardPreferences.edit().putBoolean(debugPref,debug).apply()
                    val time = android.os.SystemClock.uptimeMillis()
                    for (action in listOf(android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP)) {
                        val event = android.view.MotionEvent.obtain(time,time + action,action,x,n.top + n.height * depth,0)
                        board.dispatchTouchEvent(event)
                        event.recycle()
                        if (action == android.view.MotionEvent.ACTION_DOWN) checkMarker(debug && depth < .15f)
                    }
                }
                assertEquals(listOf("ㅈ","ㅈ","ㄴ"),observed)
                val time = android.os.SystemClock.uptimeMillis()
                for ((action, depth) in listOf(android.view.MotionEvent.ACTION_DOWN to .5f,
                    android.view.MotionEvent.ACTION_MOVE to -.1f, android.view.MotionEvent.ACTION_CANCEL to -.1f)) {
                    val event = android.view.MotionEvent.obtain(time,time,action,x,n.top + n.height * depth,0)
                    board.dispatchTouchEvent(event)
                    event.recycle()
                    checkMarker(false)
                }
            } finally {
                val edit = ctx.keyboardPreferences.edit().remove(pref)
                if (previousDebug == null) edit.remove(debugPref) else edit.putBoolean(debugPref,previousDebug)
                edit.apply()
            }
        }
    }

    @Test fun privateFieldsExcludeStatistics() {
        val info = EditorInfo()
        for (variation in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)) {
            info.inputType = InputType.TYPE_CLASS_TEXT or variation
            assertTrue(info.isPrivateInput())
            assertFalse(InputStatistics.allowed(info))
        }
        info.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        assertTrue(info.isPrivateInput())
        assertFalse(InputStatistics.allowed(info))
        for (type in listOf(InputType.TYPE_NULL, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME)) {
            info.inputType = type
            assertFalse(info.isPrivateInput())
            assertFalse(InputStatistics.allowed(info))
        }
        info.inputType = InputType.TYPE_CLASS_TEXT
        assertTrue(InputStatistics.allowed(info))
        info.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        assertTrue(info.isPrivateInput())
        assertFalse(InputStatistics.allowed(info))
    }
}
