package pe.aioo.openmoa

import pe.aioo.openmoa.hangul.SentenceCalibration
import pe.aioo.openmoa.stats.spatialTrial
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
import pe.aioo.openmoa.view.CalibrationPlot
import pe.aioo.openmoa.hangul.LengthCalibration
import pe.aioo.openmoa.hangul.syllable
import pe.aioo.openmoa.hangul.SwipeCalibration
import pe.aioo.openmoa.hangul.vowelExercises
import pe.aioo.openmoa.hangul.SwipeDirection
import pe.aioo.openmoa.hangul.SwipeAngles
import pe.aioo.openmoa.hangul.SentenceReceiver
import pe.aioo.openmoa.hangul.SentenceStroke
import pe.aioo.openmoa.stats.SentenceMeasurements
import kotlin.math.*

class PracticeActivity : KeyboardSettingsScreen() {
    companion object {
        const val FIELD = "pe.aioo.openmoa.practice"
        const val DRILL = "pe.aioo.openmoa.guided"
        internal var measuringHand: (() -> AnglePreset)? = null
        internal var stroke: ((String, Double?, String?, Float) -> Boolean)? = null
        internal var sample: SentenceReceiver? = null
        internal var contact: ((KeyLayout, Float, Float) -> Unit)? = null
        internal var deleted: (() -> Unit)? = null
        internal val passages = pe.aioo.openmoa.hangul.measurementPassages
        private const val EXPORT_MEASUREMENT = 23
        private const val BATCH = 3
    }

