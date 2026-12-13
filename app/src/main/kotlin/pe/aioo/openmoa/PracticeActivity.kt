package pe.aioo.openmoa

import pe.aioo.openmoa.hangul.SentenceCalibration
import pe.aioo.openmoa.hangul.PassageAlignment
import pe.aioo.openmoa.hangul.prioritizedPassage
import pe.aioo.openmoa.stats.spatialTrial
import pe.aioo.openmoa.stats.DeleteEdgeTrial
import pe.aioo.openmoa.stats.DensityMap
import pe.aioo.openmoa.stats.ContactBoundary
import pe.aioo.openmoa.view.ContactBoard
import pe.aioo.openmoa.view.ReachPlot
import pe.aioo.openmoa.view.KeyContactPlot
import pe.aioo.openmoa.view.KeyLayout
import pe.aioo.openmoa.stats.TouchRole
import pe.aioo.openmoa.stats.KeyContact
import android.content.Intent
import android.app.AlertDialog
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.UnderlineSpan
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.WindowInsets
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import pe.aioo.openmoa.config.*
import pe.aioo.openmoa.view.AngleAxis
import pe.aioo.openmoa.view.CalibrationPlot
import pe.aioo.openmoa.hangul.LengthCalibration
import pe.aioo.openmoa.hangul.syllable
import pe.aioo.openmoa.hangul.AngleDensity
import pe.aioo.openmoa.hangul.SwipeCalibration
import pe.aioo.openmoa.hangul.vowelExercises
import pe.aioo.openmoa.hangul.SwipeDirection
import pe.aioo.openmoa.hangul.SwipeAngles
import pe.aioo.openmoa.hangul.SentenceStrokeReceiver
import pe.aioo.openmoa.hangul.SentenceGestureTrace
import pe.aioo.openmoa.hangul.SentenceStroke
import pe.aioo.openmoa.stats.SentenceMeasurements
import kotlin.math.*

class PracticeActivity : KeyboardSettingsScreen() {
    companion object {
        const val FIELD = "pe.aioo.openmoa.practice"
        const val DRILL = "pe.aioo.openmoa.guided"
        internal var measuringHand: (() -> AnglePreset)? = null
        internal var stroke: ((String, Double?, String?, Float) -> Boolean)? = null
        internal var sample: SentenceStrokeReceiver? = null
        internal var contact: ((KeyLayout, Float, Float) -> Unit)? = null
        internal var targetTap: ((KeyLayout, Float, Float) -> Boolean)? = null
        internal var deleted: (() -> Unit)? = null
        internal val passages = pe.aioo.openmoa.hangul.measurementPassages
        private const val EXPORT_MEASUREMENT = 23
        private const val BATCH = 3
        private const val ANGLE_CHECK_COUNT = 12
    }

    private enum class Screen { START, DIRECTION, REPORT, LENGTH, COMPOUND, TEXT, KEY_TAPS, ANGLE_CHECK, DELETE_EDGE }
    private val consonants = SentenceReview.CONSONANTS.toSet()
    private var screen = Screen.TEXT
    private val guidedProfile get() = intent.getStringExtra("guidedProfile")
    private var beforeTrial: Bundle? = null
    private var appliedTrial: Bundle? = null
    private var beforeErrors = -1
    private var afterErrors = -1
    private var handChosen = false
    private lateinit var hand: AnglePreset
    private val editTaps = mutableListOf<DeleteEdgeTrial.Tap>()
    private var editScope: String? = null
    private var observedCell: Int? = null
    private var observedKey: String? = null
    private var firstOutput: String? = null
    private lateinit var nextEdit: Button
    private var tapTarget = ""
    private var angleKeys = ""
    private var showOrdinary = false
    private var promptedDirection = SwipeDirection.RIGHT
    private var tapCount = 0
    private var consonant = "ㅇ"
    private var exercise = 0
    private val store by lazy { getSharedPreferences("practice_samples", MODE_PRIVATE) }
    private fun series(hand: AnglePreset, key: String) = "$keyboardProfile.$hand.$key"
    private val series get() = series(hand, consonant)
    private var calibration = SwipeCalibration()
    private var lengths = LengthCalibration()
    private lateinit var sentenceStatus: TextView
    private lateinit var promptLabel: TextView
    private lateinit var countLabel: TextView
    private lateinit var feedback: EditText
    private lateinit var progress: ProgressBar
    private val progressKey get() = "sentence.$keyboardProfile.$hand.next"
    private var index = 0
    private var challenge: String? = null
    private var challengeEdge: String? = null
    private var guidedIndex = -1
    private val passageIndex get() = if (guidedIndex >= 0) guidedIndex else index
    private val promptText get() = challenge ?: passages[passageIndex]

    private fun choosePassage() {
        val recent = measurements.contacts(1600).asReversed().asSequence()
            .mapNotNull { it.physical?.prompt?.toIntOrNull() }.distinct().take(BATCH).toMutableSet()
        if (guidedIndex >= 0) recent.add(guidedIndex)
        val retry = if (index % BATCH == 0 && keyboardPreferences.getBoolean("statistics", false)) {
            val board = ContactBoard(this, keyboardProfile, hand, emptyList()).board
            val stats = pe.aioo.openmoa.stats.InputStatistics(this)
            board.adaptive.edges.map { edge ->
                edge to stats.signal(board.adaptiveScope, edge, "retry")
            }.maxByOrNull { it.second }?.takeIf { it.second > 0 }?.first
        } else null
        guidedIndex = prioritizedPassage(measurements.read(), recent, retry?.let { it.donor to it.target })
    }
    private var fromMeasurementList = false
    private var result = false
    private var draft = ""
    private var handDrafts = Bundle()
    private val measurements get() = SentenceMeasurements(store, "$keyboardProfile.$hand")
    private var exportProfile: String? = null
    private var exportHand: AnglePreset? = null
    private var retryIndex: Int? = null
    private var showHeatmap = true
    private var keyDetails = false
    private var reportDetails = false
    private var codaMap = false
    private var details = false
    private var reportKey: String? = null