    private enum class Screen { START, DIRECTION, REPORT, LENGTH, COMPOUND, TEXT }
    private val consonants = "ㅃㅉㄸㄲㅆㅂㅈㄷㄱㅅㅁㄴㅇㄹㅎㅋㅌㅊㅍ".toSet()
    private var screen = Screen.TEXT
    private var handChosen = false
    private lateinit var hand: AnglePreset
    private var consonant = "ㅇ"
    private var exercise = 0
    private val store by lazy { getSharedPreferences("practice_samples", MODE_PRIVATE) }
    private fun series(hand: AnglePreset, key: String) = "$keyboardProfile.$hand.$key"
    private val series get() = series(hand, consonant)
    private var calibration = SwipeCalibration()
    private var lengths = LengthCalibration()
    private lateinit var promptLabel: TextView
    private lateinit var countLabel: TextView
    private lateinit var feedback: EditText
    private lateinit var progress: ProgressBar
    private val progressKey get() = "sentence.$keyboardProfile.$hand.next"
    private var index = 0
    private var challenge: String? = null
    private var challengeEdge: String? = null
    private val promptText get() = challenge ?: passages[index]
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
        hand = state?.getString("hand")?.let(AnglePreset::valueOf) ?: keyboardPreferences.calibrationHand()
        challenge = state?.getString("challenge")
        challengeEdge = state?.getString("challengeEdge")
        exportProfile = state?.getString("exportProfile")
        exportHand = state?.getString("exportHand")?.let(AnglePreset::valueOf)
        reportDetails = state?.getBoolean("reportDetails") ?: false
        codaMap = state?.getBoolean("codaMap") ?: false
        showHeatmap = state?.getBoolean("showHeatmap") ?: true
        handDrafts = state?.getBundle("handDrafts") ?: Bundle()
        handChosen = state?.getBoolean("handChosen") ?: false
        consonant = state?.getString("key") ?: "ㅇ"
        screen = state?.getString("screen")?.let(Screen::valueOf) ?: Screen.TEXT
        exercise = state?.getInt("exercise") ?: 0
        loadSamples()
        if (screen == Screen.DIRECTION && calibration.complete) screen = Screen.REPORT
        index = state?.getInt("index") ?: store.getInt(progressKey, 0).coerceIn(passages.indices)
        result = state?.getBoolean("result") ?: intent.getBooleanExtra("showResult", false)
        if (result) handChosen = true
        draft = state?.getString("draft").orEmpty()
        render()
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
        // Function keys (especially delete) can be deliberate while a syllable is expected.
        val consonantHit = hit?.defaultLabel?.singleOrNull()?.let(consonants::contains) == true
        val space = keys.firstOrNull { it.id == R.id.spaceKey }
        val characterKey = hit == null || consonantHit || (hit?.id == R.id.spaceKey && hit.assignmentLabel("tap") == null)
        val coda = if (consonantHit) SentenceStroke.pendingCoda(promptText, input.text, input.selectionStart, input.selectionEnd) else null
        val expected = if (characterKey) {
            val start = input.selectionStart
            val end = input.selectionEnd
            SentenceStroke.touchTarget(promptText, input.text, start, end) ?: if (start == end && start in 0..input.length()) {
                val cursor = pe.aioo.openmoa.hangul.PassageAlignment.compare(promptText, input.text.take(start).toString())?.anchoredCursor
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
        val keyName = hit?.let { if (consonantHit) it.defaultLabel
            else it.contentDescription?.toString()?.ifBlank { it.defaultLabel } ?: it.defaultLabel }
        val id = measurements.add(KeyContact(keyName, hit?.let { (x-it.left)/it.width }, hit?.let { (y-it.top)/it.height },
            expected, intended?.let { (x-it.left)/it.width }, intended?.let { (y-it.top)/it.height }, board.boundaryAdjusted, physical = board.physical(x,y, (if (challenge == null) index else passages.indexOfFirst { promptText in it }).toString()), role = role))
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

    private fun measureSentence(key: String, angles: List<Double>, vowel: String?, distance: Float, appliedCoda: String?) {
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
        val stroke = SentenceStroke(target, key, vowel, angles, distance, retry, contactIndex = touch?.second, expectedCoda = coda, appliedCoda = appliedCoda)
        if (coda != null && touch != null && vowel == null && angles.isEmpty()) measurements.confirmCodaTap(touch.second, coda)
        val expectedTap = when {
            coda != null -> true
            stroke.sameKey -> false
            else -> null
        }
        if (target != null || expectedTap != null || angles.isNotEmpty()) measurements.add(stroke.copy(expectedTap = expectedTap))
    }

    override fun onPause() { measuringHand = null; stroke = null; sample = null; contact = null; deleted = null; super.onPause() }
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("challenge", challenge)
        out.putString("challengeEdge", challengeEdge)
        out.putString("exportProfile", exportProfile)
        out.putString("exportHand", exportHand?.name)
        out.putBoolean("reportDetails", reportDetails)
        out.putBoolean("codaMap", codaMap)
        out.putBoolean("showHeatmap", showHeatmap)
        out.putBundle("handDrafts", handDrafts)
        out.putBoolean("handChosen", handChosen)
        out.putString("hand", hand.name)
        out.putString("key", consonant)
        out.putString("screen", screen.name)
        out.putInt("exercise", exercise)
        out.putInt("index", index)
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
        screen = next
        render()
    }


    private fun practiceField(tag: String) = EditText(this).apply {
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
                isSelected = active
                minWidth = 0
                isAllCaps = false
                setPadding(0, 0, 0, 0)
                setTextColor(if (active) 0xff141b28.toInt() else 0xffd4deec.toInt())
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(if (active) 0xffa9c6ff.toInt() else 0xff282f39.toInt())
                }
                setOnClickListener { select() }
            }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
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
        label("자음 하나씩 측정", 19f)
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
        if (!calibration.complete) action(if (size == 0) "글자로 각도 측정" else "각도 측정 이어서") { navigate(Screen.DIRECTION) }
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
                Screen.TEXT -> { measurements.clear(); resetText() }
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
            if (proposed != current || hand != prefs.calibrationHand()) action("${hand.label} 선택 및 $consonant 추천 길이 적용") {
                val edit = prefs.edit().putInt("distance.$series", proposed)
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

    private fun lengthTarget() = syllable(consonant,
        SwipeCalibration.directions[(lengths.samples.size / 2) % SwipeCalibration.directions.size].vowel)

    private fun receiveStroke(key: String, angle: Double?, vowel: String?, distance: Float): Boolean {
        when (screen) {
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

    private fun degrees(value: Double) = "${SwipeAngles.wrap(value).roundToInt() % 360}°"

    private fun applyAngleAction(key: String, proposed: SwipeAngles) {
        val prefs = keyboardPreferences
        val setting = "calibrated.${series(hand, key)}"
        action("${hand.label} 선택 및 $key 추천 각도 적용") {
            val edit = prefs.edit()
            val boundaries = proposed.directions.indices.joinToString(",") { proposed.end(it).toString() }
            edit.putString("$setting.previous", prefs.getString(setting, null))
            edit.putString("$setting.applied", boundaries)
            if (hand != prefs.calibrationHand()) {
                edit.putString("$setting.previousHand", prefs.anglePreset().name)
                edit.putString("anglePreset", hand.name)
            } else edit.remove("$setting.previousHand")
            edit.putString(setting, boundaries).apply()
            render()
        }
    }

    private fun undoAngleAction(key: String) {
        val prefs = keyboardPreferences
        val setting = "calibrated.${series(hand, key)}"
        if (!prefs.contains("$setting.applied") || prefs.getString(setting, null) != prefs.getString("$setting.applied", null)) return
        action("$key 이전 각도로 되돌리기") {
            val edit = prefs.edit().putString(setting, prefs.getString("$setting.previous", null))
            prefs.getString("$setting.previousHand", null)?.let {
                if (prefs.anglePreset() == hand) edit.putString("anglePreset", it)
            }
            edit.remove("$setting.applied").remove("$setting.previous").remove("$setting.previousHand").apply()
            render()
        }
    }

    private fun report() {
        val prefs = keyboardPreferences
        val current = prefs.keyAngles(keyboardProfile, consonant, hand)
        val proposed = calibration.recommendation()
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
            if (after > before) applyAngleAction(consonant, proposed)
            else label("검증 결과 현재 설정을 유지해도 좋습니다.", 15f)
        } else if (calibration.complete) label("방향 분포가 겹치거나 순서가 뒤바뀌어 경계를 추천하기 어렵습니다.", 15f)
        else action("측정 이어서 · ${calibration.samples.size} / ${SwipeCalibration.ROUNDS * 8}획") { navigate(Screen.DIRECTION) }
        if (calibration.samples.isEmpty()) label("이 손과 자음으로 측정한 획이 없습니다.", 15f)
        undoAngleAction(consonant)
        label("흰 실선은 현재 경계, 초록 점선은 추천 경계입니다. 점은 한 획의 첫 판정 각도, 같은 색 선은 평균, 부채꼴은 ±1 표준편차입니다. 아래 방향을 누르면 따로 볼 수 있습니다.", 15f)
        val plot = CalibrationPlot(this, current, proposed, observations = calibration::observations)
        page.addView(plot, -1, dp(235))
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

    private fun render() {
        settledText = draft
        retainedPositions.clear()
        released = null
        downContacts.clear()
        handlePageBack(screen != Screen.START) { navigate(Screen.START) }
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(16))
        }
        setContentView(ScrollView(this).apply { addView(page) })
        when (screen) {
            Screen.START -> { startScreen(); return }
            Screen.REPORT -> { report(); return }
            Screen.LENGTH -> { if (lengths.complete) lengthResult() else guided(); return }
            Screen.DIRECTION, Screen.COMPOUND -> { guided(); return }
            Screen.TEXT -> Unit
        }
        if (result) { sentenceReport(); return }
        val prompt = promptText
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        page.addView(header)
        header.addView(TextView(this).apply {
            text = if (challenge != null) "키 경계 확인" else "문장 묶음 ${index / BATCH + 1}   ·   ${index % BATCH + 1} / $BATCH"
            textSize = 22f
        }, LinearLayout.LayoutParams(0, -2, 1f))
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
        label(if (handChosen) "측정 중 · ${hand.label}" else "이 문장을 입력할 손을 선택하세요", 16f)
        for (h in listOf(AnglePreset.LEFT, AnglePreset.BOTH, AnglePreset.RIGHT)) {
            hands.addView(RadioButton(this).apply {
                text = h.label
                isChecked = handChosen && hand == h
                setOnClickListener { if (!handChosen || hand != h) { selectHand(h); render() } }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        page.addView(hands)
        val promptView = label(prompt, 18f)
        if (!handChosen) return
        val input = practiceField(FIELD).apply {
            hint = "위 문장을 그대로 입력하세요"
            maxLines = 4
            setText(draft)
            setSelection(length())
            page.addView(this)
        }
        val mismatch = label("", 14f)
        val lastInBatch = (index + 1) % BATCH == 0 || index == passages.lastIndex
        val next = action(if (challenge != null) "경계 확인 결과 보기" else if (lastInBatch) "이번 묶음 결과 보기" else "다음 문장") {
            if (draft.isNotBlank()) {
                settleTouches(input)
                measurements.markRetained(retainedPositions.values.flatten())
                updateAdaptive()
                if (challenge != null) {
                    finishInput(input)
                    challenge = null
                } else {
                    if (lastInBatch) finishInput(input)
                    index = (index + 1) % passages.size
                    store.edit().putInt(progressKey, index).apply()
                }
                retryIndex = null
                draft = ""
                render()
            }
        }
        fun compare() {
            val value = input.text
            val composing = android.view.inputmethod.BaseInputConnection.getComposingSpanStart(value)
            val end = android.view.inputmethod.BaseInputConnection.getComposingSpanEnd(value)
            val text = value.toString()
            val expected = if (composing in text.indices && end == composing + 1)
                SentenceStroke.targetAt(prompt, text, composing, composing) else null
            val visibleText = if (expected != null && SentenceStroke.canFinishSyllable(text[composing], expected))
                text.replaceRange(composing, end, expected.toString()) else text
            val diff = pe.aioo.openmoa.hangul.PassageAlignment.compare(prompt, visibleText)
            val reference = SpannableString(prompt)
            value.getSpans(0, value.length, TypoInk::class.java).forEach(value::removeSpan)
            val errors = diff?.typedErrors.orEmpty()
            for (i in errors) value.setSpan(TypoInk(), i, i+1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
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
        val prefs = keyboardPreferences
        if (!prefs.getBoolean("adaptiveEnabled.$keyboardProfile.$hand",true)) return
        val key = "adaptiveRules.${board.adaptiveScope}"
        val samples = measurements.contacts(1600)
        val edit = prefs.edit()
        for ((storage, coda) in listOf(key to false, "codaRules.${board.adaptiveScope}" to true)) {
            val selected = board.adaptive.evaluate(samples, board.layoutId, coda)
                .filter { it.checked }.map { it.rule.encode() }.toSet()
            if (selected != prefs.getStringSet(storage,emptySet())) edit.putStringSet(storage,selected)
        }
        edit.apply()
    }

    private fun adaptiveReport(board: KeyLayout, contacts: List<KeyContact>) {
        val enabledKey = "adaptiveEnabled.$keyboardProfile.$hand"
        val enabled = keyboardPreferences.getBoolean(enabledKey,true)
        if (reportDetails) page.addView(Switch(this).apply {
            text = "문장마다 타점 보정 갱신 · ${hand.label}"
            isChecked = enabled
            setOnCheckedChangeListener { _, on ->
                keyboardPreferences.edit().putBoolean(enabledKey,on).apply()
                if (on) updateAdaptive()
                render()
            }
        })
        val pending = if (enabled) "검증 대기" else "꺼짐"
        val visible = board.layers.visible.joinToString(" · ") { "${it.donor}→${it.target}" }
        if (reportDetails) label("자동 자판 배치   ${visible.ifEmpty { pending }}", 15f)
        val hitAreas = board.virtualBoundaries.joinToString(" · ") { rule ->
            val source = if (rule in board.layers.virtual) "자동" else "저장한 보정"
            "${rule.donor}→${rule.target} ${rule.percent}% ($source)"
        }
        if (reportDetails || hitAreas.isNotEmpty()) label("키별 입력 경계   ${hitAreas.ifEmpty { pending }}", 15f)
        val codaEvidence = board.adaptive.evaluate(contacts, board.layoutId, coda = true)
        val codaState = board.codaBoundaries.joinToString(" · ") { "${it.donor}→${it.target} ${it.percent}%" }
        if (reportDetails || codaState.isNotEmpty()) label("홑받침 탭 보정   ${codaState.ifEmpty { pending }}", 15f)
        val codaTaps = contacts.filter { it.plainCodaTap && it.physical?.layout == board.layoutId }
        if (reportDetails) label("이번 배치의 홑받침 탭 ${codaTaps.size}회 · 목표 키 밖 ${codaTaps.count { it.physical?.key != it.intended }}회", 14f)
        val stats = pe.aioo.openmoa.stats.InputStatistics(this)
        val evidence = board.adaptive.evaluate(contacts,board.layoutId)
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
        val codaTrial = codaEvidence.filter { it.recovered > 0 && !it.checked }.sortedByDescending { it.recovered }
            .firstNotNullOfOrNull { e ->
                board.adaptive.challengeText(e.rule.donor, e.rule.target, passages, previous, coda = true)?.let { e.rule to it }
            }
        if (codaTrial != null) {
            val (rule, phrase) = codaTrial
            action("${rule.donor} · ${rule.target} 홑받침 확인 문장") {
                startChallenge("${board.adaptiveScope}/coda/${rule.donor}/${rule.target}", phrase)
            }
        } else if (board.codaBoundaries.isEmpty()) {
            board.adaptive.challengeText("ㅌ", "ㄴ", passages, previous, coda = true)?.let { phrase ->
                action("ㄴ · ㅌ 홑받침 확인 문장") {
                    startChallenge("${board.adaptiveScope}/coda/ㅌ/ㄴ", phrase)
                }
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
        action("${edge.donor} · ${edge.target} 경계 확인 문장") {
            startChallenge("${board.adaptiveScope}/${edge.encode()}", phrase)
        }
    }

    private fun decisionMaps(board: ContactBoard, current: SwipeAngles, angle: SwipeAngles?,
                             analysis: SentenceCalibration, data: List<SentenceStroke>) {
        label("터치 판정 경계", 20f)
        board.isClickable = true
        board.codaMode = codaMap
        board.heatmap = showHeatmap
        page.addView(board, -1, dp(180))
        val probe = label("선을 사이에 두고 눌러보세요. 색 띠는 이웃 키로 입력되는 영역입니다.", 14f)
        probe.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        val switches = LinearLayout(this)
        page.addView(switches)
        switches.addView(Switch(this).apply {
            text = "터치 밀도 히트맵"
            minHeight = dp(48)
            isChecked = showHeatmap
            setOnCheckedChangeListener { _, on -> showHeatmap = on; board.heatmap = on }
        })
        if (board.board.codaBoundaries.isNotEmpty()) switches.addView(Switch(this).apply {
            text = "홑받침 경계"
            isChecked = codaMap
            setOnCheckedChangeListener { _, on -> codaMap = on; board.codaMode = on }
        })
        val angleTitle = label("긋기 판정 · 공통", 20f)
        val plotHolder = FrameLayout(this)
        page.addView(plotHolder, -1, dp(174))
        val reading = label("", 14f)
        reading.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        fun drawAngles(key: String?) {
            val angles = if (key == null) current else keyboardPreferences.keyAngles(keyboardProfile, key, hand)
            val samples = if (key == null) analysis else SentenceCalibration(data.filter { it.key == key })
            val candidate = if (key == null) angle else null
            angleTitle.text = "긋기 판정 · ${key ?: "공통"}"
            reading.text = "긴 선은 모음 경계, 짧은 눈금은 세부 방향입니다. 색 선은 평균, 부채꼴은 편차입니다. 각도를 눌러보세요." +
                if (candidate != null) " 점선은 추천입니다." else ""
            val plot = CalibrationPlot(this, angles, candidate, emptyList(), samples::anglesFor)
            plot.isClickable = true
            plot.contentDescription = "${key ?: "공통"} 긋기 방향 판정"
            plot.onProbe = { a ->
                val d = angles.classify(a).first
                fun fmt(v: Double) = String.format(java.util.Locale.KOREA, "%.1f°", SwipeAngles.wrap(v))
                val values = samples.anglesFor(d)
                val mean = SwipeCalibration.distributionOf(values)?.let { "평균 ${fmt(it.mean)} · ${values.size}회" } ?: "측정 없음"
                reading.text = "${fmt(a)} → ${d.arrow} ${d.vowel.take(1)}   ·   ${fmt(angles.end((d.ordinal + 7) % 8))}~${fmt(angles.end(d.ordinal))}   ·   $mean"
            }
            plotHolder.removeAllViews()
            plotHolder.addView(plot)
        }
        drawAngles(null)
        board.contentDescription = "터치 판정 경계. 키를 누르면 일반 입력과 홑받침 판정을 확인합니다."
        board.onProbe = { down, coda ->
            probe.text = if (down == null) "키 바깥" else if (down.singleOrNull() in consonants)
                "처음 누른 키 $down · 빈 받침에 탭 $coda" else "기능 키 $down"
            drawAngles(down?.takeIf { it.singleOrNull() in consonants })
        }
    }

    private fun sentenceCorrections(data: List<SentenceStroke>, contacts: List<KeyContact>) {
        val prefs = keyboardPreferences
        val scope = "$keyboardProfile.$hand"
        val angleKey = "calibrated.$scope.*"
        val lengthKey = "distance.$scope.*"
        val touchKey = "touchBoundary.$scope"
        val board = ContactBoard(this, keyboardProfile, hand, contacts)
        val analysis = SentenceCalibration(data,
            useAngle = { !prefs.contains("calibrated.$scope.$it") },
            useLength = { !prefs.contains("distance.$scope.$it") })
        val current = prefs.keyAngles(keyboardProfile, "*", hand)
        val angleFit = analysis.fit(current)
        val angle = angleFit?.takeIf { it.recommend }?.angles
        val currentLength = keyDistanceDp(keyboardProfile, "*", hand).roundToInt()
        val length = analysis.length()
        val savedBoundary = ContactBoundary.read(prefs, scope)
        val automatic = board.board.layers
        val hasAutomatic = automatic.visible.isNotEmpty() || automatic.virtual.isNotEmpty() || board.board.codaBoundaries.isNotEmpty()
        val commonContacts = contacts.filter { it.role == null || it.role == TouchRole.ONSET }
        val recovered = if (!hasAutomatic && savedBoundary == null && !prefs.contains("touchGrid.$scope")) ContactBoundary.recommend(commonContacts, board.board::supports) else null
        val gridKey = "touchGrid.$scope"
        val savedGrid = pe.aioo.openmoa.stats.GridShift.decode(prefs.getString(gridKey, null))
        val geometry = board.board.gridGeometry()
        val fitting = !hasAutomatic && savedGrid == null && savedBoundary == null && recovered == null
        val gridAssessment = if (fitting) geometry.assess(commonContacts) else null
        val grid = gridAssessment?.shift
        val local = if (fitting && grid == null) geometry.localFit(commonContacts, board.board::supports) else null
        val boundary = recovered?.rule ?: local?.rule
        val active = hand == prefs.calibrationHand()
        val proposedLength = length?.takeIf { it != currentLength }
        val known = contacts.count { it.intended != null }
        val missed = contacts.count { it.intended != null && it.intended != it.key }
        val keyAngles = consonants.filter { prefs.contains("calibrated.$scope.$it") }
        val keyLengths = consonants.filter { prefs.contains("distance.$scope.$it") }
        val hasTouch = savedBoundary != null || savedGrid != null || hasAutomatic
        val rule = savedBoundary ?: boundary
        val shift = savedGrid ?: grid
        label("실제 입력에 쓰는 손 · ${prefs.calibrationHand().label}", 19f)
        if (!active) label("아래는 ${hand.label} 측정값입니다. 이 손으로 전환하면 해당 보정을 사용합니다.", 14f)
        fun status(stored: Boolean, proposed: Boolean, available: Boolean = true): String {
            val state = when {
                stored && !available -> "저장됨 · 현재 배치에서 미적용"
                stored && !active -> "저장됨 · 이 손은 미사용"
                stored -> "적용 중"
                proposed -> "추천 대기 · 미적용"
                active -> "현재 설정 유지"
                else -> "미적용"
            }
            return if (proposed && stored) "$state · 새 추천 있음" else state
        }
        decisionMaps(board, current, angle, analysis, data)
        action(if (reportDetails) "보정 상세 접기" else "보정 상세 보기") { reportDetails = !reportDetails; render() }
        label("타점 보정   ${status(hasTouch, boundary != null || grid != null, board.board.boundaryAdjusted || board.board.codaBoundaries.isNotEmpty())}", 18f)
        if (reportDetails || boundary != null || grid != null) label(when {
            shift != null -> "격자 이동 · 키 한 칸 기준 가로 ${shift.x}% · 세로 ${shift.y}%"
            rule != null -> "${rule.donor} 쪽으로 ${rule.target} 키의 터치 판정 범위를 ${rule.percent}% 확장" +
                (recovered?.let { " · 검증 오타 ${it.recovered}회 회복" } ?: local?.let { " · 검증 타점 ${it.checked}회, 경계 여유 +${it.marginGain}%" } ?: "")
            hasAutomatic -> "문장에서 검증한 경계를 사용합니다."
            known == 0 -> "목표와 연결된 터치를 모으는 중입니다."
            else -> "목표 키 밖 ${missed}회 / ${known}회 · ${gridAssessment?.reason.orEmpty()}"
        }, 14f)
        adaptiveReport(board.board,contacts)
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
                for (key in listOf("ㄴ", "ㅌ")) {
                    val count = trial.codaByTarget[key]
                    append("\n\n받침 $key · ")
                    append(if (count == null) "비교 표본 없음" else "${count.checked}회 중 오타 회복 ${count.gained}회 · 새 오타 ${count.lost}회")
                }
            }
            AlertDialog.Builder(this).setTitle("확률 타점 판정 비교").setMessage(message)
                .setPositiveButton("닫기", null).show()
        }
        val manualAngles = active && prefs.anglePreset() == AnglePreset.CUSTOM && !prefs.contains(angleKey)
        val angleStatus = if (manualAngles && keyAngles.isEmpty())
            "직접 설정 적용 중" + if (angle != null) " · 문장 추천 있음" else ""
            else status(prefs.contains(angleKey) || keyAngles.isNotEmpty(), angle != null)
        label("긋기 각도 보정   $angleStatus", 18f)
        label(if (angleFit == null) "방향별 반복 입력을 모으는 중입니다." else
            "검증 ${angleFit.checked}구간 · 현재 ${angleFit.before}개 → 후보 ${angleFit.after}개 일치" +
                when {
                    !angleFit.recommend -> " · 현재 각도 유지"
                    angleFit.after == angleFit.before -> " · 경계 여유 +${angleFit.marginGain.roundToInt()}°"
                    else -> ""
                }, 14f)
        if (keyAngles.isNotEmpty()) label("개별 각도 설정 우선 · ${keyAngles.joinToString(" ")}", 14f)
        label("긋기 길이 보정   ${status(prefs.contains(lengthKey) || keyLengths.isNotEmpty(), proposedLength != null)}", 18f)
        label("현재 ${currentLength} dp" + (proposedLength?.let { " → 추천 ${it} dp" } ?: "") +
            " · 받침 탭 ${analysis.taps.size}회, 모음 긋기 ${analysis.swipes.size}회", 14f)
        if (keyLengths.isNotEmpty()) label("개별 길이 설정 우선 · ${keyLengths.joinToString(" ")}", 14f)
        if (angle != null || proposedLength != null || boundary != null || grid != null) {
            val names = listOfNotNull(angle?.let { "각도" }, proposedLength?.let { "길이" }, boundary?.let { "터치 경계" }, grid?.let { "격자" })
            action("${hand.label}에 적용 · ${names.joinToString(" · ")}") {
                val edit = prefs.edit()
                if (!active) edit.putString("anglePreset", hand.name)
                angle?.let { a -> edit.putString(angleKey, a.directions.indices.joinToString(",") { a.end(it).toString() }) }
                proposedLength?.let { edit.putInt(lengthKey, it) }
                grid?.let { edit.putString(gridKey, "${it.x},${it.y}") }
                boundary?.let { edit.putString(touchKey, it.encode()) }
                edit.apply()
                Toast.makeText(this, "${hand.label} · ${names.joinToString("·")} 보정을 적용했습니다.", Toast.LENGTH_SHORT).show()
                render()
            }
        }
        if (!active && (hasTouch || prefs.contains(angleKey) || prefs.contains(lengthKey) || keyAngles.isNotEmpty() || keyLengths.isNotEmpty()))
            action("${hand.label} 보정으로 전환") { prefs.edit().putString("anglePreset", hand.name).apply(); render() }
        if (hasTouch || prefs.contains(angleKey) || prefs.contains(lengthKey)) {
            action("이 손의 공통 문장 보정 해제") {
                confirmReset("문장 측정 기록을 유지하고 전체 자판의 각도·길이·터치 경계·격자를 기본값으로 되돌립니다.", "보정 해제") {
                    val edit = prefs.edit().remove(angleKey).remove(lengthKey).remove(touchKey).remove(gridKey)
                    if (hasAutomatic) edit.putBoolean("adaptiveEnabled.$scope",false)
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
            page.addView(ReachPlot(this, analysis.taps, analysis.swipes, currentLength, proposedLength), -1, dp(68))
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
        label("문장 입력 측정 결과", 25f)
        val display = if (keyboardProfile == "wide") "펼친 화면" else "커버 · 일반 화면"
        label("$display · ${hand.label} · 누적 ${data.size}회", 17f)
        action("문장 계속 입력") {
            challengeEdge = null
            if (challenge != null) {
                challenge = null
                draft = ""
            }
            result = false
            navigate(Screen.TEXT)
        }
        if (reportDetails && (data.isNotEmpty() || contacts.isNotEmpty())) action("이 손의 측정 데이터 저장 · JSON") {
            exportProfile = keyboardProfile
            exportHand = hand
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, "hanhoek-${keyboardProfile}-${hand.name}.json"),
                EXPORT_MEASUREMENT)
        }
        sentenceCorrections(data, contacts)
        if (data.isEmpty() && contacts.isEmpty()) {
            label("한획 키보드로 제시문을 입력하면 실제 각도가 여기에 쌓입니다.", 16f)
            return
        }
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
            val source = if (keyboardPreferences.contains("calibrated.${series(hand,key)}")) "키별 보정" else "공통 설정"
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
        val releases = strokes.map { stroke ->
            val byDirection = mutableMapOf<SwipeDirection, MutableList<Double>>()
            for ((direction, angle) in stroke.segmentTargets().zip(stroke.angles)) {
                if (direction == null) unknown.add(angle)
                else {
                    segments.getOrPut(direction) { mutableListOf() }.add(angle)
                    byDirection.getOrPut(direction) { mutableListOf() }.add(angle)
                }
            }
            byDirection.mapNotNull { (d, values) -> SwipeCalibration.distributionOf(values)?.let { d to it.mean } }.toMap()
        }
        val current = keyboardPreferences.keyAngles(keyboardProfile, key, hand)
        val balanced = SwipeCalibration.balancedStrokes(releases)
        val proposed = balanced?.recommendation()
        label("전체 긋기 각도", 20f)
        val matched = segments.values.sumOf { it.size }
        label("목표 방향 연결 ${matched}구간 · 미확정 ${unknown.size}구간", 15f)
        page.addView(CalibrationPlot(this, current, proposed, unknown) { segments[it].orEmpty() }, -1, dp(200))
        label("점은 구간별 각도이고 회색은 목표 미확정입니다. 색 선은 평균이고 부채꼴은 편차입니다.", 14f)
        if (balanced != null && proposed != null) {
            val before = balanced.checkScore(current)
            val after = balanced.checkScore(proposed)
            val checks = 8 * (SwipeCalibration.ROUNDS - SwipeCalibration.TRAIN)
            label("검증용 ${checks}획 · 현재 $before / $checks · 추천 $after / $checks", 16f)
            if (after > before) applyAngleAction(key, proposed)
            else label("현재 설정을 유지해도 좋습니다.", 15f)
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

    private class TypoInk : ForegroundColorSpan(0xffff938c.toInt())

    private fun finishInput(view: View) {
        result = true
        view.windowInsetsController?.hide(WindowInsets.Type.ime())
    }
}