    private lateinit var page: LinearLayout
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        fromMeasurementList = state?.getBoolean("fromMeasurementList") ?: false
        state?.getString("promptedDirection")?.let { promptedDirection = SwipeDirection.valueOf(it) }
        tapTarget = state?.getString("tapTarget").orEmpty()
        angleKeys = state?.getString("angleKeys").orEmpty()
        showOrdinary = state?.getBoolean("showOrdinary") ?: intent.getBooleanExtra("ordinarySource", intent.getBooleanExtra("showResult", false))
        tapCount = state?.getInt("tapCount") ?: 0
        hand = state?.getString("hand")?.let(AnglePreset::valueOf) ?: intent.getStringExtra("reviewHand")?.let { name -> AnglePreset.entries.find { it.name == name && it != AnglePreset.CUSTOM } }
            ?: keyboardPreferences.calibrationHand()
        challenge = state?.getString("challenge")
        challengeEdge = state?.getString("challengeEdge")
        exportProfile = state?.getString("exportProfile")
        exportHand = state?.getString("exportHand")?.let(AnglePreset::valueOf)
        reportDetails = state?.getBoolean("reportDetails") ?: intent.getBooleanExtra("showMapDetails", false)
        codaMap = state?.getBoolean("codaMap") ?: false
        showHeatmap = state?.getBoolean("showHeatmap") ?: true
        handDrafts = state?.getBundle("handDrafts") ?: Bundle()
        beforeTrial = state?.getBundle("beforeTrial")
        appliedTrial = state?.getBundle("appliedTrial")
        beforeErrors = state?.getInt("beforeErrors", -1) ?: -1
        afterErrors = state?.getInt("afterErrors", -1) ?: -1
        handChosen = state?.getBoolean("handChosen") ?: (guidedProfile != null)
        consonant = state?.getString("key") ?: "ㅇ"
        screen = state?.getString("screen")?.let(Screen::valueOf) ?: Screen.TEXT
        exercise = state?.getInt("exercise") ?: 0
        loadSamples()
        if (intent.getBooleanExtra("deleteEdgeCheck", false)) {
            screen = Screen.DELETE_EDGE
            handChosen = true
            editScope = state?.getString("editScope")
            val cells = state?.getIntArray("editCells") ?: IntArray(0)
            val outputs = state?.getStringArrayList("editOutputs").orEmpty()
            if (cells.size == outputs.size && cells.size <= DeleteEdgeTrial.TOTAL)
                for (i in cells.indices) editTaps.add(DeleteEdgeTrial.Tap(i % 2 == 0, cells[i], outputs[i]))
        }
        if (screen == Screen.DIRECTION && calibration.complete) screen = Screen.REPORT
        index = state?.getInt("index") ?: store.getInt(progressKey, 0).coerceIn(passages.indices)
        result = state?.getBoolean("result") ?: intent.getBooleanExtra("showResult", false)
        guidedIndex = state?.getInt("guidedIndex", -1) ?: -1
        if (guidedProfile != null && !result && guidedIndex < 0) choosePassage()
        if (screen == Screen.ANGLE_CHECK && tapCount !in angleKeys.indices) {
            screen = Screen.TEXT
            result = true
        }
        if (result) handChosen = true
        draft = state?.getString("draft").orEmpty()
        if (state == null && intent.getBooleanExtra("directionCheck", false)) {
            val board = ContactBoard(this, keyboardProfile, hand, emptyList()).board
            val keys = availableConsonants(board)
            if (keys.isNotEmpty()) {
                val samples = measurements.read().groupBy { it.key }.mapValues { SentenceCalibration(it.value) }
                promptedDirection = recommendedDirection(keys, samples)
                angleKeys = directionKeys(keys, samples, promptedDirection).joinToString("")
                handChosen = true
                screen = Screen.ANGLE_CHECK
            }
        }
        render()
    }

    override fun onRestart() {
        super.onRestart()
        if (screen == Screen.TEXT && result) render()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !result) (currentFocus as? EditText)?.let { input ->
            openKeyboard(input)
        }
    }

    override fun onResume() {
        super.onResume()
        measuringHand = { hand }
        stroke = ::receiveStroke
        sample = ::measureSentence
        contact = ::measureContact
        targetTap = { board, x, y ->
            if (screen == Screen.DELETE_EDGE && editTaps.size < DeleteEdgeTrial.TOTAL && ::nextEdit.isInitialized) {
                if (editScope == null) editScope = board.deleteEdgePref
                if (board.supportsDeleteCheck && editScope == board.deleteEdgePref && !board.usingDeleteEdge) {
                    // Count the first DOWN only. Let the IME deliver the actual edit normally.
                    if (observedCell == null) {
                        observedKey = board.resolvedKey(x,y)?.defaultLabel
                        observedCell = board.deleteEdgeCell(x,y)
                    } else if (firstOutput == null) {
                        // A later edit cannot establish what the first touch produced.
                        observedKey = null
                    }
                    nextEdit.isEnabled = true
                } else {
                    countLabel.text = "자판 배치가 바뀌었습니다. 설정에서 다시 시작하세요."
                    nextEdit.isEnabled = false
                }
            }
            val measuring = screen == Screen.KEY_TAPS
            if (measuring && tapTarget in board.adaptive.boxes) {
                val point = board.physical(x, y, "keytap.$tapTarget")
                if (point != null) {
                    val actual = board.resolvedKey(x,y)?.defaultLabel
                    measurements.add(KeyContact(actual, null, null, tapTarget, null, null,
                        adjusted = board.boundaryAdjusted, physical = point, densityMapId = board.activeDensity?.id))
                    countLabel.text = "기록 ${++tapCount}회"
                }
            }
            measuring
        }
        deleted = ::backspace
    }

    private fun sentenceField(): EditText? = (currentFocus as? EditText)?.takeIf {
        screen == Screen.TEXT && !result && it.privateImeOptions == FIELD
    }

    private data class Released(val id: Int, val key: String, val before: String, val cursor: Int)
    private val downContacts = mutableMapOf<String,Int>()
    private var released: Released? = null
    private var settledText = ""
    private val retainedPositions = mutableMapOf<Int, MutableList<Int>>()

    // Android may replace the whole composing range several times during one gesture.
    // Compare settled text between releases. A coda can extend an existing syllable.
    private fun settleTouches(input: EditText) {
        val release = released
        released = null
        val value = input.text.toString()
        val end = input.selectionEnd
        val appended = release != null && release.cursor == release.before.length &&
            end == input.selectionStart && end == value.length && end in release.cursor..release.cursor+1 &&
            end > 0 && value != release.before && release.before.startsWith(value.dropLast(1))
        val common = settledText.commonPrefixWith(value).length
        val extendsLast = appended && release!!.before == settledText && common == settledText.lastIndex &&
            common in value.indices && SentenceStroke.canFinishSyllable(settledText[common], value[common])
        retainedPositions.keys.removeAll { it >= common && !(extendsLast && it == common) }
        settledText = value
        if (!appended || release == null) return
        val ch = value.last()
        val made = if (ch in '가'..'힣') com.github.kimkevin.hangulparser.HangulParser.disassemble(ch) else listOf(ch.toString())
        if (release.key == made.first() || release.key in made.getOrNull(2)?.let { pe.aioo.openmoa.hangul.codaKeys(it) }.orEmpty())
            retainedPositions.getOrPut(end-1) { mutableListOf() }.add(release.id)
    }

    private fun measureContact(board: KeyLayout, x: Float, y: Float) {
        val input = sentenceField() ?: return
        settleTouches(input)
        val caret = minOf(input.selectionStart, input.selectionEnd)
        if (caret < input.length()) retainedPositions.keys.removeAll { it >= caret }
        val keys = board.keys.filter { it.visibility == View.VISIBLE && it.width > 0 && it.height > 0 }
        val hit = board.resolvedKey(x,y)
        val mode = when {
            board.usingDensity -> "개인 타점 지도"
            board.boundaryAdjusted || board.codaBoundaries.isNotEmpty() -> "부분 경계 보정"
            else -> "표시된 키 경계"
        }
        val physicalKey = keys.firstOrNull { x >= it.left && x < it.right && y >= it.top && y < it.bottom }?.defaultLabel
        val changed = if (physicalKey != null && hit != null && physicalKey != hit.defaultLabel)
            " · $physicalKey 위치 → ${hit.defaultLabel} 판정" else ""
        if (guidedProfile == null) sentenceStatus.text = "${board.inputHand.label} · $mode$changed"
        // Function keys (especially delete) can be deliberate while a syllable is expected.
        val consonantHit = hit?.defaultLabel?.singleOrNull()?.let(consonants::contains) == true
        val space = keys.firstOrNull { it.id == R.id.spaceKey }
        val characterKey = hit == null || consonantHit || (hit?.id == R.id.spaceKey && hit.assignmentLabel("tap") == null)
        val coda = if (consonantHit) SentenceStroke.pendingCoda(promptText, input.text, input.selectionStart, input.selectionEnd) else null
        val expected = if (characterKey) {
            val start = input.selectionStart
            val end = input.selectionEnd
            SentenceStroke.touchTarget(promptText, input.text, start, end) ?: if (start == end && start in 0..input.length()) {
                val cursor = PassageAlignment.compare(promptText, input.text.take(start).toString())?.anchoredCursor
                space?.defaultLabel?.takeIf { cursor != null && promptText.getOrNull(cursor) == ' ' }
            } else null
        } else null
        val role = when {
            !consonantHit || expected?.singleOrNull()?.let(consonants::contains) != true -> null
            coda == null -> TouchRole.ONSET
            (input.text[caret - 1] - '가') % 28 == 0 -> TouchRole.SIMPLE_CODA
            else -> TouchRole.COMPOUND_CODA
        }
        val intended = keys.firstOrNull { it.defaultLabel == expected }
        val keyName = hit?.let { if (characterKey) it.defaultLabel
            else it.contentDescription?.toString()?.ifBlank { it.defaultLabel } ?: it.defaultLabel }
        val id = measurements.add(KeyContact(keyName, hit?.let { (x-it.left)/it.width }, hit?.let { (y-it.top)/it.height },
            expected, intended?.let { (x-it.left)/it.width }, intended?.let { (y-it.top)/it.height }, board.boundaryAdjusted, physical = board.physical(x,y, if (challenge == null) passageIndex.toString() else "challenge.${passages.indexOfFirst { promptText in it }}"), role = role, densityMapId = board.activeDensity?.id))
        if (keyName != null) downContacts[keyName] = id
    }

    private fun backspace() {
        val input = sentenceField() ?: return
        val start = minOf(input.selectionStart, input.selectionEnd)
        val affected = if (input.selectionStart != input.selectionEnd) start else start - 1
        if (affected !in input.text.indices) return
        measurements.recordBackspace()
        retryIndex = SentenceStroke.targetIndex(promptText, input.text, affected, affected)
    }

    private fun measureSentence(key: String, angles: List<Double>, vowel: String?, distance: Float, appliedCoda: String?, shadowVowel: String?, trace: SentenceGestureTrace?) {
        val input = sentenceField() ?: return
        val touch = downContacts.remove(key)?.let { key to it }
        if (touch != null && touch.first == key && input.selectionStart == input.selectionEnd && input.selectionStart in 0..input.length()) {
            released = Released(touch.second, appliedCoda ?: key, input.text.toString(), input.selectionStart)
        }
        val pos = SentenceStroke.targetIndex(promptText, input.text, input.selectionStart, input.selectionEnd)
        val retry = pos != null && pos == retryIndex
        retryIndex = null
        val coda = SentenceStroke.pendingCoda(promptText, input.text, input.selectionStart, input.selectionEnd)
        val target = pos?.takeIf { coda == null }?.let { promptText[it] }
        val stroke = SentenceStroke(target, key, vowel, angles, distance, retry, contactIndex = touch?.second, expectedCoda = coda, appliedCoda = appliedCoda,
            shadowVowel = shadowVowel.takeIf { challenge == null })
        if (coda != null && touch != null && vowel == null && angles.isEmpty()) measurements.confirmCodaTap(touch.second, coda)
        val expectedTap = when {
            coda != null -> true
            stroke.sameKey -> false
            else -> null
        }
        val sample = if (stroke.sameKey) stroke.intendedVowel?.let { trace?.sample(it) } else null
        if (target != null || expectedTap != null || angles.isNotEmpty()) measurements.add(stroke.copy(expectedTap = expectedTap, returnSample = sample))
    }

    override fun onPause() { targetTap = null; measuringHand = null; stroke = null; sample = null; contact = null; deleted = null; super.onPause() }
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("fromMeasurementList",fromMeasurementList)
        out.putString("challenge", challenge)
        out.putString("challengeEdge", challengeEdge)
        out.putString("exportProfile", exportProfile)
        out.putString("exportHand", exportHand?.name)
        out.putBoolean("reportDetails", reportDetails)
        out.putBoolean("codaMap", codaMap)
        out.putBoolean("showHeatmap", showHeatmap)
        out.putBundle("handDrafts", handDrafts)
        out.putBoolean("handChosen", handChosen)
        out.putBundle("beforeTrial", beforeTrial)
        out.putBundle("appliedTrial", appliedTrial)
        out.putInt("beforeErrors", beforeErrors)
        out.putInt("afterErrors", afterErrors)
        out.putString("hand", hand.name)
        out.putString("editScope", editScope)
        out.putIntArray("editCells", editTaps.map { it.cell }.toIntArray())
        out.putStringArrayList("editOutputs", ArrayList(editTaps.map { it.output }))
        out.putString("tapTarget", tapTarget)
        out.putInt("tapCount", tapCount)
        out.putString("promptedDirection", promptedDirection.name)
        out.putString("angleKeys", angleKeys)
        out.putBoolean("showOrdinary", showOrdinary)
        out.putString("key", consonant)
        out.putString("screen", screen.name)
        out.putInt("exercise", exercise)
        out.putInt("index", index)
        out.putInt("guidedIndex", guidedIndex)
        out.putBoolean("result", result)
        out.putString("draft", draft)
    }

    private fun label(value: String, size: Float) = TextView(this).apply {
        text = value
        textSize = size
        if (size >= 17) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
        setLineSpacing(dp(2).toFloat(), 1f)
        setPadding(0, dp(6), 0, dp(6))
        page.addView(this)
    }

    private fun action(name: String, click: () -> Unit) = Button(this).apply {
        text = name
        setOnClickListener { click() }
        page.addView(this)
    }

    private fun samplesFor(hand: AnglePreset, key: String): DoubleArray =
        store.getString(series(hand, key), "").orEmpty().split(',').mapNotNull { it.toDoubleOrNull() }.toDoubleArray()

    private fun loadSamples() {
        calibration = SwipeCalibration(samplesFor(hand, consonant))
        lengths = LengthCalibration(store.getString("length.$series", "").orEmpty().split(',').mapNotNull { it.toFloatOrNull() })
    }

    private fun navigate(next: Screen) {
        (currentFocus as? EditText)?.let {
            it.windowInsetsController?.hide(WindowInsets.Type.ime())
        }
        retryIndex = null
        if (screen == Screen.START) fromMeasurementList = true
        if (next == Screen.START) fromMeasurementList = false
        screen = next
        render()
    }


    private fun practiceField(tag: String) = object : EditText(this) {
        private val wave = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = getColor(R.color.settings_error)
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = resources.displayMetrics.density
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val lines = layout ?: return
            val value = editableText
            val marks = value.getSpans(0, value.length, TypoInk::class.java)
            if (marks.isEmpty()) return
            canvas.save()
            canvas.translate(compoundPaddingLeft.toFloat(), totalPaddingTop.toFloat())
            val step = wave.strokeWidth * 2
            for (mark in marks) {
                val offset = value.getSpanStart(mark)
                val line = lines.getLineForOffset(offset)
                val start = lines.getPrimaryHorizontal(offset)
                val end = if (offset + 1 == lines.getLineEnd(line)) lines.getLineRight(line)
                    else lines.getPrimaryHorizontal(offset + 1)
                val base = lines.getLineBaseline(line) + step
                val curve = android.graphics.Path()
                var x = minOf(start, end)
                val right = maxOf(start, end)
                curve.moveTo(x, base)
                var bend = step
                while (x < right) {
                    val next = minOf(right, x + 2 * step)
                    curve.quadTo((x + next) / 2, base + bend, next, base)
                    bend = -bend
                    x = next
                }
                canvas.drawPath(curve, wave)
            }
            canvas.restore()
        }
    }.apply {
        privateImeOptions = tag
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        maxLines = 4
    }

    private fun openKeyboard(input: EditText) {
        input.requestFocus()
        input.post { input.windowInsetsController?.show(WindowInsets.Type.ime()) }
    }

    private fun selectHand(selected: AnglePreset) {
        if (hand != selected) {
            challengeEdge = null
            if (challenge != null) { challenge = null; draft = "" }
            retryIndex = null
            handDrafts.putString(hand.name, draft)
            handDrafts.putInt("index.$hand", index)
            draft = handDrafts.getString(selected.name).orEmpty()
            index = handDrafts.getInt("index.$selected", store.getInt("sentence.$keyboardProfile.$selected.next", 0)).coerceIn(passages.indices)
            reportKey = null
        }
        hand = selected
        handChosen = true
        loadSamples()
    }

    private fun startScreen() {
        label("입력 각도 측정", 28f)
        label(if (keyboardProfile == "wide") "펼친 화면 · 입력에 쓰는 손" else "커버 화면 · 입력에 쓰는 손", 16f)
        val hands = LinearLayout(this)
        page.addView(hands)
        fun choice(row: LinearLayout, title: String, active: Boolean, select: () -> Unit) {
            row.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                text = title
                minHeight = dp(48)
                isSelected = active
                minWidth = 0
                isAllCaps = false
                setPadding(0, 0, 0, 0)
                setTextColor(if (active) getColor(R.color.settings_ink) else getColor(R.color.settings_secondary))
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(if (active) getColor(R.color.settings_accent_soft) else getColor(R.color.settings_surface))
                }
                setOnClickListener { select() }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
        }
        for (h in listOf(AnglePreset.LEFT, AnglePreset.BOTH, AnglePreset.RIGHT))
            choice(hands, h.label, handChosen && h == hand) { selectHand(h); render() }
        action("문장 입력으로 측정") { result = false; navigate(Screen.TEXT) }
        if (!handChosen) return
        if (measurements.count > 0) action("문장 측정 결과 · ${measurements.count}회") {
            handChosen = true
            result = true
            navigate(Screen.TEXT)
        }
        directionActions(availableConsonants(ContactBoard(this, keyboardProfile, hand, emptyList()).board),
            measurements.read().groupBy { it.key }.mapValues { SentenceCalibration(it.value) })
        label("개별 키 정밀 측정", 19f)
        for (keys in listOf("ㅃㅉㄸㄲㅆ", "ㅂㅈㄷㄱㅅ", "ㅁㄴㅇㄹㅎ", "ㅋㅌㅊㅍ")) {
            val row = LinearLayout(this)
            page.addView(row)
            for (key in keys) {
                val n = samplesFor(hand, key.toString()).size
                val mark = when (n) {
                    0 -> ""
                    SwipeCalibration.ROUNDS * 8 -> " ✓"
                    else -> " ·"
                }
                choice(row, "$key$mark", consonant == key.toString()) {
                    consonant = key.toString(); loadSamples(); render()
                }
            }
        }
        val size = calibration.samples.size
        label("$consonant · ${hand.label}   $size / ${SwipeCalibration.ROUNDS * 8}획", 17f)
        if (!calibration.complete) action(if (size == 0) "$consonant 키만 측정" else "$consonant 키 측정 이어서") { navigate(Screen.DIRECTION) }
        if (size > 0) action("각도 분포와 추천 보기") { navigate(Screen.REPORT) }
        action(if (lengths.complete) "긋기 길이 결과" else "탭과 긋기 길이 측정") { navigate(Screen.LENGTH) }
        action("복합 모음 연습") { exercise = 0; navigate(Screen.COMPOUND) }
        action("전체 테스트 초기화") {
            confirmReset("모든 손·자음·화면의 각도와 길이 측정 기록, 문장 측정 기록을 지울까요? 이미 적용한 판정 설정은 유지됩니다.") {
                store.edit().clear().apply()
                loadSamples()
                resetText()
                exercise = 0
                render()
            }
        }
    }

    private fun resetText() {
        challengeEdge = null
        challenge = null
        result = false
        index = 0
        retryIndex = null
        draft = ""
    }

    private fun confirmReset(message: String, title: String = "테스트 초기화", reset: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setNegativeButton("취소", null).setPositiveButton(title) { _, _ -> reset() }.show()
    }

    private fun resetCurrent() {
        val scope = when (screen) {
            Screen.LENGTH -> "$consonant · ${hand.label} 길이 측정"
            Screen.DIRECTION, Screen.REPORT -> "$consonant · ${hand.label} 각도 측정"
            Screen.TEXT -> "${hand.label} · 현재 화면 문장 측정"
            else -> "복합 모음 연습"
        }
        confirmReset("$scope 기록을 지우고 다시 시작할까요?") {
            when (screen) {
                Screen.LENGTH -> store.edit().remove("length.$series").apply()
                Screen.DIRECTION, Screen.REPORT -> store.edit().remove(series).apply()
                Screen.TEXT -> {
                    measurements.clear()
                    resetText()
                }
                else -> exercise = 0
            }
            loadSamples()
            navigate(if (screen == Screen.REPORT) Screen.DIRECTION else screen)
        }
    }

    private fun lengthResult() {
        val prefs = keyboardPreferences
        val current = keyDistanceDp(keyboardProfile, consonant, hand).roundToInt()
        val proposed = lengths.recommendation()
        label("$consonant · ${hand.label} 긋기 길이", 24f)
        label("누른 지점에서 가장 멀리 움직인 거리", 16f)
        fun range(values: List<Float>) = "${values.min().roundToInt()}–${values.max().roundToInt()} dp"
        label("자음 탭   ${range(lengths.taps)}", 18f)
        label("모음 긋기   ${range(lengths.swipes)}", 18f)
        label("현재 판정 길이   $current dp", 16f)
        if (proposed == null) label("탭과 긋기 거리를 구분하기 어렵습니다. 평소 속도로 다시 측정해 보세요.", 16f)
        else {
            label("추천 판정 길이   $proposed dp", 22f)
            if (proposed != current || hand != prefs.calibrationHand()) action("${hand.label} 선택 및 $consonant 추천 길이 적용" + manualResetLabel(manualLengthKey(keyboardProfile,hand))) {
                val edit = prefs.edit().remove(manualLengthKey(keyboardProfile,hand)).putInt("distance.$series", proposed)
                edit.remove("lengthEnabled.$keyboardProfile.$hand")
                if (hand != prefs.calibrationHand()) edit.putString("anglePreset", hand.name)
                edit.apply()
                render()
            }
        }
        if (prefs.contains("distance.$series")) action("이 자음의 길이 보정 해제") {
            prefs.edit().remove("distance.$series").apply(); render()
        }
        action("테스트 초기화") { resetCurrent() }
        action("측정 목록") { navigate(Screen.START) }
    }

    private fun guided() {
        val basic = screen == Screen.DIRECTION
        label(if (basic) "$consonant · ${hand.label}" else if (screen == Screen.LENGTH) "$consonant · 탭과 긋기 길이" else "복합 모음 연습", 24f)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        page.addView(progress)
        countLabel = label("", 15f)
        promptLabel = label("", 34f)
        promptLabel.gravity = Gravity.CENTER
        updatePrompt()
        feedback = practiceField(DRILL).apply {
            isSingleLine = true
            isCursorVisible = false
            hint = "한획 자판에서 한 번 긋고 손을 떼세요"
            page.addView(this)
        }
        action(if (basic) "지금까지의 분포 보기" else "측정 목록") {
            navigate(if (basic) Screen.REPORT else Screen.START)
        }
        action("테스트 초기화") { resetCurrent() }
        openKeyboard(feedback)
    }

    private fun updatePrompt() {
        if (screen == Screen.DIRECTION) {
            val d = calibration.target
            progress.max = SwipeCalibration.ROUNDS * 8
            progress.progress = calibration.samples.size
            countLabel.text = "${calibration.samples.size / 8 + 1} / ${SwipeCalibration.ROUNDS}회차   ·   ${progress.progress} / ${progress.max}획"
            promptLabel.text = syllable(consonant, d.vowel)
            // Both diagonals on each side of the vertical axis can produce the same syllable.
            val side = when {
                d.vowel.endsWith("L") -> "왼쪽으로"
                d.vowel.endsWith("R") -> "오른쪽으로"
                else -> null
            }
            if (side != null) countLabel.append("   ·   이번에는 $side")
        } else if (screen == Screen.LENGTH) {
            progress.max = LengthCalibration.ROUNDS * 2
            progress.progress = lengths.samples.size
            countLabel.text = "${progress.progress + 1} / ${progress.max}   ·   평소처럼 입력하세요"
            promptLabel.text = if (lengths.expectsTap) consonant else lengthTarget()
        } else {
            val task = vowelExercises[exercise % vowelExercises.size]
            progress.max = vowelExercises.size * 2
            progress.progress = exercise
            countLabel.text = "${exercise + 1} / ${progress.max}   ·   ${task.key}에서 손을 떼지 말고 그으세요"
            promptLabel.text = task.syllable
        }
    }

    private fun availableConsonants(board: KeyLayout) = board.keys
        .filter { it.visibility == View.VISIBLE && it.width > 0 && it.assignmentLabel("tap") == null }
        .map { it.defaultLabel }.filter { it.singleOrNull() in consonants }.distinct().toList()

    private fun recommendedDirection(keys: List<String>, samples: Map<String, SentenceCalibration>) =
        SwipeDirection.entries.minBy { d -> keys.sumOf { samples[it]?.anglesFor(d)?.size ?: 0 } }

    private fun directionKeys(keys: List<String>, samples: Map<String, SentenceCalibration>, d: SwipeDirection) =
        keys.sortedWith(compareBy<String> { samples[it]?.anglesFor(d)?.size ?: 0 }
            .thenBy { key -> SwipeDirection.entries.sumOf { samples[key]?.anglesFor(it)?.size ?: 0 } }).take(ANGLE_CHECK_COUNT)

    private fun directionActions(keys: List<String>, samples: Map<String, SentenceCalibration>) {
        if (keys.isEmpty()) return
        val suggested = recommendedDirection(keys, samples)
        fun sequence(d: SwipeDirection) = directionKeys(keys, samples, d)
        fun begin(d: SwipeDirection) {
            promptedDirection = d
            angleKeys = sequence(d).joinToString("")
            tapCount = 0
            result = false
            navigate(Screen.ANGLE_CHECK)
        }
        action("추천 방향 ${suggested.arrow} · ${sequence(suggested).size}글자 측정") { begin(suggested) }
        action("측정 방향 직접 선택") {
            val dirs = SwipeDirection.entries
            AlertDialog.Builder(this).setTitle("어느 방향을 측정할까요?")
                .setItems(dirs.map { d -> "${d.arrow}　${sequence(d).take(4).joinToString("") { syllable(it, d.vowel).orEmpty() }}…" }.toTypedArray()) { _, i -> begin(dirs[i]) }
                .show()
        }
    }

    private fun updateAnglePrompt() {
        val text = SpannableString(angleKeys.map { syllable(it.toString(), promptedDirection.vowel) }.joinToString(""))
        text.setSpan(UnderlineSpan(), tapCount, tapCount + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (tapCount > 0) text.setSpan(ForegroundColorSpan(0xff8492a3.toInt()), 0, tapCount, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        promptLabel.text = text
        countLabel.text = "${tapCount + 1} / ${angleKeys.length} · ${angleKeys[tapCount]} 키 · 남은 ${angleKeys.length - tapCount}글자"
    }

    private fun lengthTarget() = syllable(consonant,
        SwipeCalibration.directions[(lengths.samples.size / 2) % SwipeCalibration.directions.size].vowel)

    private fun receiveStroke(key: String, angle: Double?, vowel: String?, distance: Float): Boolean {
        when (screen) {
            Screen.ANGLE_CHECK -> {
                val expected = angleKeys[tapCount].toString()
                if (key != expected || angle == null || !angle.isFinite()) {
                    countLabel.text = "${tapCount + 1} / ${angleKeys.length} · $expected 키에서 ${promptedDirection.arrow} 방향으로"
                    return true
                }
                val target = requireNotNull(syllable(key, promptedDirection.vowel)).single()
                measurements.add(SentenceStroke(target, key, vowel, listOf(angle), distance, promptedDirection = promptedDirection))
                if (++tapCount == angleKeys.length) {
                    result = true
                    navigate(Screen.TEXT)
                } else updateAnglePrompt()
            }
            Screen.LENGTH -> {
                if (lengths.complete) return true
                if (key != consonant || (!lengths.expectsTap && distance == 0f)) {
                    feedback.hint = "$consonant 키에서 제시된 글자를 입력하세요"
                } else {
                    val target = promptLabel.text
                    lengths.samples.add(distance)
                    store.edit().putString("length.$series", lengths.samples.joinToString(",")).apply()
                    if (lengths.complete) navigate(Screen.LENGTH) else {
                        feedback.hint = "목표 $target · 입력 ${syllable(key, vowel)} · ${distance.roundToInt()} dp"
                        updatePrompt()
                    }
                }
            }
            Screen.DIRECTION -> {
                if (key != consonant || angle == null) {
                    feedback.hint = "$consonant 키에서 ${promptLabel.text} 글자를 완성하세요"
                } else {
                    val target = calibration.target
                    calibration.record(angle)
                    store.edit().putString(series, calibration.samples.joinToString(",")).apply()
                    feedback.hint = "목표 ${syllable(key, target.vowel)} · 입력 ${syllable(key, vowel)} · ${degrees(angle)}"
                    if (calibration.complete) navigate(Screen.REPORT) else updatePrompt()
                }
            }
            Screen.COMPOUND -> {
                val task = vowelExercises[exercise % vowelExercises.size]
                if (key == task.key && vowel == task.vowel) {
                    exercise++
                    if (exercise == vowelExercises.size * 2) {
                        Toast.makeText(this, "복합 모음 두 바퀴를 마쳤습니다", Toast.LENGTH_SHORT).show()
                        navigate(Screen.START)
                    } else { feedback.hint = "${task.syllable} 입력 성공"; updatePrompt() }
                } else feedback.hint = "입력한 자모   $key ${vowel.orEmpty()}    ·    ${task.syllable} 다시 시도"
            }
            else -> return false
        }
        return true
    }

    private val angleLegend = "↑ ㅗ가 0°입니다. 실선은 현재 경계, 점선은 후보 경계입니다. 경계를 누르면 확대됩니다."

    private fun degrees(value: Double) = "${AngleAxis.bearing(value).roundToInt()}°"

    private fun differs(current: SwipeAngles, proposal: SwipeAngles) =
        current.directions.indices.any { abs(current.end(it) - proposal.end(it)) > .000001 }

    private fun applyAngleAction(key: String, proposed: SwipeAngles) {
        action("${hand.label} · ${if (key == "*") "공통" else key} 측정 각도 적용" + manualResetLabel(manualAngleKey(keyboardProfile,hand))) { saveAngles(key, proposed) }
    }

    private fun manualResetLabel(setting: String) = if (keyboardPreferences.contains(setting)) " · 수동 해제" else ""

    private fun saveAngles(key: String, proposed: SwipeAngles) {
        val prefs = keyboardPreferences
        val setting = "calibrated.${series(hand, key)}"
        val edit = prefs.edit().remove(manualAngleKey(keyboardProfile,hand))
        val boundaries = proposed.encodedEnds()
        edit.putString("$setting.previousManual", prefs.getString(manualAngleKey(keyboardProfile, hand), null))
        edit.putString("$setting.previous", prefs.getString(setting, null))
        edit.putString("$setting.applied", boundaries)
        if (hand != prefs.calibrationHand()) {
            edit.putString("$setting.previousHand", prefs.anglePreset().name)
            edit.putString("anglePreset", hand.name)
        } else edit.remove("$setting.previousHand")
        edit.putString(setting, boundaries).apply()
        render()
    }

    private fun undoAngleAction(key: String) {
        val prefs = keyboardPreferences
        val setting = "calibrated.${series(hand, key)}"
        if (!prefs.contains("$setting.applied") || prefs.getString(setting, null) != prefs.getString("$setting.applied", null)) return
        action("${if (key == "*") "공통" else key} 이전 각도로 되돌리기") {
            val edit = prefs.edit().putString(setting, prefs.getString("$setting.previous", null))
            prefs.getString("$setting.previousHand", null)?.let {
                if (prefs.anglePreset() == hand) edit.putString("anglePreset", it)
            }
            prefs.getString("$setting.previousManual", null)?.let { manual ->
                if (!prefs.contains(manualAngleKey(keyboardProfile, hand))) edit.putString(manualAngleKey(keyboardProfile, hand), manual)
            }
            edit.remove("$setting.applied").remove("$setting.previous").remove("$setting.previousHand").remove("$setting.previousManual").apply()
            render()
        }
    }

    private fun report() {
        val prefs = keyboardPreferences
        val current = prefs.keyAngles(keyboardProfile, consonant, hand)
        val model = calibration.densityModel(current)
        val proposed = model?.angles
        label("$consonant · ${hand.label} 각도 분포", 24f)
        action("테스트 초기화") { resetCurrent() }
        val switchHand = Spinner(this)
        val hands = listOf(AnglePreset.LEFT, AnglePreset.BOTH, AnglePreset.RIGHT)
        switchHand.contentDescription = "같은 자음의 손별 측정 비교"
        switchHand.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, hands.map {
            "${it.label}   ·   ${samplesFor(it, consonant).size}획"
        })
        switchHand.setSelection(hands.indexOf(hand))
        page.addView(switchHand)
        switchHand.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (switchHand.isAttachedToWindow && hand != hands[position]) {
                    selectHand(hands[position]); render()
                }
            }
        }
        if (proposed != null) {
            val checks = 8 * (SwipeCalibration.ROUNDS - SwipeCalibration.TRAIN)
            val before = calibration.checkScore(current)
            val after = calibration.checkScore(proposed)
            label("검증용 ${checks}획   현재 $before / $checks   ·   추천 $after / $checks", 17f)
            if (after > before && differs(current, proposed)) applyAngleAction(consonant, proposed)
        } else if (calibration.complete) label("방향 분포가 겹치거나 순서가 뒤바뀌어 경계를 추천하기 어렵습니다.", 15f)
        else action("측정 이어서 · ${calibration.samples.size} / ${SwipeCalibration.ROUNDS * 8}획") { navigate(Screen.DIRECTION) }
        if (calibration.samples.isEmpty()) label("이 손과 자음으로 측정한 획이 없습니다.", 15f)
        undoAngleAction(consonant)
        label("첫 긋기 각도 분포 · 아래 방향을 누르면 그 방향만 볼 수 있습니다.", 15f)
        val plot = CalibrationPlot(this, current, proposed, curves = model?.curves.orEmpty(), observations = calibration::observations)
        page.addView(plot, -1, dp(235))
        label(angleLegend, 14f)
        for ((i, d) in current.directions.withIndex()) {
            val n = calibration.observations(d).size
            val dist = calibration.distribution(d)
            val summary = if (dist == null) "평균 —" else "평균 ${degrees(dist.mean)}" +
                if (n > 1) "   σ ${dist.deviation.roundToInt()}°" else "   σ —"
            action("${d.label} ${d.arrow}   $summary   ·   ${n}획") {
                plot.highlight = if (plot.highlight == i) null else i
                plot.invalidate()
                (page.parent as ScrollView).smoothScrollTo(0, plot.top)
            }.contentDescription = "${d.arrow} 방향 강조 또는 전체 보기, $summary, ${n}획"
            label("시계 방향 끝 경계   현재 ${degrees(current.end(i))}   /   추천 ${proposed?.let { degrees(it.end(i)) } ?: "—"}", 14f)
        }
        if (prefs.contains("calibrated.$series")) action("$consonant 보정 해제") {
            prefs.edit().remove("calibrated.$series").apply(); render()
        }
        action("다른 자음 또는 손 선택") { navigate(Screen.START) }
    }

    private fun deleteEdgeExercise() {
        val step = editTaps.size
        val train = DeleteEdgeTrial.TRAIN
        label("지우기 경계 확인", 22f)
        if (step == DeleteEdgeTrial.TOTAL) {
            val mask = DeleteEdgeTrial.fit(editTaps.take(train))
            val score = DeleteEdgeTrial.verify(mask, editTaps.drop(train))
            label("새 입력으로 확인한 결과", 18f)
            label("삭제 시도 ${score.deleteCount}회 · 실패 ${score.deleteErrors}회 → 보정 후 ${score.deleteErrors - score.gains}회 (회복 ${score.gains}회)\n" +
                "ㅣ 시도 ${score.vowelCount}회 · 오삭제 ${score.vowelErrors}회 → 보정 후 ${score.vowelErrors + score.losses}회 (새 오삭제 ${score.losses}회)", 16f)
            if (score.accepted) {
                action("이 위치에만 지우기 보정 적용") {
                    val live = ContactBoard(this, keyboardProfile, hand, emptyList()).board
                    if (live.supportsDeleteCheck && live.deleteEdgePref == editScope &&
                        keyboardPreferences.calibrationHand() == hand && !live.usingDeleteEdge) {
                        keyboardPreferences.edit().putInt(live.deleteEdgePref, mask).apply()
                        finish()
                    } else Toast.makeText(this, "현재 자판 배치에서 다시 측정하세요.", Toast.LENGTH_SHORT).show()
                }
            } else label("현재 경계를 유지합니다. 새 입력에서 삭제가 개선되고 ㅣ 입력이 보호될 때 적용할 수 있습니다.", 15f)
            action("닫기") { finish() }
            return
        }

        val delete = step % 2 == 0
        val seed = if (delete) listOf("오늘 몇 시에 만나??", "내일도 열어요??", "지금 통화돼??")[step / 2 % 3]
            else listOf("메모 구분선 ", "제목 구분선 ", "일정 구분선 ")[step / 2 % 3]
        label(if (delete) "끝의 물음표 하나를 지워주세요" else "끝에 구분선 ㅣ를 하나 넣어주세요", 18f)
        countLabel = label("${if (step < train) "위치 측정" else "새 입력으로 검증"} · ${step + 1} / ${DeleteEdgeTrial.TOTAL}", 15f)
        observedCell = null
        observedKey = null
        firstOutput = null
        val input = practiceField(DRILL).apply {
            isSingleLine = true
            setText(seed)
            setSelection(length())
            doAfterTextChanged { value ->
                if (observedKey != null && firstOutput == null) {
                    val output = when (value.toString()) {
                        seed.dropLast(1) -> DeleteEdgeTrial.DELETE
                        seed + DeleteEdgeTrial.VOWEL -> DeleteEdgeTrial.VOWEL
                        else -> null
                    }
                    if (output == observedKey) firstOutput = output
                }
            }
            page.addView(this)
        }
        nextEdit = action(if (step + 1 == DeleteEdgeTrial.TOTAL) "결과 보기" else "다음 편집") {
            val cell = observedCell ?: return@action
            val output = firstOutput
            if (output == null) {
                Toast.makeText(this, "한 번 누른 결과를 확인할 수 없어 이번 편집을 다시 진행합니다.", Toast.LENGTH_SHORT).show()
            } else editTaps.add(DeleteEdgeTrial.Tap(delete, cell, output))
            render()
        }.apply { isEnabled = false }
        openKeyboard(input)
    }

    private fun resetSentenceTouches() {
        settledText = draft
        retainedPositions.clear()
        released = null
        downContacts.clear()
    }

    private fun render() {
        resetSentenceTouches()
        val statusEntry = intent.getBooleanExtra("showResult", false)
        if (guidedProfile != null && (guidedProfile != keyboardProfile || hand != keyboardPreferences.calibrationHand())) {
            Toast.makeText(this, "화면이나 입력 손이 바뀌어 보정을 종료했어요.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val root = guidedProfile != null || screen == Screen.TEXT && !fromMeasurementList && result == statusEntry
        handlePageBack(!root) {
            when {
                screen == Screen.DELETE_EDGE -> finish()
                screen == Screen.KEY_TAPS || screen == Screen.ANGLE_CHECK -> { result = true; navigate(Screen.TEXT) }
                fromMeasurementList || screen !in listOf(Screen.TEXT, Screen.START) -> navigate(Screen.START)
                else -> {
                    result = statusEntry
                    if (statusEntry) challenge = null
                    navigate(Screen.TEXT)
                }
            }
        }
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        setContentView(ScrollView(this).apply { addView(page) })
        when (screen) {
            Screen.START -> { startScreen(); return }
            Screen.REPORT -> { report(); return }
            Screen.LENGTH -> { if (lengths.complete) lengthResult() else guided(); return }
            Screen.DIRECTION, Screen.COMPOUND -> { guided(); return }
            Screen.ANGLE_CHECK -> {
                label("${hand.label} · ${promptedDirection.arrow} 방향 측정", 22f)
                promptLabel = label("", 34f)
                countLabel = label("", 16f)
                updateAnglePrompt()
                feedback = practiceField(DRILL).apply {
                    isSingleLine = true
                    hint = "밑줄 친 글자부터 같은 방향으로 이어 쓰세요"
                    page.addView(this)
                }
                action("결과로 돌아가기") { result = true; navigate(Screen.TEXT) }
                openKeyboard(feedback)
                return
            }
            Screen.DELETE_EDGE -> { deleteEdgeExercise(); return }
            Screen.KEY_TAPS -> {
                label("$tapTarget 키 타점 측정", 24f)
                countLabel = label("기록 ${tapCount}회", 16f)
                val input = practiceField(DRILL).apply {
                    hint = "실제 자판에서 $tapTarget 키를 평소처럼 누르세요"
                    page.addView(this)
                }
                action("측정 끝내고 결과 보기") { result = true; navigate(Screen.TEXT) }
                openKeyboard(input)
                return
            }
            Screen.TEXT -> Unit
        }
        if (result) {
            if (guidedProfile == null) sentenceReport() else guidedReport()
            return
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        page.addView(header)
        fun progressTitle(): String {
            val total = min(BATCH, passages.size - index / BATCH * BATCH)
            return when {
                challenge != null -> "키 경계 확인"
                guidedProfile != null -> "내 손에 맞추기   ·   ${index % BATCH + 1} / $total"
                else -> "문장 묶음 ${index / BATCH + 1}   ·   ${index % BATCH + 1} / $total"
            }
        }
        val progress = TextView(this).apply { text = progressTitle(); textSize = 22f }
        header.addView(progress, LinearLayout.LayoutParams(0, -2, 1f))
        if (guidedProfile != null) {
            label("${hand.label} · 평소처럼 입력하세요. 오타는 고쳐도 괜찮아요.", 15f)
        } else {
            val options = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                text = "옵션"
                contentDescription = "측정 옵션 · ${hand.label}"
                setOnClickListener { anchor ->
                    PopupMenu(this@PracticeActivity, anchor).apply {
                        menu.add("결과 보기").apply { isEnabled = handChosen }.setOnMenuItemClickListener { finishInput(anchor); render(); true }
                        menu.add("손 선택 · 다른 측정").setOnMenuItemClickListener { navigate(Screen.START); true }
                        menu.add("이 화면 문장 기록 초기화").apply { isEnabled = handChosen }.setOnMenuItemClickListener { resetCurrent(); true }
                    }.show()
                }
            }
            header.addView(options)
            val hands = RadioGroup(this).apply { orientation = LinearLayout.HORIZONTAL }
            sentenceStatus = label(if (handChosen) "${hand.label} · 첫 터치에서 적용 경계 확인" else "이 문장을 입력할 손을 선택하세요", 16f)
            for (h in listOf(AnglePreset.LEFT, AnglePreset.BOTH, AnglePreset.RIGHT)) {
                hands.addView(RadioButton(this).apply {
                    minimumHeight = dp(48)
                    text = h.label
                    isChecked = handChosen && hand == h
                    setOnClickListener { if (!handChosen || hand != h) { selectHand(h); render() } }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            page.addView(hands)
        }
        val promptView = label(promptText, 18f)
        if (!handChosen) return
        val input = practiceField(FIELD).apply {
            hint = "위 문장을 그대로 입력하세요"
            maxLines = 4
            setText(draft)
            setSelection(length())
            page.addView(this)
        }
        val mismatch = label("", 14f)
        fun lastInBatch() = (index + 1) % BATCH == 0 || index == passages.lastIndex
        fun nextTitle() = when {
            challenge != null -> "경계 확인 결과 보기"
            lastInBatch() -> "이번 묶음 결과 보기"
            else -> "다음 문장"
        }
        val next = Button(this).apply { text = nextTitle(); page.addView(this) }
        next.setOnClickListener {
            if (draft.isNotBlank()) {
                settleTouches(input)
                measurements.markRetained(retainedPositions.values.flatten())
                if (guidedProfile == null) updateAdaptive()
                if (challenge != null) {
                    finishInput(input)
                    challenge = null
                } else {
                    if (lastInBatch()) finishInput(input)
                    index = (index + 1) % passages.size
                    store.edit().putInt(progressKey, index).apply()
                }
                retryIndex = null
                draft = ""
                if (guidedProfile != null && !result) {
                    choosePassage()
                    resetSentenceTouches()
                    progress.text = progressTitle()
                    next.text = nextTitle()
                    input.setText("")
                    getSystemService(android.view.inputmethod.InputMethodManager::class.java).restartInput(input)
                } else render()
            }
        }
        fun compare() {
            val prompt = promptText
            val value = input.text
            val composing = android.view.inputmethod.BaseInputConnection.getComposingSpanStart(value)
            val end = android.view.inputmethod.BaseInputConnection.getComposingSpanEnd(value)
            val text = value.toString()
            val expected = if (composing in text.indices && end == composing + 1)
                SentenceStroke.targetAt(prompt, text, composing, composing) else null
            val visibleText = if (expected != null && SentenceStroke.canFinishSyllable(text[composing], expected))
                text.replaceRange(composing, end, expected.toString()) else text
            val diff = PassageAlignment.compare(prompt, visibleText)
            val reference = SpannableString(prompt)
            value.getSpans(0, value.length, TypoInk::class.java).forEach(value::removeSpan)
            val errors = diff?.typedErrors.orEmpty()
            for (i in errors) value.setSpan(TypoInk(getColor(R.color.settings_error)), i, i+1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            diff?.anchoredCursor?.takeIf { it in prompt.indices }?.let { cursor ->
                reference.setSpan(android.text.style.BackgroundColorSpan(getColor(R.color.settings_accent_soft)), cursor, cursor+1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                reference.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), cursor, cursor+1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val promptErrors = diff?.promptErrors.orEmpty()
            for (i in promptErrors) {
                reference.setSpan(UnderlineSpan(), i, i+1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            promptView.text = reference
            mismatch.text = when {
                diff == null -> "입력이 제시문보다 길어 비교를 잠시 멈췄습니다."
                errors.isNotEmpty() || promptErrors.isNotEmpty() ->
                    "빨간 글자는 다른 입력, 밑줄은 제시문과 어긋난 자리입니다. 그대로 이어 써도 됩니다."
                else -> ""
            }
            mismatch.visibility = if (mismatch.text.isEmpty()) View.GONE else View.VISIBLE
        }
        next.isEnabled = draft.isNotBlank()
        compare()
        input.doAfterTextChanged {
            draft = it.toString()
            next.isEnabled = draft.isNotBlank()
            compare()
        }
        openKeyboard(input)
    }

    private fun updateAdaptive() {
        val board = ContactBoard(this,keyboardProfile,hand, emptyList()).board
        val changes = adaptiveChanges(board)
        if (!changes.isEmpty) restoreValues(changes)
    }

    private fun adaptiveChanges(board: KeyLayout): Bundle {
        val prefs = keyboardPreferences
        val scope = "$keyboardProfile.$hand"
        val key = "adaptiveRules.${board.adaptiveScope}"
        val samples = measurements.contacts(1600).map(board.calibrationLayout::normalize)
        val changes = Bundle()
        for ((storage, coda) in listOf(key to false, "codaRules.${board.adaptiveScope}" to true)) {
            if (coda && !prefs.codaEnabled(scope)) continue
            if (!coda && (board.usingDensity || !prefs.getBoolean("adaptiveEnabled.$scope", true))) continue
            val selected = board.adaptive.evaluate(samples, board.layoutId, coda)
                .filter { it.checked }.map { it.rule.encode() }.toSet()
            if (selected != prefs.getStringSet(storage,emptySet())) changes.putStringArrayList(storage, ArrayList(selected.sorted()))
        }
        return changes
    }

    private fun adaptiveReport(board: KeyLayout, contacts: List<KeyContact>) {
        val scope = "$keyboardProfile.$hand"
        val enabledKey = "adaptiveEnabled.$scope"
        val enabled = keyboardPreferences.getBoolean(enabledKey,true)
        if (reportDetails) page.addView(Switch(this).apply {
            minimumHeight = dp(48)
            text = "문장 측정으로 익힌 일반 키 경계 사용 · ${hand.label}"
            isChecked = enabled
            setOnCheckedChangeListener { _, on ->
                keyboardPreferences.edit().putBoolean("codaEnabled.$scope", keyboardPreferences.codaEnabled(scope))
                    .putBoolean(enabledKey,on).apply()
                if (on) updateAdaptive()
                render()
            }
        })
        if (reportDetails) label("정밀 측정에서는 문장을 넘길 때, 기본 보정에서는 결과를 적용할 때 검증된 경계를 반영해요. 홑받침 전용 경계는 ‘고급 설정’에서 선택해요." +
            if (board.usingDensity) " 직접 적용한 타점 지도는 계속 사용합니다." else "", 14f)
        val pending = if (enabled) "검증 대기" else "꺼짐"
        val visible = board.layers.visible.joinToString(" · ") { "${it.donor}→${it.target}" }
        if (reportDetails && !board.usingDensity) label("자동 자판 배치   ${visible.ifEmpty { pending }}", 15f)
        val hitAreas = board.virtualBoundaries.joinToString(" · ") { rule ->
            val source = if (rule in board.layers.virtual) "자동" else "저장한 보정"
            "${rule.donor}→${rule.target} ${rule.percent}% ($source)"
        }
        if (!board.usingDensity && (reportDetails || hitAreas.isNotEmpty())) label("키별 입력 경계   ${hitAreas.ifEmpty { pending }}", 15f)
        val codaEvidence = board.adaptive.evaluate(contacts, board.layoutId, coda = true)
        val codaState = board.codaBoundaries.joinToString(" · ") { "${it.donor}→${it.target} ${it.percent}%" }
        if (reportDetails || codaState.isNotEmpty()) label("홑받침 탭 보정   ${codaState.ifEmpty { if (keyboardPreferences.codaEnabled(scope)) "검증 대기" else "꺼짐" }}", 15f)
        val codaTaps = contacts.filter { it.plainCodaTap && it.physical?.layout == board.layoutId }
        if (reportDetails) label("이번 배치의 홑받침 탭 ${codaTaps.size}회 · 목표 키 밖 ${codaTaps.count { it.physical?.key != it.intended }}회", 14f)
        val stats = pe.aioo.openmoa.stats.InputStatistics(this)
        val evidence = if (board.usingDensity) emptyList() else board.adaptive.evaluate(contacts,board.layoutId)
        val testedCoda = codaEvidence.firstOrNull { challengeEdge == "${board.adaptiveScope}/coda/${it.rule.donor}/${it.rule.target}" }
        if (challenge == null && testedCoda != null) {
            val state = if (testedCoda.rule in board.codaBoundaries) "적용 중" else "현재 설정 유지"
            label("방금 확인한 홑받침 ${testedCoda.rule.donor} · ${testedCoda.rule.target}   $state", 17f)
            label("홑받침 오타 ${testedCoda.recovered}회 회복 · 정타 ${testedCoda.lost}회 이동", 14f)
        }
        val tested = evidence.firstOrNull { challengeEdge == "${board.adaptiveScope}/${it.rule.encode()}" }
        if (challenge == null && tested != null) {
            val edge = tested.rule
            val outcome = when {
                !enabled -> "자동 보정 꺼짐"
                edge in board.layers.visible -> "보이는 자판 경계 보정"
                edge in board.layers.virtual -> "키별 입력 경계 보정"
                tested.checked && evidence.any { it.checked && it.rule.donor == edge.target && it.rule.target == edge.donor } ->
                    "양쪽 방향의 추천이 충돌해 기존 경계 유지"
                else -> "기존 경계 유지 · 다른 문장에서 추가 확인"
            }
            label("방금 확인한 ${edge.donor} · ${edge.target}   $outcome", 17f)
            label("누적 타점에 이 경계를 적용하면 오타 ${tested.recovered}회가 회복되고 정타 ${tested.lost}회가 이웃 키로 이동합니다.",14f)
        }
        val applied = evidence.filter { it.rule in board.layers.visible || it.rule in board.layers.virtual }
        if (reportDetails && applied.isNotEmpty()) label("경계별 단독 재생 · 잘못 누른 키 회복 ${applied.sumOf { it.recovered }}회 · 정타가 이웃 키로 이동 ${applied.sumOf { it.lost }}회",14f)
        fun near(e: pe.aioo.openmoa.stats.AdaptiveTouch.Evidence) = stats.signal(board.adaptiveScope,e.rule,"near") + e.unlabeled
        fun retries(e: pe.aioo.openmoa.stats.AdaptiveTouch.Evidence) = stats.signal(board.adaptiveScope,e.rule,"retry")
        fun rank(e: pe.aioo.openmoa.stats.AdaptiveTouch.Evidence) =
            near(e).coerceAtMost(100) * (e.neighbourShare ?: .1) + retries(e).coerceAtMost(12) * 3 + e.recovered + e.historicMisses
        val previous = store.getString("challenge.${board.adaptiveScope}",null)
        fun startChallenge(edgeId: String, phrase: String) {
            store.edit().putString("challenge.${board.adaptiveScope}",phrase).apply()
            challengeEdge = edgeId
            challenge = phrase
            draft = ""
            result = false
            retryIndex = null
            render()
        }
        if (!reportDetails) return
        val codaTrial = codaEvidence.filter { it.recovered > 0 && !it.checked }.sortedByDescending { it.recovered }
            .firstNotNullOfOrNull { e ->
                board.adaptive.challengeText(e.rule.donor, e.rule.target, passages, previous, coda = true)?.let { e to it }
            }
        if (codaTrial != null) {
            val (candidate, phrase) = codaTrial
            val rule = candidate.rule
            label("측정 문장에서 받침 ${rule.target}을 ${rule.donor} 쪽에 누른 타점 ${candidate.recovered}회 · 후보 범위 안의 ${rule.donor} 정타 ${candidate.lost}회", 14f)
            action("${rule.donor} · ${rule.target} 홑받침 확인 문장 (선택)") {
                startChallenge("${board.adaptiveScope}/coda/${rule.donor}/${rule.target}", phrase)
            }
        }
        val (best, phrase) = evidence.asSequence()
            .filter { !it.checked && (near(it) >= 3 || retries(it) > 0 || it.recovered + it.historicMisses > 0) }
            .sortedByDescending(::rank)
            .firstNotNullOfOrNull { candidate ->
                val rule = candidate.rule
                board.adaptive.challengeText(rule.donor,rule.target,passages,previous)?.let { candidate to it }
            } ?: return
        val edge = best.rule
        val estimate = best.neighbourShare?.let { " · 분포상 ${edge.target} 추정 ${(100*it).roundToInt()}%" + if (best.historicEstimate) " (이전 배치 추정)" else "" } ?: " · 분포 표본 부족"
        if (reportDetails) label("${edge.donor}와 ${edge.target} 사이 · 목표 미상 경계 입력 ${near(best)}회 · 삭제 후 이웃 키 재입력 ${retries(best)}회 · 문장 경계 오타 ${best.recovered + best.historicMisses}회$estimate",14f)
        action("${edge.donor} · ${edge.target} 경계 확인 문장 (선택)") {
            startChallenge("${board.adaptiveScope}/${edge.encode()}", phrase)
        }
    }

    private fun decisionMaps(board: ContactBoard, current: SwipeAngles, commonFit: SentenceCalibration.Fit?,
                             analysis: SentenceCalibration, data: List<SentenceStroke>) {
        val title = label("타점 지도 · 현재 경계", 20f)
        board.isClickable = true
        board.codaMode = codaMap
        board.heatmap = showHeatmap
        board.ordinary = showOrdinary
        val sources = RadioGroup(this).apply { orientation = LinearLayout.HORIZONTAL }
        page.addView(sources)
        page.addView(board, -1, LinearLayout.LayoutParams.WRAP_CONTENT)
        fun mapHint(): String {
            if (!showOrdinary) return "측정 타점 · 키를 눌러 판정 경계를 확인하세요."
            val n = board.ordinaryCount()
            if (n == 0L) return if (keyboardPreferences.getBoolean("statistics", false))
                "이 손과 배치로 다른 앱에서 입력하면 타점이 쌓입니다."
                else "평소 타점을 모으려면 설정의 ‘평소 입력 통계 수집’을 켜세요."
            return "평소 타점 ${n}회 · 키마다 가장 자주 누른 위치가 노란색입니다."
        }
        val probe = label(mapHint(), 14f)
        probe.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        val allKeys = action("전체 키 보기") {}.apply { visibility = View.GONE }
        val measureKey = action("이 키의 타점 측정") {
            tapTarget = board.selectedKey ?: return@action
            tapCount = 0
            result = false
            navigate(Screen.KEY_TAPS)
        }.apply { visibility = View.GONE }
        val switches = LinearLayout(this)
        page.addView(switches)
        val heatSwitch = Switch(this).apply {
            text = "터치 밀도 히트맵"
            minHeight = dp(48)
            isChecked = showHeatmap
            setOnCheckedChangeListener { _, on -> showHeatmap = on; board.heatmap = on }
        }
        switches.addView(heatSwitch)
        heatSwitch.visibility = if (showOrdinary) View.GONE else View.VISIBLE
        for ((ordinary, name) in listOf(false to "측정 문장", true to "평소 입력")) {
            sources.addView(RadioButton(this).apply {
                minimumHeight = dp(48)
                id = View.generateViewId()
                text = name
                isChecked = showOrdinary == ordinary
                setOnClickListener {
                    if (showOrdinary != ordinary) { showOrdinary = ordinary; render() }
                }
            })
        }
        if (board.board.codaBoundaries.isNotEmpty()) switches.addView(Switch(this).apply {
            minimumHeight = dp(48)
            text = "홑받침 경계"
            isChecked = codaMap
            setOnCheckedChangeListener { _, on -> codaMap = on; board.codaMode = on }
        })
        if (showOrdinary) ordinaryCorrection(board, title, data)
        else densityCorrection(board, data, title)
        val angleTitle = label("긋기 판정 · 공통", 20f)
        val plotHolder = FrameLayout(this)
        page.addView(plotHolder, -1, dp(232))
        val reading = label("", 14f)
        reading.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        val keySamples = data.groupBy { it.key }.mapValues { SentenceCalibration(it.value) }
        var selectedModel: Pair<String,SwipeAngles>? = null
        val applyLocal = action("") { selectedModel?.let { (key, candidate) -> saveAngles(key, candidate) } }
        directionActions(availableConsonants(board.board), keySamples)
        fun drawAngles(key: String?) {
            val angles = if (key == null) current else keyboardPreferences.keyAngles(keyboardProfile, key, hand)
            val samples = if (key == null) analysis else keySamples[key] ?: SentenceCalibration(emptyList())
            val fit = if (key == null) commonFit else samples.fit(angles, AngleDensity.LOCAL_MIN)
            val candidate = fit?.angles?.takeIf { differs(angles,it) }
            selectedModel = if (key != null && candidate != null && fit.recommend) key to candidate else null
            applyLocal.visibility = if (selectedModel != null) View.VISIBLE else View.GONE
            applyLocal.text = "$key 키 측정 각도 적용" + manualResetLabel(manualAngleKey(keyboardProfile, hand))
            angleTitle.text = "측정 문장 긋기 판정 · ${key ?: "공통"}"
            reading.text = angleLegend
            if (key != null) reading.append(if (fit == null) "\n이웃 방향의 위치별 표본이 부족하거나 분포를 구분하기 어렵습니다."
                else "\n$key 키에서 계산한 경계 ${fit.model.fitted.size}개 · 검증 ${fit.before} → ${fit.after} / ${fit.checked}")
            val plot = CalibrationPlot(this, angles, candidate, curves = fit?.model?.curves.orEmpty(), observations = samples::anglesFor)
            plot.isClickable = true
            plot.contentDescription = "${key ?: "공통"} 긋기 방향 판정"
            val overviewCaption = reading.text
            plot.onOverview = { reading.text = overviewCaption }
            plot.onProbe = { a, bearing ->
                val d = angles.classify(a).first
                fun fmt(v: Double) = String.format(java.util.Locale.KOREA, "%.1f°", AngleAxis.near(v, bearing))
                val values = samples.anglesFor(d)
                val mean = SwipeCalibration.distributionOf(values)?.let { "평균 ${fmt(it.mean)} · ${values.size}회" } ?: "측정 없음"
                reading.text = "${fmt(a)} → ${d.arrow} ${d.vowel.take(1)}   ·   ${fmt(angles.end((d.ordinal + 7) % 8))}~${fmt(angles.end(d.ordinal))}   ·   $mean\n${plot.binReading(a,bearing)}"
                val positions = keySamples.mapNotNull { (letter, sample) ->
                    val valuesAtKey = sample.anglesFor(d)
                    val stat = SwipeCalibration.distributionOf(valuesAtKey)
                    if (valuesAtKey.size < AngleDensity.LOCAL_MIN || stat == null) null else {
                        val offset = SwipeAngles.wrap(stat.mean - d.ordinal*45 + 180) - 180
                        offset to "$letter ${fmt(stat.mean)}(${valuesAtKey.size}회)"
                    }
                }.sortedBy { it.first }
                if (positions.size >= 2) reading.append("\n${d.arrow} 키별 평균 양끝 · ${positions.first().second} ~ ${positions.last().second}")
            }
            plotHolder.removeAllViews()
            plotHolder.addView(plot)
        }
        drawAngles(null)
        allKeys.setOnClickListener {
            board.clearSelection()
            probe.text = mapHint()
            allKeys.visibility = View.GONE
            measureKey.visibility = View.GONE
            drawAngles(null)
        }
        board.contentDescription = "터치 판정 경계. 키를 누르면 일반 입력과 홑받침 판정을 확인합니다."
        board.onProbe = { down, coda ->
            val key = board.selectedKey
            measureKey.visibility = if (key in board.board.adaptive.boxes && key !in board.board.densityCells) View.VISIBLE else View.GONE
            allKeys.visibility = if (key != null) View.VISIBLE else View.GONE
            probe.text = if (key == null) mapHint() else buildString {
                append("표시된 키 $key · 일반 입력 $down")
                if (down?.singleOrNull() in consonants) append(" · 홑받침 탭 $coda")
                if (showOrdinary) {
                    val n = pe.aioo.openmoa.stats.InputStatistics.TOUCH_GRID
                    val actual = pe.aioo.openmoa.stats.InputStatistics(this@PracticeActivity).touchBins(board.board.touchMapScope, key)
                    val visibleKey = board.board.keys.first { it.defaultLabel == key }
                    val measured = LongArray(n*n)
                    for (c in board.contacts) {
                        val p = c.physical?.takeIf { it.layout == board.board.layoutId } ?: continue
                        val rect = board.board.adaptive.boxes[p.key] ?: continue
                        val x = (rect.l + rect.width*p.x - visibleKey.left)/visibleKey.width
                        val y = (rect.t + rect.height*p.y - visibleKey.top)/visibleKey.height
                        if (x >= 0 && x < 1 && y >= 0 && y < 1) measured[(y*n).toInt()*n+(x*n).toInt()]++
                    }
                    append("\n평소 ${actual.sum()}타 · 같은 위치의 측정 ${measured.sum()}타")
                    if (actual.sum() > 0 && measured.sum() > 0) {
                        fun center(bins: LongArray, horizontal: Boolean) = bins.indices.sumOf { i ->
                            bins[i] * ((if (horizontal) i % n else i / n) + .5) / n
                        } / bins.sum()
                        val dx = ((center(actual,true)-center(measured,true))*100).roundToInt()
                        val dy = ((center(actual,false)-center(measured,false))*100).roundToInt()
                        append("\n평소 중심 이동 · ${if (dx >= 0) "오른쪽" else "왼쪽"} ${abs(dx)}% · ${if (dy >= 0) "아래" else "위"} ${abs(dy)}%")
                    }
                    return@buildString
                }
                val samples = board.selectedContacts()
                val known = samples.count { it.intended != null }
                append("\n타점 ${samples.size}회 · 목표 확인 ${known}회")
                val misses = samples.filter { it.intended != null && it.key != it.intended }
                if (known > 0) append(" · 다른 키로 판정 ${misses.size}회")
                if (misses.isNotEmpty()) append(misses.groupingBy { it.key }.eachCount().entries
                    .sortedByDescending { it.value }.joinToString(", ", " (", ")") { "${it.key ?: "키 밖"} ${it.value}회" })
                fun rules(name: String, edges: List<ContactBoundary>) {
                    for (edge in edges.filter { it.donor == key || it.target == key }) {
                        append("\n$name · ${edge.donor}→${edge.target} ${edge.percent}%")
                    }
                }
                val layout = board.board
                if (key !in layout.densityCells) {
                    append(if (layout.activeDensity?.includesFunctions == true && key in layout.adaptive.boxes)
                        "\n특수키와 이웃 키의 타점으로 계산한 경계" else "\n현재 키 배치의 사각형으로 판정")
                    return@buildString
                }
                if (layout.usingDensity) {
                    append("\n32×32 밀도 경계")
                    rules("홑받침 경계", layout.codaBoundaries)
                    return@buildString
                }
                val before = length
                rules("배치 이동", layout.layers.visible)
                rules("입력 경계", layout.virtualBoundaries)
                rules("홑받침 경계", layout.codaBoundaries)
                if (before == length) append("\n이 키에 적용된 개별 경계 없음")
            }
            drawAngles(key?.takeIf { it.singleOrNull() in consonants })
        }
    }

    private fun ordinaryCorrection(preview: ContactBoard, title: TextView, strokes: List<SentenceStroke>) {
        val board = preview.board
        val prefs = keyboardPreferences
        val pref = board.ordinaryPref
        val active = board.ordinaryMap
        val stats = pe.aioo.openmoa.stats.InputStatistics(this)
        val views = board.keys.filter { it.defaultLabel in board.adaptive.boxes && it.visibility == View.VISIBLE }.toList()
        val boxes = views.associate { it.defaultLabel to pe.aioo.openmoa.stats.KeyBox(it.left, it.top, it.right, it.bottom) }
        val bins = boxes.keys.associateWith { stats.touchBins(board.touchMapScope, it) }
        val total = bins.values.sumOf { it.sum() }
        title.text = if (active == null) "평소 타점 · 현재 판정 경계" else "평소 타점 · 저장한 개인 경계"
        if (active != null) action("평소 입력 모델 해제 · 기존 판정 복원") {
            prefs.edit().remove(pref).remove("$pref.previous").apply()
            render()
        }
        val previous = prefs.getString("$pref.previous", null)
        if (previous != null && active != null) action("직전 평소 입력 모델로 돌아가기") {
            prefs.edit().putString(pref, previous).remove("$pref.previous").apply()
            render()
        }
        if (total > 0) {
            val host = page
            val info = label("평소 타점 ${total}회로 후보 계산 중…", 14f)
            val compare = action("평소 입력 모델 미리보기") {}.apply { isEnabled = false }
            val apply = action("${hand.label} · 이 타점 모델 적용") {}.apply { visibility = View.GONE }
            val cells = board.densityCells
            // Replay in the same visible coordinate frame as the live dispatcher.
            data class Probe(val key: String, val x: Float, val y: Float, val current: String, val intended: String, val donor: String, val codaTarget: String?)
            val probes = preview.contacts.mapNotNull { c ->
                val p = c.physical?.takeIf { it.layout == board.layoutId } ?: return@mapNotNull null
                val intended = c.intended?.takeIf { it in boxes } ?: return@mapNotNull null
                if (intended in cells && c.role != TouchRole.ONSET && !(c.role == TouchRole.SIMPLE_CODA && c.plainCodaTap)) return@mapNotNull null
                val rect = board.adaptive.boxes[p.key] ?: return@mapNotNull null
                val x = rect.l + p.x * rect.width
                val y = rect.t + p.y * rect.height
                val entry = boxes.entries.firstOrNull { (_, b) -> x >= b.l && x < b.r && y >= b.t && y < b.b } ?: return@mapNotNull null
                val current = board.resolvedKey(x,y)?.defaultLabel ?: return@mapNotNull null
                val owner = if (c.role == TouchRole.SIMPLE_CODA) board.codaCandidate(current,x,y) ?: current else current
                Probe(entry.key,(x-entry.value.l)/entry.value.width,(y-entry.value.t)/entry.value.height,owner,intended, p.key,
                    if (c.role == TouchRole.SIMPLE_CODA && c.plainCodaTap) board.adaptive.codaTarget(p, board.codaBoundaries) else null)
            }
            Thread {
                val model = DensityMap.fromOrdinary(cells, boxes, bins)
                val score = pe.aioo.openmoa.stats.TrialCount()
                if (model != null) for (p in probes) model.keyAt(p.key,p.x,p.y)?.let { key ->
                    val output = if (key == p.donor) p.codaTarget ?: key else key
                    score.record(p.current,output,p.intended)
                }
                runOnUiThread {
                    if (page !== host || isFinishing || isDestroyed) return@runOnUiThread
                    if (model == null) { info.text = "현재 배치에는 후보를 만들 수 없습니다."; compare.visibility = View.GONE; return@runOnUiThread }
                    info.text = "학습 · 평소 타점 ${total}회 (의도 미확인)\n" + if (score.checked == 0)
                        "비교할 목표 확인 타점이 없습니다." else "측정 타점 ${score.checked}회 재판정 · 회복 ${score.gained} · 새 오타 ${score.lost}"
                    val encoded = model.encode()
                    if (encoded == active?.encode()) {
                        compare.visibility = View.GONE
                        info.append("\n이 후보가 이미 저장되어 있습니다.")
                        return@runOnUiThread
                    }
                    var showing = false
                    compare.isEnabled = true
                    compare.setOnClickListener {
                        showing = !showing
                        preview.preview(if (showing) model else null, showing)
                        title.text = if (showing) "평소 타점 · 후보 미리보기" else "평소 타점 · 현재 판정 경계"
                        compare.text = if (showing) "현재 경계와 비교" else "평소 입력 모델 미리보기"
                        apply.visibility = if (showing) View.VISIBLE else View.GONE
                    }
                    apply.setOnClickListener {
                        val edit = prefs.edit().putString("$pref.previous", active?.encode()).putString(pref, encoded)
                        if (prefs.calibrationHand() != hand) edit.putString("anglePreset",hand.name)
                        edit.apply()
                        render()
                    }
                }
            }.start()
        }
        val keys = boxes.keys.filter { it in board.densityCells }
        fun distribution(angle: Boolean) {
            val real = LongArray(if (angle) pe.aioo.openmoa.stats.InputStatistics.ANGLE_BINS else pe.aioo.openmoa.stats.InputStatistics.LENGTH_BINS)
            for (key in keys) stats.gestureBins(board.touchMapScope,key,angle).forEachIndexed { i, n -> real[i] += n }
            val measured = LongArray(real.size)
            for (stroke in strokes.filter { it.key in keys }) {
                val bin = if (angle) stroke.angles.firstOrNull()?.takeIf { it.isFinite() }?.let(pe.aioo.openmoa.stats.InputStatistics::angleBin)
                    else stroke.distance.takeIf { it.isFinite() && it >= 0 }?.let(pe.aioo.openmoa.stats.InputStatistics::lengthBin)
                if (bin != null) measured[bin]++
            }
            label(if (angle) "첫 긋기 방향" else "터치 시작점에서 최대 거리", 17f)
            val a = measured.sum()
            val b = real.sum()
            val gap = if (minOf(a, b) >= real.size) {
                val distance = real.indices.sumOf { abs(real[it].toDouble()/b - measured[it].toDouble()/a) } / 2
                " · 분포 차이 ${(100*distance).roundToInt()}% (같으면 0%)"
            } else " · 비교 표본 부족"
            if (angle) {
                val sampleGroups = Array(SwipeDirection.entries.size) { LongArray(real.size) }
                val everydayGroups = Array(SwipeDirection.entries.size) { LongArray(real.size) }
                for (key in keys) {
                    val limits = prefs.keyAngles(keyboardProfile, key, hand)
                    for ((bin, count) in stats.gestureBins(board.touchMapScope, key, true).withIndex()) {
                        val group = limits.classify(bin * pe.aioo.openmoa.view.AngleHistogram.STEP.toDouble()).first
                        everydayGroups[group.ordinal][bin] += count
                    }
                    for (stroke in strokes.filter { it.key == key }) {
                        val raw = stroke.angles.firstOrNull()?.takeIf { it.isFinite() } ?: continue
                        val bin = pe.aioo.openmoa.stats.InputStatistics.angleBin(raw)
                        val group = limits.classify(bin * pe.aioo.openmoa.view.AngleHistogram.STEP.toDouble()).first
                        sampleGroups[group.ordinal][bin]++
                    }
                }
                label("실선 평소 ${b}회 · 점선 측정 ${a}회$gap", 14f)
                label("색은 현재 키 경계로 나눈 방향이며, 각 곡선의 면적은 같습니다. 평소 입력의 의도는 알 수 없습니다.", 13f)
                if (a+b > 0) page.addView(pe.aioo.openmoa.view.OrdinaryAnglePlot(this, sampleGroups, everydayGroups).apply {
                    contentDescription = SwipeDirection.entries.joinToString(" · ") {
                        "${it.arrow} 평소 ${everydayGroups[it.ordinal].sum()}회, 측정 ${sampleGroups[it.ordinal].sum()}회"
                    }
                }, -1, dp(180))
                return
            }
            label("파랑 측정 ${a}회 · 민트 평소 ${b}회$gap", 14f)
            if (a+b > 0) page.addView(pe.aioo.openmoa.view.InputDistributionPlot(this,measured,real),
                -1,dp(72))
            if (a+b > 0) page.addView(LinearLayout(this).apply {
                for ((text, align) in listOf("0 dp" to Gravity.LEFT, "${(real.size - 1) * 2} dp 이상" to Gravity.RIGHT)) {
                    addView(TextView(this@PracticeActivity).apply {
                        this.text = text
                        textSize = 13f
                        gravity = align
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                }
            })
        }
        distribution(true)
        distribution(false)
        label("모음을 지운 뒤 다시 그은 입력", 17f)
        for (vowel in pe.aioo.openmoa.stats.InputStatistics.observedVowels) {
            val other = pe.aioo.openmoa.stats.InputStatistics.observedVowels.single { it != vowel }
            val produced = keys.sumOf { stats.vowelEvidence(board.touchMapScope,it,vowel,"recognized") }
            val retried = keys.sumOf { stats.vowelEvidence(board.touchMapScope,it,vowel,"retyped") }
            val ieung = stats.vowelEvidence(board.touchMapScope,"ㅇ",vowel,"retyped")
            label("$vowel 판정 ${produced}회 · 삭제 후 $other 재입력 ${retried}회 (ㅇ 키 ${ieung}회)", 14f)
        }
    }

    private fun densityCorrection(preview: ContactBoard, strokes: List<SentenceStroke>, title: TextView) {
        val board = preview.board
        val pref = board.densityPref
        val prefs = keyboardPreferences
        val host = page
        if (board.ordinaryMap != null) label("실제 입력에는 평소 입력 모델이 적용되어 있습니다.", 15f)
        if (board.densityMap != null && board.ordinaryMap == null) {
            title.text = if (hand == prefs.calibrationHand()) "타점 지도 · 실제 입력에 적용 중" else "타점 지도 · ${hand.label} 저장됨"
            action("문장 타점 지도 해제") {
                prefs.edit().remove(pref).apply()
                render()
            }
        }
        if (preview.contacts.none { it.physical?.layout == board.layoutId }) {
            label("문장을 입력하거나 지도에서 특수키를 눌러 타점을 측정할 수 있습니다.",14f)
            return
        }
        val button = action("측정 타점으로 경계 계산") {}
        val info = label("",14f).apply { visibility = View.GONE }
        val handLabel = if (hand == prefs.calibrationHand()) hand.label else "${hand.label}으로 전환"
        val apply = action("$handLabel · 새 경계 적용") {}.apply { visibility = View.GONE }
        val boxes = board.adaptive.boxes
        val aliases = board.keys.associate { it.contentDescription?.toString() to it.defaultLabel }
            .filterKeys { it != null }.mapKeys { it.key!! } + boxes.keys.associateWith { it }
        val cells = board.densityCells
        val layout = board.layoutId
        val adaptive = board.adaptive
        val codaRules = board.codaBoundaries
        button.setOnClickListener {
            button.isEnabled = false
            button.text = "밀도 지도 계산 중…"
            Thread {
                val codas = strokes.mapNotNull { s -> s.appliedCoda?.let { c -> s.contactIndex?.let { it to c } } }.toMap()
                val trial = DensityMap.replay(cells, layout, preview.contacts, codas, boxes, aliases) { point -> adaptive.codaTarget(point, codaRules) }
                runOnUiThread {
                    if (page !== host || isDestroyed || isFinishing) return@runOnUiThread
                    info.visibility = View.VISIBLE
                    if (trial == null) {
                        button.visibility = View.GONE
                        info.text = "문장을 하나 더 입력하거나, 지도에서 특수키를 골라 타점을 측정하세요."
                        return@runOnUiThread
                    }
                    fun counts(name: String, c: pe.aioo.openmoa.stats.TrialCount) =
                        "$name ${c.checked}회 · 회복 ${c.gained} · 새 오타 ${c.lost}"
                    val checked = trial.onset.checked + trial.coda.checked + trial.functions.checked
                    val gained = trial.onset.gained + trial.coda.gained + trial.functions.gained
                    val lost = trial.onset.lost + trial.coda.lost + trial.functions.lost
                    info.text = if (checked == 0) "지정 키 측정으로 계산 · 문장 검증 전" else "별도 문장 ${checked}타 재판정 · 오타 ${gained}개 회복 · 새 오타 ${lost}개"
                    if (reportDetails) info.append("\n" + counts("초성",trial.onset) + "\n" + counts("홑받침",trial.coda) + "\n" + counts("특수키",trial.functions))
                    var showing = false
                    button.isEnabled = true
                    button.text = "측정 경계 미리보기"
                    button.setOnClickListener {
                        showing = !showing
                        preview.preview(if (showing) trial.map else null)
                        title.text = if (showing) "타점 지도 · 미리보기 (미적용)" else "타점 지도 · 현재 경계"
                        button.text = if (showing) "현재 경계 보기" else "측정 경계 미리보기"
                    }
                    if (board.ordinaryMap == null && board.densityMap?.encode() == trial.map.encode()) {
                        button.visibility = View.GONE
                        info.append("\n계산한 지도가 이미 적용되어 있습니다.")
                        return@runOnUiThread
                    }
                    apply.visibility = View.VISIBLE
                    if (board.ordinaryMap != null) info.append("\n적용하면 평소 입력 지도와 직전 사본을 문장 타점 지도로 교체합니다.")
                    apply.setOnClickListener {
                        val edit = prefs.edit()
                        if (prefs.calibrationHand() != hand) edit.putString("anglePreset",hand.name)
                        edit.remove(board.ordinaryPref).remove("${board.ordinaryPref}.previous").putString(pref, trial.map.encode()).apply()
                        render()
                    }
                }
            }.start()
        }
        button.performClick()
    }

    private val comparisonText get() = passages[index].split(' ').take(5).joinToString(" ")

    private fun comparisonInput(button: String, submit: (Int) -> Unit) {
        val prompt = comparisonText
        label(prompt, 19f)
        val input = EditText(this).apply {
            hint = "고치지 말고 끝까지 입력하세요"
            maxLines = 3
            imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            getInputExtras(true).apply {
                putString(SettingsActivity.TRIAL_PROFILE, keyboardProfile)
                putString(SettingsActivity.TRIAL_LANGUAGE, "ko")
            }
            page.addView(this)
        }
        val next = action(button) {
            val score = PassageAlignment.compare(prompt, input.text.toString())
            if (score == null) input.error = "제시문보다 너무 길어요."
            else submit(score.fullDistance)
        }
        next.isEnabled = false
        input.doAfterTextChanged { next.isEnabled = !it.isNullOrBlank() }
        if (beforeTrial != null) openKeyboard(input)
    }

    private fun guidedReport() {
        val previous = beforeTrial
        val applied = appliedTrial
        if (previous != null && applied != null) {
            label("보정 후 확인", 24f)
            if (afterErrors < 0) {
                label("추천을 적용했어요. 같은 문장을 다시 입력해 주세요.", 16f)
                comparisonInput("오류율 비교하기") {
                    afterErrors = it
                    currentFocus?.windowInsetsController?.hide(WindowInsets.Type.ime())
                    render()
                }
            } else {
                val length = comparisonText.length
                fun rate(errors: Int) = "%.1f%%".format(java.util.Locale.KOREA, 100.0 * errors / length)
                label("글자 오류율  ${rate(beforeErrors)} → ${rate(afterErrors)}", 20f)
                label("공백 포함 ${length}자 기준 · 바뀌거나 빠지거나 추가된 글자 ${beforeErrors}개 → ${afterErrors}개", 15f)
                label(when {
                    afterErrors > beforeErrors -> "이번 입력은 오류가 늘었어요. 이전 설정으로 복원을 권해요."
                    afterErrors == beforeErrors -> "이번 입력은 오류 수가 같아요."
                    else -> "이번 입력은 오류가 줄었어요."
                }, 16f)
                action("이대로 사용하기") { finish() }
            }
            label("이 화면을 나가면 적용한 값을 유지해요.", 14f)
            action("이전 설정으로 복원") {
                val current = snapshot(applied.keySet())
                if (applied.keySet().all { current.get(it) == applied.get(it) }) {
                    restoreValues(previous)
                    Toast.makeText(this, "적용 전 설정으로 돌아갔어요.", Toast.LENGTH_SHORT).show()
                    finish()
                } else Toast.makeText(this, "다른 곳에서 설정이 바뀌어 복원할 수 없어요.", Toast.LENGTH_LONG).show()
            }
            return
        }
        val review = SentenceReview(this, keyboardProfile, hand, measurements.read(), measurements.contacts())
        review.prepareAngleTrial()
        label("측정 결과", 24f)
        label("${hand.label} · ${if (keyboardProfile == "wide") "펼친 화면" else "커버"} · 누적 타점 ${review.contacts.size}개", 16f)
        val changes = adaptiveChanges(review.board.board)
        if (!changes.isEmpty) {
            label("검증 결과에 맞춰 키 경계를 갱신해요.", 17f)
        } else {
            review.boundary?.let {
                label("${it.target} 키의 인식 범위를 ${it.donor} 쪽으로 넓혀요.", 17f)
                changes.putString(review.touchKey, it.encode())
            }
            review.grid?.let {
                label("누르는 위치에 맞춰 자판 전체의 판정 범위를 옮겨요.", 17f)
                changes.putString(review.gridKey, "${it.x},${it.y}")
            }
        }
        if (review.angle != null && !review.recommendAngle) {
            label("긋기 각도는 검증을 통과하지 않아 유지해요.", 15f)
        }
        if (review.recommendAngle) review.angle?.let {
            val manual = manualAngleKey(keyboardProfile, hand)
            label("모음 긋기 각도 조정" + manualResetLabel(manual), 17f)
            changes.putString(manual, null)
            changes.putString(review.angleKey, it.encodedEnds())
            if (review.paired.isNotEmpty()) {
                label("후속 모음 ${review.paired.size}회 비교 · 바로잡은 오타 ${review.recoveredVowels}회 · 새 오타 ${review.lostVowels}회", 15f)
            } else label("더 측정하면 새 각도로 오타가 줄어드는지 비교할 수 있어요.", 15f)
        }
        review.proposedLength?.let {
            val manual = manualLengthKey(keyboardProfile, hand)
            label("긋기 길이  ${review.currentLength} → ${it}dp" + manualResetLabel(manual), 17f)
            changes.putString(manual, null)
            changes.putInt(review.lengthKey, it)
        }
        review.proposedReturn?.let {
            label("되돌림 길이  ${review.currentReturn} → ${it}dp", 17f)
            changes.putInt(review.returnLengthKey, it)
        }
        if (review.proposedLength != null || review.proposedReturn != null) {
            if (!keyboardPreferences.lengthEnabled(review.scope)) label("적용하면 길이 보정이 다시 켜져요.", 15f)
            changes.putString("lengthEnabled.${review.scope}", null)
        }
        if (changes.isEmpty) {
            label("지금은 추천할 변경이 없어요. 문장을 더 입력하면 다시 확인할 수 있어요.", 17f)
        } else {
            label("보정 전 확인", 20f)
            label("지금과 적용 후에 같은 문장을 한 번씩 입력해 전체 보정 효과를 비교해요.", 16f)
            comparisonInput("보정 적용하기") { errors ->
                beforeErrors = errors
                beforeTrial = snapshot(changes.keySet())
                restoreValues(changes)
                appliedTrial = changes
                render()
            }
        }
        action("문장 더 입력하기") { choosePassage(); result = false; render() }
        action("자세한 분석 보기") {
            startActivity(Intent(this, PracticeActivity::class.java).putExtra("showResult", true)
                .putExtra("reviewHand", hand.name).putExtra("ordinarySource", false))
        }
        action("기존 설정 유지") { finish() }
    }

    private fun sentenceCorrections(data: List<SentenceStroke>, rawContacts: List<KeyContact>) {
        SentenceReview(this, keyboardProfile, hand, data, rawContacts).renderCorrections()
    }

    private fun SentenceReview.prepareAngleTrial() {
        val ends = angle?.takeIf { angleFit?.recommend == true }?.encodedEnds()
        if (!frozen && (ends != null || trial.shadowEnds != null)) {
            trial.setAngleTrial(baseline, ends, trainingCount, excluded)
            pe.aioo.openmoa.stats.InputStatistics(this@PracticeActivity).resetAngleComparison(scope)
        }
    }

    private fun SentenceReview.renderCorrections() {
        prepareAngleTrial()
        if (recommendationCount == 0) label("추천할 변경이 없어요. 측정 문장을 더 입력하면 다시 확인할 수 있어요.", 15f)
        val rule = savedBoundary ?: boundary
        val shift = savedGrid ?: grid
        label("지금 입력에 쓰는 값 · ${prefs.calibrationHand().label}", 19f)
        if (!active) label("아래는 ${hand.label} 측정값입니다. 이 손으로 전환하면 해당 보정을 사용합니다.", 14f)
        fun status(stored: Boolean, proposed: Boolean, available: Boolean = true): String {
            val state = when {
                stored && !available -> "저장됨 · 현재 배치에서 미적용"
                stored && !active -> "저장됨 · 이 손은 미사용"
                stored -> "적용 중"
                proposed -> "적용 전"
                active -> "기본값"
                else -> "미적용"
            }
            return if (proposed && stored) "$state · 새 추천 있음" else state
        }
        val touchState = status(hasTouch, boundary != null || grid != null,
            board.board.boundaryAdjusted || board.board.codaBoundaries.isNotEmpty())
        val appliedEdge = board.board.virtualBoundaries.singleOrNull()
        val touch = when {
            board.board.ordinaryMap != null -> "평소 입력 모델"
            board.board.usingDensity -> if (board.board.activeDensity?.includesFunctions == true) "자음·특수키" else "자음 밀도 지도"
            appliedEdge != null -> "${appliedEdge.donor}→${appliedEdge.target} ${appliedEdge.percent}%"
            savedGrid != null -> "격자"
            board.board.codaBoundaries.isNotEmpty() -> "홑받침"
            hasAutomatic -> "자동 경계"
            else -> ""
        }
        label(listOfNotNull("키 경계   $touchState", touch.takeIf { it.isNotEmpty() },
            "지우기 경계".takeIf { board.board.usingDeleteEdge }).joinToString(" · "), 18f)
        val angleOverride = prefs.contains(manualAngleKey(keyboardProfile,hand))
        val lengthOverride = prefs.contains(manualLengthKey(keyboardProfile,hand))
        val manualAngles = active && prefs.anglePreset() == AnglePreset.CUSTOM && !prefs.contains(angleKey)
        val angleStatus = if (angleOverride) (if (active) "수동 적용 중" else "수동 설정 저장됨") else if (manualAngles && keyAngles.isEmpty())
            "직접 설정 적용 중" + if (angle != null) " · 문장 추천 있음" else ""
            else status(prefs.contains(angleKey) || keyAngles.isNotEmpty(), angle != null)
        label("긋기 각도   $angleStatus", 18f)
        if (angleFit?.checked == 0) label("측정 각도 계산됨 · 검증 전", 14f)
        else if (angleFit != null) label("검증 ${angleFit.checked}구간 · 현재 ${angleFit.before}개 → 후보 ${angleFit.after}개 일치" +
            if (angleFit.recommend && angleFit.before == angleFit.after) " · 경계 여유 +${angleFit.marginGain.roundToInt()}°" else "", 14f)
        if (paired.isNotEmpty()) {
            val effect = when {
                recoveredVowels > lostVowels -> "후보에서 오타 감소"
                recoveredVowels < lostVowels -> "현재 각도에서 오타가 더 적음"
                else -> "오타 수 동일"
            }
            label("후속 문장 모음 ${paired.size}회 · $effect\n회복 ${recoveredVowels}회 · 새 오타 ${lostVowels}회", 14f)
        } else if (angle != null) label("후보 비교 중 · 다음 측정 문장부터 최종 모음을 비교합니다.", 14f)
        if (angle != null && recommendAngle) applyAngleAction("*", angle)
        if (angle != null && !recommendAngle) label("방향별 검증이 부족하거나 정타를 유지하며 개선되지 않아 현재 각도를 유지해요.", 15f)
        undoAngleAction("*")
        if (reportDetails && angle != null && data.size > trainingCount) action("최신 측정으로 후보 다시 만들기") {
            trial.setAngleTrial(null, null, -1, emptySet())
            pe.aioo.openmoa.stats.InputStatistics(this@PracticeActivity).resetAngleComparison(scope)
            render()
        }
        if (prefs.contains(angleKey)) action("공통 각도 보정 해제") {
            prefs.edit().remove(angleKey).remove("$angleKey.applied").remove("$angleKey.previous").remove("$angleKey.previousHand").apply()
            render()
        }
        label("공통 긋기 길이 · ${currentLength} dp · " + (if (!prefs.lengthEnabled(scope)) "길이 보정 꺼짐" else if (lengthOverride) "수동" else if (prefs.contains(lengthKey)) "측정값" else "기본 설정") +
            (proposedLength?.let { " → 추천 ${it} dp" } ?: " 유지"), 15f)
        label("되돌림 길이 · ${currentReturn} dp" + proposedReturn?.let { " → 추천 ${it} dp" }.orEmpty() +
            "\n그대로 떼기 ${analysis.drifts.size}회 · 되짚기 ${analysis.deliberateReturns.size}회", 15f)
        if (reportDetails) {
            val misses = data.filter { it.sameKey && it.vowel != null && !it.matches }
                .groupingBy { "${it.intendedVowel} → ${it.vowel}" }.eachCount().entries.sortedByDescending { it.value }
            if (misses.isNotEmpty()) label("문장 모음 오인식 · " + misses.joinToString(" · ") { "${it.key} ${it.value}회" }, 14f)
        }
        action(if (reportDetails) "타점 지도 닫기" else "타점 지도 보기") {
            reportDetails = !reportDetails
            render()
        }
        if (reportDetails) decisionMaps(board, current, angleFit, analysis, data)
        if (reportDetails || boundary != null || grid != null) label(when {
            board.board.usingDensity -> "저장한 타점 지도"
            shift != null -> "격자 이동 · 키 한 칸 기준 가로 ${shift.x}% · 세로 ${shift.y}%"
            rule != null -> "${rule.donor} 쪽으로 ${rule.target} 키의 터치 판정 범위를 ${rule.percent}% 확장" +
                (recovered?.let { " · 검증 오타 ${it.recovered}회 회복" } ?: local?.let { " · 검증 타점 ${it.checked}회, 경계 여유 +${it.marginGain}%" } ?: "")
            hasAutomatic -> "문장에서 검증한 경계를 사용합니다."
            known == 0 -> "목표와 연결된 터치를 모으는 중입니다."
            else -> "목표 키 밖 ${missed}회 / ${known}회 · ${gridAssessment?.reason.orEmpty()}"
        }, 14f)
        if (reportDetails) {
            val collecting = prefs.getBoolean("statistics", false)
            label("평소 입력 통계 · " + if (collecting) "켜짐" else "꺼짐", 17f)
            val counts = pe.aioo.openmoa.stats.InputStatistics(this@PracticeActivity).codaCounts(board.board.touchMapScope)
            if (counts.isNotEmpty()) {
                label("평소 홑받침 · 조합 ${counts["formed"].orEmpty().values.sum()}회 · 확정 ${counts["resolved"].orEmpty().values.sum()}회", 15f)
                val changes = counts["retyped"].orEmpty().entries.sortedByDescending { it.value }.take(5)
                if (changes.isNotEmpty()) label("삭제 후 재입력 · " + changes.joinToString(" · ") { "${it.key} ${it.value}회" }, 14f)
            }
            val (compared, changed) = pe.aioo.openmoa.stats.InputStatistics(this@PracticeActivity).angleComparison(scope)
            if (angle != null && (compared > 0 || collecting)) label("평소 긋기 · 이 후보로 ${compared}회 비교 · 후보 모음이 다른 입력 ${changed}회", 14f)
            label("일반 앱에서도 적용한 키 경계로 판정합니다. 통계를 켜면 자음 경계 터치와 삭제 후 재입력 횟수를 집계합니다. 측정 문장과 평소 입력에서 각각 후보 지도를 볼 수 있습니다.", 14f)
        }
        if (reportDetails || challengeEdge != null) adaptiveReport(board.board,contacts)
        if (reportDetails) action("확률 타점 판정 비교") {
            val applied = data.mapNotNull { s -> s.contactIndex?.let { id -> s.appliedCoda?.let { id to it } } }.toMap()
            val trial = board.board.adaptive.spatialTrial(contacts, board.board.layoutId, applied)
            val message = if (trial.onset.checked + trial.coda.checked == 0) {
                "같은 배치에서 서로 다른 문장을 입력하면 두 번째 문장부터 비교합니다."
            } else buildString {
                append("이전 문장의 타점으로 새 문장을 다시 판정했습니다. 실제 자판은 기존 보정을 사용합니다.")
                for ((name, count) in listOf("초성" to trial.onset, "홑받침 탭" to trial.coda)) {
                    append("\n\n$name ${count.checked}회\n")
                    append("기존 오타 ${count.originalErrors}회 · 살린 오타 ${count.gained}회 · 새 오타 ${count.lost}회")
                }
                for ((key, count) in trial.codaByTarget.entries.sortedByDescending { it.value.originalErrors }) {
                    append("\n받침 $key · 비교 ${count.checked}회 · 기존 오타 ${count.originalErrors}회 · 회복 ${count.gained}회 · 새 오타 ${count.lost}회")
                }
            }
            AlertDialog.Builder(this@PracticeActivity).setTitle("확률 타점 판정 비교").setMessage(message)
                .setPositiveButton("닫기", null).show()
        }
        if (!angleOverride && keyAngles.isNotEmpty()) label("개별 각도 설정 우선 · ${keyAngles.joinToString(" ")}", 14f)
        if (reportDetails) label("받침 탭 ${analysis.taps.size}회, 모음 긋기 ${analysis.swipes.size}회", 14f)
        if (prefs.lengthEnabled(scope) && !lengthOverride && keyLengths.isNotEmpty()) label("개별 길이 설정 우선 · ${keyLengths.joinToString(" ")}", 14f)
        if (proposedLength != null || proposedReturn != null || boundary != null || grid != null) {
            val names = listOfNotNull(proposedLength?.let { "긋기 길이" }, proposedReturn?.let { "되돌림 길이" }, boundary?.let { "터치 경계" }, grid?.let { "격자" })
            action("${hand.label}에 적용 · ${names.joinToString(" · ")}" + if (proposedLength != null) manualResetLabel(manualLengthKey(keyboardProfile,hand)) else "") {
                val edit = prefs.edit()
                if (!active) edit.putString("anglePreset", hand.name)
                proposedLength?.let { edit.remove("lengthEnabled.$scope").remove(manualLengthKey(keyboardProfile,hand)).putInt(lengthKey, it) }
                proposedReturn?.let { edit.remove("lengthEnabled.$scope").putInt(returnLengthKey, it) }
                grid?.let { edit.putString(gridKey, "${it.x},${it.y}") }
                boundary?.let { edit.putString(touchKey, it.encode()) }
                edit.apply()
                Toast.makeText(this@PracticeActivity, "${hand.label} · ${names.joinToString("·")} 보정을 적용했습니다.", Toast.LENGTH_SHORT).show()
                render()
            }
        }
        if (!active && (hasTouch || prefs.contains(angleKey) || prefs.contains(lengthKey) || keyAngles.isNotEmpty() || keyLengths.isNotEmpty()))
            action("${hand.label} 보정으로 전환") { prefs.edit().putString("anglePreset", hand.name).apply(); render() }
        val sentenceKeys = listOf(angleKey, lengthKey, returnLengthKey, touchKey, gridKey, board.board.densityPref)
        val sentenceRules = (prefs.getBoolean("adaptiveEnabled.$scope", true) &&
            !prefs.getStringSet("adaptiveRules.${board.board.adaptiveScope}", emptySet()).isNullOrEmpty()) ||
            (prefs.codaEnabled(scope) && !prefs.getStringSet("codaRules.${board.board.adaptiveScope}", emptySet()).isNullOrEmpty())
        if (sentenceKeys.any(prefs::contains) || sentenceRules) {
            label("공통 문장 보정을 해제해도 측정 기록은 남아요.", 14f)
            action("적용한 공통 보정 해제…") {
                confirmReset("이 손의 문장 측정으로 적용한 공통 각도·길이·격자·타점 지도와 경계를 해제합니다. 지우기 보정은 검증한 지도에서 사용할 수 있습니다.", "보정 해제") {
                    val edit = prefs.edit()
                    sentenceKeys.forEach(edit::remove)
                    if (sentenceRules) edit.putBoolean("adaptiveEnabled.$scope",false).putBoolean("codaEnabled.$scope",false)
                    edit.apply()
                    render()
                }
            }
        }
        if (reportDetails) {
            val editing = contacts.count { it.editKey }
            val historicSpaces = contacts.count { it.spaceKey && it.intended == null }
            val other = contacts.size - known - editing - historicSpaces
            label("목표 키 안 ${known - missed} · 밖 $missed · 지우기 $editing · 목표 미확인 공백 $historicSpaces · 기타 미확인 $other", 14f)
            val retained = contacts.count { it.retained }
            if (retained > 0) label("문장을 넘길 때 남아 있던 입력과 연결된 타점 ${retained}회 · 보정 후에도 원래 키 안에 들어오는지 확인합니다.", 14f)
            label("긋기 길이 · 탭과 모음 획", 18f)
            page.addView(ReachPlot(this@PracticeActivity, analysis.taps, analysis.swipes, currentLength, proposedLength), -1, dp(68))
        }

    }

    @Deprecated("Platform activity result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != EXPORT_MEASUREMENT) return
        val profile = exportProfile ?: return
        val selected = exportHand ?: return
        exportProfile = null
        exportHand = null
        val uri = data?.data?.takeIf { resultCode == RESULT_OK } ?: return
        val records = SentenceMeasurements(store, "$profile.$selected")
        val board = ContactBoard(this, profile, selected, emptyList()).board
        val snapshot = pe.aioo.openmoa.stats.MeasurementExport(profile, selected, board)
        Thread {
            val message = try {
                val stream = contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException()
                stream.bufferedWriter(Charsets.UTF_8).use { it.write(snapshot.withSamples(records).toString()) }
                "측정 데이터를 저장했습니다."
            } catch (e: Exception) {
                "측정 파일을 저장하지 못했습니다. 저장 위치를 확인하세요."
            }
            runOnUiThread { Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show() }
        }.start()
    }

    private fun sentenceReport() {
        val data = measurements.read()
        val contacts = measurements.contacts()
        label(if (intent.getBooleanExtra("showResult", false)) "보정" else "문장 입력 측정 결과", 25f)
        val display = if (keyboardProfile == "wide") "펼친 화면" else "커버 · 일반 화면"
        label("$display · ${hand.label} · 입력 동작 ${data.size}회", 17f)
        if (reportDetails) action("측정 데이터 내보내기(JSON)") {
            exportProfile = keyboardProfile
            exportHand = hand
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, "hanhoek-${keyboardProfile}-${hand.name}.json"),
                EXPORT_MEASUREMENT)
        }
        sentenceCorrections(data, contacts)
        action("측정 문장 더 입력 (선택)") {
            challengeEdge = null
            if (challenge != null) {
                challenge = null
                draft = ""
            }
            result = false
            navigate(Screen.TEXT)
        }
        if (data.isEmpty() && contacts.isEmpty()) {
            label("한획 키보드로 제시문을 입력하면 실제 각도가 여기에 쌓입니다.", 16f)
            return
        }
        if (!reportDetails) return
        label("지우기 ${measurements.deletes}회 · 같은 목표 재입력 ${data.count { it.retried }}회", 15f)
        action(if (keyDetails) "키별 분석 접기" else "키별 터치와 각도 자세히 보기") { keyDetails = !keyDetails; render() }
        if (!keyDetails) return
        val keys = (data.map { it.key } + contacts.mapNotNull { it.key } + contacts.mapNotNull { it.intended }).distinct().sorted()
        if (keys.isEmpty()) { label("키 밖에서 시작한 터치만 있습니다.", 15f); return }

        val key = reportKey?.takeIf { it in keys } ?: contacts.firstOrNull { it.intended != null && it.key != it.intended }?.intended ?: keys.first()
        val selector = Spinner(this)
        selector.contentDescription = "분석할 키"
        val byKey = data.groupBy { it.key }
        selector.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            keys.map { "$it 키" })
        selector.setSelection(keys.indexOf(key))
        page.addView(selector)
        selector.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (selector.isAttachedToWindow && keys[pos] != key) { reportKey = keys[pos]; render() }
            }
        }
        if (key.singleOrNull() in consonants) {
            val source = if (keyboardPreferences.contains(manualAngleKey(keyboardProfile,hand))) "수동 설정" else if (keyboardPreferences.contains("calibrated.${series(hand,key)}")) "키별 보정" else "공통 설정"
            label("$key · ${hand.label} · 각도 $source · 길이 ${keyDistanceDp(keyboardProfile,key,hand).roundToInt()} dp", 15f)
        }
        val actual = contacts.count { it.key == key }
        val misses = contacts.filter { it.intended == key && it.key != key }
        label("터치 시작 위치", 20f)
        if (actual > 0 || misses.isNotEmpty()) {
            page.addView(KeyContactPlot(this, key, contacts), -1, dp(142))
            label("점  키 안 ${actual}회     ×  목표 키 밖 ${misses.size}회", 15f)
            for ((hit, touches) in misses.groupBy { it.key }) {
                label("목표 $key → 실제 ${hit ?: "키 사이 여백"}   ${touches.size}회", 15f)
            }
        } else label("이 키에 저장된 터치 좌표가 없습니다.", 15f)
        val strokes = byKey[key].orEmpty()
        if (strokes.isEmpty()) return
        val segments = mutableMapOf<SwipeDirection, MutableList<Double>>()
        val unknown = mutableListOf<Double>()
        for (stroke in strokes) for ((direction, angle) in stroke.segmentTargets().zip(stroke.angles)) {
            if (direction == null) unknown.add(angle) else segments.getOrPut(direction) { mutableListOf() }.add(angle)
        }
        val current = keyboardPreferences.keyAngles(keyboardProfile, key, hand)
        val localFit = SentenceCalibration(strokes).fit(current, AngleDensity.LOCAL_MIN)
        val proposed = localFit?.angles
        label("전체 긋기 각도", 20f)
        val matched = segments.values.sumOf { it.size }
        label("목표 방향 연결 ${matched}구간 · 미확정 ${unknown.size}구간", 15f)
        page.addView(CalibrationPlot(this, current, proposed, localFit?.model?.curves.orEmpty()) { segments[it].orEmpty() }, -1, dp(200))
        label(angleLegend, 14f)
        if (localFit != null && proposed != null) {
            val before = localFit.before
            val after = localFit.after
            val checks = localFit.checked
            label("검증용 ${checks}획 · 현재 $before / $checks · 추천 $after / $checks", 16f)
            if (localFit.recommend && differs(current, proposed)) applyAngleAction(key, proposed)
        } else label("방향별 분포가 충분히 쌓이면 현재 경계와 추천 경계를 비교합니다.", 15f)
        undoAngleAction(key)
        action(if (details) "세부 기록 접기" else "방향별 수치와 입력 기록") { details = !details; render() }
        if (!details) return
        label("경계 실선은 현재 설정이고 점선은 추천 설정입니다.", 14f)
        for (direction in SwipeDirection.values()) {
            val values = segments[direction].orEmpty()
            val dist = SwipeCalibration.distributionOf(values)
            val mean = dist?.let { degrees(it.mean) } ?: "—"
            val spread = dist?.takeIf { values.size > 1 }?.let { "${it.deviation.roundToInt()}°" } ?: "—"
            label("${direction.label} ${direction.arrow}   평균 $mean   ·   편차 $spread   ·   ${values.size}회", 15f)
        }
        label("목표 모음별 판정", 20f)
        for ((vowel, attempts) in strokes.groupBy { it.intendedVowel }) {
            if (vowel == null) label("목표 미확정 · ${attempts.size}회", 15f)
            else label("$vowel · 자음과 모음 일치 ${attempts.count { it.matches }} / ${attempts.size}회", 15f)
        }
        label("최근 입력 · 판정 구간 순서", 20f)
        for (stroke in strokes.takeLast(12).asReversed()) {
            val path = stroke.angles.joinToString(" → ") { degrees(it) }.ifEmpty { "탭" }
            val typed = syllable(stroke.key, stroke.vowel)
            label("목표 ${stroke.target ?: "미확정"} · 입력 $typed${if (stroke.retried) " · 재입력" else ""}\n$path   ·   ${stroke.distance.roundToInt()} dp", 15f)
        }
        action("${hand.label} · 이 화면의 문장 기록 초기화") { resetCurrent() }
    }

    private class TypoInk(color: Int) : ForegroundColorSpan(color)

    private fun finishInput(view: View) {
        result = true
        view.windowInsetsController?.hide(WindowInsets.Type.ime())
    }
}
