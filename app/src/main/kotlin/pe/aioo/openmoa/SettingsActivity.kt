package pe.aioo.openmoa

import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import pe.aioo.openmoa.view.KeyboardThumbnail
import pe.aioo.openmoa.view.inflateKeyboard
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.view.doOnDetach
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.view.KeyPreview
import pe.aioo.openmoa.view.RhythmBar
import pe.aioo.openmoa.view.RhythmScore
import pe.aioo.openmoa.view.keyPressFeedback
import pe.aioo.openmoa.config.*
import pe.aioo.openmoa.hangul.PersonalDictionary
import pe.aioo.openmoa.stats.SentenceMeasurements
import pe.aioo.openmoa.view.ContactBoard
import pe.aioo.openmoa.stats.InputStatistics
import pe.aioo.openmoa.stats.ContextCorrection
import pe.aioo.openmoa.view.EditableKey
import pe.aioo.openmoa.view.KeyLayout
import kotlin.math.roundToInt

class SettingsActivity : KeyboardSettingsScreen() {
    companion object {
        private const val PICK_SCREENSHOTS = 1
        internal const val TRIAL_PROFILE = "pe.aioo.openmoa.trialProfile"
        internal const val TRIAL_LANGUAGE = "pe.aioo.openmoa.trialLanguage"
    }
    private val prefs by lazy { keyboardPreferences }
    private lateinit var page: LinearLayout
    private lateinit var preview: KeyLayout
    private lateinit var boardOptions: LinearLayout
    private lateinit var controls: LinearLayout
    private var language = "ko"
    private var profile = "compact"
    private enum class Section(val title: String, val icon: Int) {
        FIT("내 손에 맞추기", R.drawable.ic_angle),
        CONTEXT("문맥 보정과 개인 사전", R.drawable.ic_context),
        STATS("보정 효과 통계", R.drawable.ic_graph),
        ACCURACY("타점과 긋기 조정", R.drawable.ic_adjust),
        INPUT("입력 동작과 진동", R.drawable.ic_input),
        BOARD("자판 크기와 배치", R.drawable.ic_keyboard),
        KEYS("키 편집", R.drawable.ic_edit_key),
        CLIPS("클립보드", R.drawable.ic_clipboard),
        THEME("테마", R.drawable.ic_palette),
        EFFECTS("키 효과와 게임", R.drawable.ic_spark)
    }
    private var section: Section? = null
    private var mapOpen = false
    private var viewedProfile: String? = null
    private var viewedHand: AnglePreset? = null
    private val displayScope get() = viewedProfile ?: keyboardProfile
    private val handScope get() = viewedHand ?: prefs.calibrationHand()
    private var review: SentenceReview? = null
    private fun currentReview(display: String = keyboardProfile, hand: AnglePreset = prefs.calibrationHand()): SentenceReview {
        review?.takeIf { it.profile == display && it.hand == hand }?.let { return it }
        // Settings only shows applied values and counts. Detailed measurements belong to the report.
        return SentenceReview(this, display, hand, emptyList(), emptyList()).also { review = it }
    }
    private var ordinarySource: Boolean? = null
    private var setupPanel: LinearLayout? = null
    private var lastSetupLabel: String? = null
    private val scrollPositions = Bundle()
    private val scrollViews = mutableMapOf<String, ScrollView>()
    private var sampleText = ""
    private var themeEditor: KeyboardThemeEditor? = null
    private var editor = false
    private var undo: Bundle? = null
    private var undoKey = View.NO_ID
    private var undoButton: Button? = null
    private var field = KeyDimension.WIDTH
    private val accent get() = getColor(R.color.settings_accent)
    private var selected: Int = View.NO_ID
    private fun dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        language = state?.getString("language") ?: "ko"
        profile = state?.getString("profile") ?: keyboardProfile
        sampleText = state?.getString("sampleText").orEmpty()
        selected = state?.getInt("selected") ?: View.NO_ID
        editor = state?.getBoolean("editor") ?: false
        field = KeyDimension.valueOf(state?.getString("field") ?: KeyDimension.WIDTH.name)
        section = Section.entries.find { it.name == state?.getString("section") }
        viewedProfile = state?.getString("viewedProfile")
        viewedHand = state?.getString("viewedHand")?.let(AnglePreset::valueOf)
        mapOpen = state?.getBoolean("mapOpen") ?: false
        ordinarySource = state?.takeIf { it.containsKey("ordinarySource") }?.getBoolean("ordinarySource")
        state?.getBundle("scroll")?.let(scrollPositions::putAll)
        undo = state?.getBundle("undo")
        undoKey = state?.getInt("undoKey", View.NO_ID) ?: View.NO_ID
        val draft = state?.getBundle("themeDraft")
        if (draft == null) render() else showThemeEditor(draft)
    }


    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        themeEditor?.let { out.putBundle("themeDraft", it.draftState()) }
        rememberScroll()
        out.putBundle("scroll", scrollPositions)
        out.putString("section", section?.name)
        out.putBoolean("mapOpen", mapOpen)
        out.putString("viewedProfile", viewedProfile)
        out.putString("viewedHand", viewedHand?.name)
        ordinarySource?.let { out.putBoolean("ordinarySource", it) }
        out.putBundle("undo", undo)
        out.putInt("undoKey", undoKey)
        out.putString("language", language)
        out.putString("profile", profile)
        out.putString("sampleText", sampleText)
        out.putInt("selected", selected)
        out.putBoolean("editor", editor)
        out.putString("field", field.name)
    }

    private fun heading(parent: LinearLayout, label: String) = TextView(this).apply {
        text = label
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        textSize = 20f
        setPadding(0, dp(14), 0, dp(8))
        parent.addView(this)
    }

    private fun groupTitle(parent: LinearLayout, title: String) {
        text(parent, title, 14, R.color.settings_accent).apply {
            isAccessibilityHeading = true
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(6), dp(8), 0, dp(8))
        }
    }

    private fun note(parent: LinearLayout, value: String) {
        text(parent, value, 14, R.color.settings_secondary).setPadding(dp(16), 0, dp(16), dp(14))
    }

    private fun button(parent: LinearLayout, label: String, icon: Int = 0, action: () -> Unit): Button {
        val item = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            tag = label
            isAllCaps = false
            text = label
            minHeight = dp(56)
            textSize = 16f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            if (icon != 0) {
                setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
                compoundDrawablePadding = dp(12)
            }
            minWidth = 0
            minimumWidth = 0
            setTextColor(getColor(R.color.settings_ink))
            setPadding(dp(12), dp(5), dp(12), dp(5))
            gravity = if (parent.orientation == LinearLayout.VERTICAL) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.CENTER
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(getColor(R.color.settings_accent_soft)), surface(getColor(R.color.settings_surface)), null)
            setOnClickListener { action() }
        }
        val vertical = parent.orientation == LinearLayout.VERTICAL
        parent.addView(item, LinearLayout.LayoutParams(if (vertical) -1 else -2, -2).apply {
            setMargins(dp(2), dp(2), dp(2), dp(2))
        })
        return item
    }

    private fun choices(title: String, items: List<String>, current: Int, choose: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(items.toTypedArray(), current) { dialog, index ->
                dialog.dismiss()
                choose(index)
            }.setNegativeButton("닫기", null).show()
    }

    private fun surface(fill: Int, stroke: Int = 0) = GradientDrawable().apply {
        cornerRadius = dp(16).toFloat()
        setColor(fill)
        if (stroke != 0) setStroke(dp(2), stroke)
    }

    private fun row(parent: LinearLayout) = LinearLayout(this).also { parent.addView(it, -1, -2) }

    private fun card(parent: LinearLayout, title: String, thumb: KeyboardThumbnail, active: Boolean, open: () -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = surface(getColor(R.color.settings_surface), getColor(if (active) R.color.settings_ink else R.color.settings_border))
            elevation = 0f
            contentDescription = "$title 테마"
            stateDescription = if (active) "사용 중" else "선택 안 됨"
            isSelected = active
            isFocusable = true
            setOnClickListener { open() }
        }
        parent.addView(card, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) })
        val tile = FrameLayout(this)
        card.addView(tile, -1, -2)
        tile.addView(thumb, -1, -2)
        if (active) tile.addView(TextView(this).apply {
            text = "✓"
            textSize = 14f
            gravity = Gravity.CENTER
            background = surface(getColor(R.color.settings_ink))
            setTextColor(getColor(R.color.settings_surface))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END))
        card.addView(TextView(this).apply {
            text = title
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(0, dp(6), 0, 0)
        })
        if (active) text(card, "사용 중", 13).apply {
            background = surface(getColor(R.color.settings_ink))
            setTextColor(getColor(R.color.settings_surface))
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(8), dp(2))
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER }
        }
        if (title == "사용자 색상") button(card, "색 편집") { showThemeEditor() }

    }

    private val wide get() = resources.configuration.screenWidthDp >= 600

    private fun rememberScroll() {
        for ((key, view) in scrollViews) scrollPositions.putInt(key, view.scrollY)
    }

    private fun backToParent() {
        val opener = when {
            themeEditor != null -> "색 편집"
            editor -> if (language == "en") "영문 자판" else "한글 자판"
            mapOpen -> "타점 지도 보기"
            else -> section?.title
        }
        when {
            themeEditor != null -> themeEditor = null
            editor -> editor = false
            mapOpen -> mapOpen = false
            section != null -> section = null
            else -> return
        }
        render()
        val root = findViewById<android.view.ViewGroup>(android.R.id.content)
        opener?.let { root.findViewWithTag<View>(it)?.requestFocus() }
    }

    private fun showThemeEditor(draft: Bundle? = null) {
        rememberScroll()
        scrollViews.clear()
        setupPanel = null
        val view = KeyboardThemeEditor(this, draft, language == "en", ::backToParent)
        themeEditor = view
        handlePageBack(true, ::backToParent)
        setContentView(view)
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun pane(shell: LinearLayout, key: String, width: Int, height: Int, weight: Float): LinearLayout {
        val container = column().apply { setPadding(dp(16), dp(8), dp(16), dp(16)) }
        val scroll = ScrollView(this).apply { addView(container) }
        shell.addView(scroll, LinearLayout.LayoutParams(width, height, weight))
        scrollViews[key] = scroll
        val offset = scrollPositions.getInt(key)
        if (offset > 0) scroll.post { scroll.scrollTo(0, offset) }
        return container
    }

    private fun pageTitle(parent: LinearLayout, title: String, back: Boolean = false) {
        val bar = row(parent).apply { gravity = Gravity.CENTER_VERTICAL }
        if (back) bar.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            contentDescription = "뒤로"
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { backToParent() }
        }, dp(48), dp(48))
        heading(bar, title).apply {
            setTextColor(getColor(R.color.settings_ink))
            textSize = if (title == "한획") 26f else 20f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            isAccessibilityHeading = true
        }
    }

    private fun settingGroup(parent: LinearLayout): LinearLayout = column().also {
        it.background = surface(getColor(R.color.settings_surface))
        it.clipToOutline = true
        parent.addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
    }

    private fun text(parent: LinearLayout, value: String, sp: Int, color: Int = R.color.settings_ink): TextView =
        TextView(this).apply {
            text = value
            textSize = sp.toFloat()
            setTextColor(getColor(color))
            parent.addView(this)
        }

    private enum class RowKind { NAVIGATE, CHOOSE, DELETE }

    private fun settingRow(parent: LinearLayout, title: String, summary: String = "", active: Boolean = false,
                           kind: RowKind = RowKind.NAVIGATE, icon: Int = 0, action: () -> Unit) {
        val item = LinearLayout(this).apply {
            minimumHeight = dp(if (kind == RowKind.DELETE) 60 else 56)
            setPadding(dp(16), dp(8), dp(14), dp(8))
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isSelected = active
            tag = title
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(getColor(R.color.settings_accent_soft)),
                surface(getColor(if (active) R.color.settings_accent_soft else R.color.settings_surface)), null)
            contentDescription = listOf(title, summary, when (kind) {
                RowKind.NAVIGATE -> "열기"
                RowKind.CHOOSE -> "바꾸기"
                RowKind.DELETE -> "확인창 열기"
            }).filter { it.isNotEmpty() }.joinToString(", ")
            setOnClickListener { action() }
        }
        if (icon != 0) item.addView(ImageView(this).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(getColor(if (active) R.color.settings_surface else R.color.settings_accent))
            background = surface(getColor(if (active) R.color.settings_accent else R.color.settings_accent_soft))
            setPadding(dp(7), dp(7), dp(7), dp(7))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) })
        val stacked = icon != 0 || summary.length > 20 || kind == RowKind.DELETE || resources.configuration.fontScale >= 1.3f ||
            (wide && resources.configuration.screenWidthDp < 760)
        val labels = LinearLayout(this).apply {
            orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        item.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        text(labels, title, 16, if (kind == RowKind.DELETE) R.color.settings_error else R.color.settings_ink).apply {
            if (!stacked) layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            if (active) typeface = android.graphics.Typeface.DEFAULT_BOLD
            else if (icon != 0) typeface = android.graphics.Typeface.create("sans-serif-medium", 0)
        }
        if (summary.isNotEmpty()) text(labels, summary, if (kind == RowKind.CHOOSE) 15 else 14,
            if (kind == RowKind.CHOOSE) R.color.settings_accent else R.color.settings_secondary)
        if (kind != RowKind.DELETE && !(wide && icon != 0)) item.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            rotation = if (kind == RowKind.CHOOSE) -90f else 180f
            imageTintList = ColorStateList.valueOf(getColor(
                if (kind == RowKind.CHOOSE) R.color.settings_accent else R.color.settings_secondary))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(4) })
        parent.addView(item, -1, -2)
    }

    private fun toggle(parent: LinearLayout, title: String, value: Boolean, change: (Boolean) -> Unit): Switch =
        Switch(this).apply {
            text = title
            textSize = 16f
            minHeight = dp(56)
            setPadding(dp(16), dp(6), dp(16), dp(6))
            val face = getColor(R.color.settings_surface)
            val off = getColor(R.color.settings_switch_off)
            val on = getColor(R.color.settings_accent)
            fun switchStates(checked: android.graphics.drawable.Drawable, idle: android.graphics.drawable.Drawable) =
                android.graphics.drawable.StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_checked), checked)
                    addState(intArrayOf(), idle)
                }
            trackTintList = null
            thumbTintList = null
            splitTrack = false
            switchMinWidth = dp(44)
            switchPadding = dp(8)
            fun track(color: Int, border: Int = 0) = surface(color, border).apply {
                setSize(dp(44), dp(24))
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }
            trackDrawable = switchStates(track(on), track(face, off))
            fun thumb(color: Int) = android.graphics.drawable.InsetDrawable(
                surface(color).apply { setSize(dp(16), dp(16)) }, 0, dp(4), 0, dp(4))
            thumbDrawable = switchStates(thumb(face), thumb(off))
            isChecked = value
            setOnCheckedChangeListener { _, on -> change(on) }
        }.also { parent.addView(it, -1, -2) }

    private val manager get() = getSystemService(InputMethodManager::class.java)
    private val component get() = ComponentName(this, OpenMoaIME::class.java)
    private fun selectedIme() = manager.currentInputMethodInfo?.component == component
    private fun enabledIme() = manager.enabledInputMethodList.any { it.component == component }

    override fun onRestart() {
        super.onRestart()
        if (!editor && themeEditor == null) render()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) refreshSetup()
    }

    private fun withKeyboard(action: () -> Unit) {
        when {
            selectedIme() -> action()
            enabledIme() -> manager.showInputMethodPicker()
            else -> startActivity(android.content.Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
    }

    private fun refreshSetup() {
        val panel = setupPanel ?: return
        val step = when {
            !enabledIme() -> 1
            !selectedIme() -> 2
            !prefs.getBoolean("firstLetterTyped", false) -> 3
            else -> 4
        }
        if (lastSetupLabel == step.toString()) return
        lastSetupLabel = step.toString()
        panel.removeAllViews()
        val input = sampleField().apply {
            hint = "시험 입력 · 문맥 보정과 통계 제외"
        }
        if (step == 4) {
            panel.addView(input, -1, -2)
            return
        }
        val stages = listOf("한획 켜기", "키보드 선택하기", "‘가’ 써 보기")
        text(panel, "시작하기 · $step / 3", 14, R.color.settings_accent)
        val guidance = text(panel, when (step) {
            1 -> "시스템 키보드 목록에서 한획을 켜 주세요."
            2 -> "입력 방법에서 한획을 선택해 주세요."
            else -> "ㄱ을 누른 채 오른쪽으로 그어 ‘가’를 써 보세요."
        }, 15).apply { setPadding(0, dp(6), 0, dp(10)) }
        val primary = button(panel, stages[step - 1]) {
            withKeyboard {
                input.requestFocus()
                manager.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }
        }
        primary.gravity = Gravity.CENTER
        primary.backgroundTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.settings_ink))
        primary.setTextColor(getColor(R.color.settings_surface))
        if (step == 3) {
            panel.addView(input, -1, -2)
            input.doAfterTextChanged {
                if (it?.contains('가') == true && !prefs.getBoolean("firstLetterTyped", false)) {
                    prefs.edit().putBoolean("firstLetterTyped", true).apply()
                    guidance.text = "잘 됐어요. 이번엔 ㄱ을 왼쪽으로 그어 ‘거’를 써 보세요."
                    guidance.announceForAccessibility(guidance.text)
                    primary.visibility = View.GONE
                    input.setOnFocusChangeListener { _, focused -> if (!focused) panel.post { refreshSetup() } }
                }
            }
        }
    }

    private fun statusBadge(parent: LinearLayout, value: String, applied: Boolean) {
        text(parent, value, 13, if (applied) R.color.settings_ok else R.color.settings_secondary).apply {
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = surface(getColor(if (applied) R.color.settings_ok_surface else R.color.settings_chip))
            setPadding(dp(10), dp(2), dp(10), dp(2))
        }
    }

    private fun themeName() = when {
        prefs.getBoolean("customTheme", false) -> "사용자 색상"
        prefs.getBoolean("paperTheme", false) -> "한지"
        prefs.getBoolean("systemTheme", false) -> "시스템 색상"
        else -> "먹"
    }

    private fun render() {
        rememberScroll()
        scrollViews.clear()
        setupPanel = null
        lastSetupLabel = null
        review = null
        handlePageBack(editor || mapOpen || (!wide && section != null), ::backToParent)
        val shell = column().apply { isFocusableInTouchMode = true }
        setContentView(shell)
        if (editor) {
            page = pane(shell, "editor.$profile.$language", -1, 0, 1f)
            renderEditor(shell)
            return
        }
        if (wide) shell.orientation = LinearLayout.HORIZONTAL
        val entry = section ?: if (wide) Section.FIT else null
        if (wide || entry == null) {
            val menuWidth = (resources.configuration.screenWidthDp * .37f).roundToInt().coerceIn(248, 308)
            val home = pane(shell, "home", if (wide) dp(menuWidth) else -1, if (wide) -1 else 0, if (wide) 0f else 1f)
            pageTitle(home, "한획")
            fun setup() {
                setupPanel = settingGroup(home).apply { setPadding(dp(16), dp(12), dp(16), dp(12)) }
                refreshSetup()
            }
            if (!wide) setup()
            val clips = ClipboardHistory(this)
            val contextOn = prefs.getBoolean(CONTEXT_BOUNDARY, false)
            val recording = prefs.getBoolean("statistics", false)
            fun summary(target: Section) = when (target) {
                Section.FIT -> "${prefs.calibrationHand().label} · ${profileName(keyboardProfile)} · " +
                    if (currentReview().applied) "보정 적용 중" else "기본값"
                Section.CONTEXT -> if (!contextOn) "문맥 보정 꺼짐" else listOfNotNull("자음",
                    "각도".takeIf { prefs.getBoolean(CONTEXT_ANGLE, false) },
                    "개인 사전".takeIf { PersonalDictionary(this).enabled }).joinToString(" · ") + " 사용 중"
                Section.STATS -> if (!recording) "평소 입력 기록 꺼짐" else {
                    val stats = InputStatistics(this)
                    val applied = ContextCorrection.entries.sumOf(stats::applied)
                    val deleted = ContextCorrection.entries.sumOf(stats::deleted)
                    "적용 %,d회 · 직후 삭제 %,d회".format(applied, deleted)
                }
                Section.ACCURACY -> "타점 지도 · 경계 · 길이"
                Section.INPUT -> "길게 누르기 · 한영 전환"
                Section.KEYS -> "한글 · 영문 키 모양과 동작"
                Section.BOARD -> "${profileName(keyboardProfile)} · ${(keyboardHeightPx(keyboardProfile) / resources.displayMetrics.density).roundToInt()}dp"
                Section.CLIPS -> if (clips.enabled) "${clips.list().size}개 저장됨" else "기록 꺼짐"
                Section.THEME -> themeName()
                Section.EFFECTS -> "게임 오버레이 · 리듬 기록"
            }
            fun group(title: String, vararg sections: Section) {
                groupTitle(home, title)
                val list = settingGroup(home)
                for (target in sections) {
                    settingRow(list, target.title, if (wide) "" else summary(target), target == entry, icon = target.icon) {
                        section = target
                        mapOpen = false
                        render()
                    }
                }
            }
            group("보정과 통계", Section.FIT, Section.CONTEXT, Section.STATS, Section.ACCURACY)
            group("입력과 자판", Section.INPUT, Section.BOARD, Section.KEYS, Section.CLIPS)
            group("꾸미기", Section.THEME, Section.EFFECTS)
            if (wide) setup()
        }
        if (entry == null) return
        val key = if (mapOpen) "map" else entry.name
        page = pane(shell, key, if (wide) 0 else -1, if (wide) -1 else 0, 1f)
        pageTitle(page, if (mapOpen) "타점 지도" else entry.title, back = mapOpen || !wide)
        if (mapOpen) {
            touchOverview()
            return
        }
        when (entry) {
            Section.FIT -> fitSettings()
            Section.INPUT -> inputOptions()
            Section.CONTEXT -> contextSettings()
            Section.EFFECTS -> effectSettings()
            Section.BOARD, Section.KEYS -> boardSettings(entry == Section.KEYS)
            Section.STATS -> statisticsSettings()
            Section.THEME -> themeSettings()
            Section.CLIPS -> clipboardSettings()
            Section.ACCURACY -> accuracySettings()
        }
    }

    private fun touchOverview(): TextView {
        val display = displayScope
        val hand = handScope
        val records = SentenceMeasurements(getSharedPreferences("practice_samples", MODE_PRIVATE), "$display.$hand")
        val map = ContactBoard(this, display, hand, records.contacts(), groupByTarget = false)
        val board = map.board
        val source = when {
            board.ordinaryMap != null -> "평소 입력 지도"
            board.densityMap != null -> "문장 측정 지도"
            board.virtualBoundaries.isNotEmpty() || board.layers.visible.isNotEmpty() -> "키별 보정 경계"
            board.usingDeleteEdge -> "지우기 경계"
            board.boundaryAdjusted -> "격자 보정"
            else -> "기본 키 경계"
        }
        val title = heading(page, "판정 경계")
        page.addView(TextView(this).apply { text = "$source · ${profileName(display)} · ${hand.label}" +
            (if (board.usingDeleteEdge && source != "지우기 경계") " · 지우기 경계 보정 중" else "") })
        val ordinary = map.ordinaryCount()
        val measured = map.plottedCount
        map.ordinary = ordinarySource ?: (ordinary > 0)
        page.addView(TextView(this).apply { text = "표시할 타점" })
        val sources = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        page.addView(sources)
        page.addView(map, -1, -2)
        val hint = TextView(this).apply {
            setPadding(0, dp(6), 0, dp(4))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            page.addView(this)
        }
        fun legend() = when {
            map.ordinary && ordinary == 0L -> "이 손과 현재 배치의 평소 입력 타점은 0회입니다. 선은 현재 판정 경계입니다."
            !map.ordinary && measured == 0 -> "이 화면과 손으로 측정한 문장 타점은 0회입니다. 선은 현재 판정 경계입니다."
            else -> {
                val top = map.touchCounts().filterValues { it > 0 }.entries.sortedByDescending { it.value }.take(3)
                val counts = top.joinToString(" · ") { "${it.key} ${it.value}회" }
                listOfNotNull(counts.takeIf { it.isNotEmpty() }?.let { "자주 누른 키   $it" },
                    "선은 판정 경계입니다. 노란색은 각 키 안에서 타점이 몰린 곳입니다. 키를 눌러 판정과 횟수를 확인하세요.").joinToString("\n")
            }
        }
        hint.text = legend()
        lateinit var allKeys: Button
        allKeys = button(page, "전체 타점 보기") {
            map.clearSelection()
            hint.text = legend()
            allKeys.visibility = View.GONE
        }.apply { visibility = View.GONE }
        for ((daily, title) in listOf(true to "평소 입력 ${ordinary}회", false to "측정 문장 ${measured}회")) {
            sources.addView(RadioButton(this).apply {
                id = View.generateViewId()
                minimumHeight = dp(48)
                text = title
                isChecked = map.ordinary == daily
                setOnClickListener {
                    ordinarySource = daily
                    map.ordinary = daily
                    allKeys.visibility = View.GONE
                    map.clearSelection()
                    hint.text = legend()
                }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        map.contentDescription = "현재 판정 경계와 타점 분포 · $source"
        map.isClickable = true
        map.onProbe = { down, coda ->
            val key = map.selectedKey
            allKeys.visibility = if (key == null) View.GONE else View.VISIBLE
            hint.text = if (key == null || down == null) legend() else {
                val count = if (map.ordinary) map.ordinaryCount(key) else map.selectedContacts().size.toLong()
                "표시 키 $key · 판정 $down · 타점 ${count}회" +
                    (if (coda != null && coda != down) " · 홑받침 $coda" else "")
            }
        }
        if (board.codaBoundaries.isNotEmpty()) toggle(page, "홑받침 판정 경계 보기", false) {
            map.codaMode = it
            allKeys.visibility = View.GONE
            map.clearSelection()
            hint.text = legend()
        }
        if (display == keyboardProfile) button(page, "측정 결과와 보정 조정") {
            startActivity(android.content.Intent(this, PracticeActivity::class.java)
                .putExtra("showResult", true).putExtra("showMapDetails", true).putExtra("ordinarySource", map.ordinary).putExtra("reviewHand", hand.name))
        }
        return title
    }

    private fun effectPicker(parent: LinearLayout): EditText {
        val theme = keyboardContext(this)
        fun color(attr: Int) = MaterialColors.getColor(theme, attr, getColor(R.color.settings_surface))
        val preview = LayoutInflater.from(theme).inflate(R.layout.keyboard_frame_layout, parent, false) as FrameLayout
        preview.background = surface(color(R.attr.keyboardBackground))
        preview.clipToOutline = true
        parent.addView(preview, -1, -2)
        val samples = LinearLayout(theme).apply { setPadding(dp(10), dp(24), dp(10), dp(24)) }
        preview.findViewById<FrameLayout>(R.id.keyboardLayout).addView(samples, -1, -2)
        val popup = KeyPreview()
        for (letter in "한획키보드") {
            val sample = Button(theme, null, android.R.attr.borderlessButtonStyle).apply {
                text = letter.toString()
                typeface = keyTypeface
                textSize = 20f
                setTextColor(color(R.attr.keyForeground))
                setPadding(0, 0, 0, 0)
                background = android.graphics.drawable.RippleDrawable(
                    ColorStateList.valueOf(color(R.attr.keyBackgroundPressed)),
                    surface(color(R.attr.keyBackground)).apply { cornerRadius = dp(8).toFloat() }, null)
                setOnTouchListener { key, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) key.keyPressFeedback(event, preview)
                    false
                }
                setOnClickListener {
                    popup.show(it, text)
                    popup.release(it)
                }
            }
            samples.addView(sample, LinearLayout.LayoutParams(0, dp(54), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        val trial = row(parent).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(10))
        }
        val input = sampleField().apply {
            hint = "여기를 눌러 직접 입력해 보세요"
            textSize = 16f
            setSingleLine()
            if (!selectedIme()) {
                showSoftInputOnFocus = false
                setOnClickListener {
                    withKeyboard {
                        showSoftInputOnFocus = true
                        manager.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
                    }
                }
            }
        }
        trial.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        trial.addView(ImageButton(this).apply {
            contentDescription = "시험 입력 지우기"
            setImageResource(R.drawable.ic_erase)
            imageTintList = ColorStateList.valueOf(getColor(R.color.settings_secondary))
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { input.text.clear() }
        }, dp(48), dp(48))
        segments(parent, KeyEffect.entries.map { it.label }, prefs.keyEffect.ordinal) {
            prefs.keyEffect = KeyEffect.entries[it]
            samples.getChildAt(samples.childCount / 2).keyPressFeedback(null, preview)
        }
        return input
    }

    private fun segments(parent: LinearLayout, labels: List<String>, selected: Int,
                         decorate: RadioButton.(Int) -> Unit = {}, choose: (Int) -> Unit) {
        val selector = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            background = surface(getColor(R.color.settings_chip))
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        parent.addView(selector, -1, -2)
        for ((index, label) in labels.withIndex()) {
            val option = RadioButton(this).apply {
                id = View.generateViewId()
                text = label
                textSize = 15f
                gravity = Gravity.CENTER
                buttonDrawable = null
                setPadding(0, dp(6), 0, dp(6))
                minHeight = dp(48)
                background = android.graphics.drawable.StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_checked), surface(getColor(R.color.settings_ink)))
                }
                setTextColor(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(getColor(R.color.settings_surface), getColor(R.color.settings_secondary))))
                isChecked = index == selected
                decorate(index)
            }
            selector.addView(option, RadioGroup.LayoutParams(0, -2, 1f))
        }
        selector.setOnCheckedChangeListener { group, id ->
            choose(group.indexOfChild(group.findViewById(id)))
        }
    }

    private fun gameControls(parent: LinearLayout, trial: EditText) {
        val panel = LinearLayout(keyboardContext(this)).apply { orientation = LinearLayout.VERTICAL }
        var sample: RhythmBar? = null
        fun showSample() {
            if (prefs.getBoolean(FIGHT_OVERLAY, false) && trial.hasFocus() &&
                trial.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true) return
            val bar = sample ?: RhythmBar(panel).also { sample = it }
            bar.preview()
        }
        trial.doAfterTextChanged { sample?.hidePopup() }
        fun fighting() = prefs.getBoolean(FIGHT_OVERLAY, false)
        fun fixedKey() = if (fighting()) FIGHT_FIXED else RHYTHM_FIXED
        fun positionKey() = if (fighting()) FIGHT_POSITION else RHYTHM_POSITION
        fun defaultLocation() = if (fighting()) "위치   키보드 된소리 줄" else "위치   키보드 첫 줄"
        fun slider(title: String, key: () -> String, initial: Int, label: TextView): SeekBar {
            return SeekBar(this).apply {
                max = 100
                progress = prefs.getInt(key(), initial)
                contentDescription = title
                fun refresh() {
                    label.text = if (isEnabled) "$title   $progress%" else defaultLocation()
                    stateDescription = "$progress%"
                }
                refresh()
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, n: Int, user: Boolean) {
                        refresh()
                        if (user) {
                            prefs.edit().putInt(key(), n).apply()
                            showSample()
                        }
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) = showSample()
                    override fun onStopTrackingTouch(bar: SeekBar) = showSample()
                })
                panel.addView(this, -1, dp(48))
            }
        }
        val picker = column().apply { setPadding(dp(12), dp(16), dp(12), dp(8)) }
        parent.addView(picker, -1, -2)
        parent.addView(panel, -1, -2)
        val characters = column().apply { setPadding(dp(12), 0, dp(12), dp(10)) }
        panel.addView(characters, -1, -2)
        segments(characters, Fighter.entries.map { it.label }, prefs.fighter.ordinal, decorate = { index ->
            val fighter = Fighter.entries[index]
            val portrait = getDrawable(fighter.portrait)!!.mutate().apply {
                setBounds(0, 0, dp(46), dp(46))
                setFilterBitmap(false)
            }
            setCompoundDrawablesRelative(portrait, null, null, null)
            setPadding(dp(12), dp(5), dp(22), dp(5))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_checked),
                    surface(getColor(R.color.settings_surface), fighter.accent))
            }
            setTextColor(getColor(R.color.settings_ink))
        }) { index ->
            sample?.dismiss()
            sample = null
            prefs.fighter = Fighter.entries[index]
            showSample()
        }
        val hint = text(panel, "", 14, R.color.settings_secondary).apply { setPadding(dp(16), 0, dp(16), dp(8)) }
        fun refreshMode() {
            panel.visibility = if (prefs.getBoolean(RHYTHM_SCORE, false)) View.VISIBLE else View.GONE
            val fighting = prefs.getBoolean(FIGHT_OVERLAY, false)
            characters.visibility = if (fighting) View.VISIBLE else View.GONE
            hint.text = if (fighting)
                "한 어절에서 펀치 → 강펀치 → 발차기 → 화염 → 상승기 순으로 나가요. 7글자째부터는 초필살기!\nGOOD은 상대가 막고, 빗맞히거나 지우면 반격해요. ←← · →→로 이동해요."
            else "한글·영문 키를 ${RhythmScore.COMBO_MS / 1000.0}초 안에 GOOD 이상으로 이어 치세요. 지우면 콤보가 끊기고, 공백과 엔터는 시간을 연장해요."
        }
        refreshMode()
        val selected = when {
            !prefs.getBoolean(RHYTHM_SCORE, false) -> 0
            prefs.getBoolean(FIGHT_OVERLAY, false) -> 2
            else -> 1
        }
        fun label() = text(panel, "", 15).apply { setPadding(dp(16), 0, dp(16), 0) }
        lateinit var position: SeekBar
        lateinit var positionLabel: TextView
        fun setFixed(fixed: Boolean) {
            position.isEnabled = fixed
            positionLabel.text = if (fixed) "화면 위에서   ${position.progress}%" else defaultLocation()
        }
        val fixed = toggle(panel, "화면에 위치 고정", prefs.getBoolean(fixedKey(), false)) {
            if (it == prefs.getBoolean(fixedKey(), false)) return@toggle
            prefs.edit().putBoolean(fixedKey(), it).apply()
            setFixed(it)
            showSample()
        }
        positionLabel = label()
        position = slider("화면 위에서", ::positionKey, DEFAULT_RHYTHM_POSITION, positionLabel)
        setFixed(fixed.isChecked)
        segments(picker, listOf("끄기", "리듬게임", "격투게임"), selected) { mode ->
            sample?.dismiss()
            sample = null
            prefs.edit().putBoolean(RHYTHM_SCORE, mode != 0).putBoolean(FIGHT_OVERLAY, mode == 2).apply()
            refreshMode()
            fixed.isChecked = prefs.getBoolean(fixedKey(), false)
            position.progress = prefs.getInt(positionKey(), DEFAULT_RHYTHM_POSITION)
            setFixed(fixed.isChecked)
            if (mode != 0) showSample()
        }
        val transparency = slider("투명도", { RHYTHM_TRANSPARENCY }, DEFAULT_RHYTHM_TRANSPARENCY, label())
        val actions = row(panel).apply { gravity = Gravity.END }
        button(actions, "기본값 복원") {
            prefs.edit().remove(positionKey()).remove(RHYTHM_TRANSPARENCY).apply()
            fixed.isChecked = false
            position.progress = DEFAULT_RHYTHM_POSITION
            transparency.progress = DEFAULT_RHYTHM_TRANSPARENCY
            showSample()
        }
        button(actions, "미리보기") { showSample() }.setTextColor(accent)
        panel.doOnDetach { sample?.dismiss() }
    }

    private fun effectSettings() {
        groupTitle(page, "키 효과")
        val effects = settingGroup(page)
        val trial = effectPicker(column().apply {
            setPadding(dp(12), dp(12), dp(12), 0)
            effects.addView(this, -1, -2)
        })
        groupTitle(page, "게임 오버레이")
        gameControls(settingGroup(page), trial)
        rhythmSettings()
    }

    private fun inputOptions() {
        groupTitle(page, "누를 때 피드백")
        val haptics = settingGroup(page)
        toggle(haptics, "키를 누를 때 글자 팝업", prefs.getBoolean("gesturePreview", true)) {
            prefs.edit().putBoolean("gesturePreview", it).apply()
        }
        lateinit var vowel: Switch
        fun enableVowel(enabled: Boolean) {
            vowel.isEnabled = enabled
            vowel.setTextColor(getColor(if (enabled) R.color.settings_ink else R.color.settings_secondary))
            vowel.alpha = if (enabled) 1f else .8f
        }
        toggle(haptics, "키보드 진동", prefs.keyboardHaptics) {
            prefs.keyboardHaptics = it
            enableVowel(it)
        }
        vowel = toggle(haptics, "첫 모음 인식 시 추가 진동", prefs.firstVowelHaptic) { prefs.firstVowelHaptic = it }
        enableVowel(prefs.keyboardHaptics)
        groupTitle(page, "입력 동작")
        val group = settingGroup(page)
        toggle(group, "영문 자동 대문자", prefs.englishAutoCapitalization) { prefs.englishAutoCapitalization = it }
        val options = holdDelays.map { if (it == 0) "시스템 (${ViewConfiguration.getLongPressTimeout()}ms)" else "${it}ms" }
        fun index() = holdDelays.indexOf(prefs.getInt("holdDelayMs", 0)).coerceAtLeast(0)
        settingRow(group, "길게 누르는 시간", options[index()], kind = RowKind.CHOOSE) {
            choices("길게 누르는 시간", options, index()) {
                prefs.edit().putInt("holdDelayMs", holdDelays[it]).apply()
                render()
            }
        }
        groupTitle(page, "물리 키보드")
        val languageKeys = listOf("오른쪽 Alt", "Caps Lock")
        val selectedKey = if (prefs.capsLockLanguageSwitch) 1 else 0
        settingRow(settingGroup(page), "한영 전환 키", languageKeys[selectedKey], kind = RowKind.CHOOSE) {
            choices("한영 전환 키", languageKeys, selectedKey) {
                prefs.capsLockLanguageSwitch = it == 1
                render()
            }
        }
    }

    private fun profileName(value: String) = if (value == "wide") "펼친 화면" else "커버"

    private fun currentScreenShortcut(parent: LinearLayout) {
        if (profile != keyboardProfile) {
            button(parent, "현재 화면 편집 · ${profileName(keyboardProfile)}") {
                undo = null
                profile = keyboardProfile
                render()
            }
        }
    }

    private fun boardSettings(editKeys: Boolean) {
        val profiles = listOf("compact", "wide")
        groupTitle(page, "바꿀 화면")
        val targets = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        page.addView(targets)
        for (target in profiles) {
            targets.addView(RadioButton(this).apply {
                text = profileName(target) + if (target == keyboardProfile) " · 지금 화면" else ""
                isChecked = target == profile
                minHeight = dp(48)
                setOnClickListener { profile = target; render() }
            }, RadioGroup.LayoutParams(0, -2, 1f))
        }
        if (editKeys) {
            val keys = settingGroup(page)
            settingRow(keys, "한글 자판", "자음·모음 키와 배치") { openEditor("ko") }
            settingRow(keys, "영문 자판", "알파벳·숫자 키와 배치") { openEditor("en") }
            return
        }
        groupTitle(page, "${profileName(profile)} 자판")
        val boards = settingGroup(page)
        if (profile == "wide") {
            toggle(boards, "가운데 자판의 커서패드를 왼쪽에 배치", prefs.cursorPadOnLeft) {
                prefs.cursorPadOnLeft = it
            }
        }
        val numberPositions = listOf(null) + dockPositions
        val defaultLabel = if (profile == "wide") "한글 자판 따름" else "전체 폭"
        val labels = numberPositions.map { it?.label ?: defaultLabel }
        val selectedPosition = numberPositions.indexOf(prefs.numberPosition(profile))
        settingRow(boards, "숫자패드 위치", labels[selectedPosition], kind = RowKind.CHOOSE) {
            choices("숫자패드 위치", labels, selectedPosition) {
                prefs.edit().putString("numberPosition.$profile", numberPositions[it]?.name).apply()
                render()
            }
        }
        val heights = if (profile == "wide") listOf(240, DEFAULT_WIDE_HEIGHT_DP, 280, 320) else listOf(240, 280, 320)
        val names = heights.map { "${it}dp" }
        val currentHeight = (keyboardHeightPx(profile) / resources.displayMetrics.density).roundToInt()
        settingRow(boards, "자판 높이", "${currentHeight}dp", kind = RowKind.CHOOSE) {
            choices("자판 높이", names, heights.indexOf(currentHeight)) {
                prefs.edit().putInt("heightDp.$profile", heights[it]).apply()
                render()
            }
        }
        groupTitle(page, "키 위 표시")
        val hints = settingGroup(page)
        toggle(hints, "키 위 숫자 힌트", prefs.getBoolean("numberHints", true)) {
            prefs.edit().putBoolean("numberHints", it).apply()
        }
        toggle(hints, "사용자 문구 표시", prefs.getBoolean("userPhraseHints", true)) {
            prefs.edit().putBoolean("userPhraseHints", it).apply()
        }
        settingRow(settingGroup(page), "${profileName(profile)} 자판을 기본값으로 되돌리기…",
            "키 동작과 측정 기록은 남아요.", kind = RowKind.DELETE) {
            AlertDialog.Builder(this).setMessage("이 화면의 키 크기·위치·글자 크기와 자판 배치를 되돌릴까요?")
                .setNegativeButton("취소", null).setPositiveButton("되돌리기") { _, _ ->
                    val edit = prefs.edit()
                    val boardValues = listOf("heightDp", "numberPosition", "position", "boardWidth", "boardMargin", "splitGap")
                    for (key in prefs.all.keys) {
                        if (key.startsWith("$profile.ko.") || key.startsWith("$profile.en.") ||
                            boardValues.any { key == "$it.$profile" || key.startsWith("$it.$profile.") }) edit.remove(key)
                    }
                    edit.apply()
                    render()
                }.show()
        }
    }

    private fun themeSettings() {
        val theme = themeName()
        text(page, "누르면 바로 바뀌어요. 설정 화면은 기기의 밝기 설정을 따라요.", 14, R.color.settings_secondary)
        val layout = if (language == "en") R.layout.querty_view else R.layout.open_moa_view
        toggle(page, "영문 자판으로 미리보기", language == "en") {
            language = if (it) "en" else "ko"
            render()
        }
        val first = row(page)
        val second = row(page)
        for (name in listOf("먹", "한지", "시스템 색상")) {
            val ctx = if (name == "한지") android.view.ContextThemeWrapper(this, R.style.Theme_OpenMoa_Paper)
                else keyboardContext(this, name == "시스템 색상")
            card(if (name == "시스템 색상") second else first, name,
                KeyboardThumbnail(ctx, layout, keyboardProfile), theme == name) {
                prefs.edit().putBoolean("customTheme", false).putBoolean("paperTheme", name == "한지")
                    .putBoolean("systemTheme", name == "시스템 색상").apply()
                render()
            }
        }
        card(second, "사용자 색상", KeyboardThumbnail(customKeyboardContext(this, savedKeyboardColors()),
            layout, keyboardProfile), theme == "사용자 색상") {
            prefs.edit().putBoolean("customTheme", true).apply()
            render()
        }
        groupTitle(page, "미리보기 · $theme")
        page.addView(KeyboardThumbnail(keyboardContext(this), layout, keyboardProfile).apply {
            contentDescription = "$theme 테마 자판 미리보기"
        }, -1, -2)
    }

    private fun clipboardSettings() {
        val clips = ClipboardHistory(this)
        toggle(settingGroup(page), "복사한 내용 기록하기", clips.enabled) { clips.enabled = it }
        val screenshots = settingGroup(page)
        val tree = ScreenshotObserver.grantedTree(this)
        if (tree == null) prefs.edit().remove(ScreenshotObserver.ENABLED).apply()
        val enabled = prefs.getBoolean(ScreenshotObserver.ENABLED, false)
        toggle(screenshots, "스크린샷 자동 복사", enabled) { on ->
            if (on && tree == null) {
                startActivityForResult(ScreenshotObserver.picker(), PICK_SCREENSHOTS)
            } else {
                prefs.edit().putBoolean(ScreenshotObserver.ENABLED, on).apply()
            }
        }
        text(screenshots, "내장 저장공간의 Screenshots 폴더를 한 번 선택하면 새 스크린샷이 현재 클립보드를 덮어써요.",
            14, R.color.settings_secondary).setPadding(dp(16), 0, dp(16), dp(12))
        settingRow(settingGroup(page), "클립보드 기록 비우기…", "고정한 항목을 포함해 저장된 문구와 사진 ${clips.list().size}개를 지워요.", kind = RowKind.DELETE) {
            AlertDialog.Builder(this).setMessage("고정한 항목을 포함해 키보드에 저장된 클립보드 기록을 모두 지울까요?")
                .setNegativeButton("취소", null).setPositiveButton("모두 지우기") { _, _ -> clips.clear(); render() }.show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_SCREENSHOTS) return
        val uri = data?.data
        if (resultCode == RESULT_OK && uri != null) {
            if (!ScreenshotObserver.isScreenshotTree(uri)) {
                Toast.makeText(this, "내장 저장공간의 DCIM 또는 Pictures 안에 있는 Screenshots 폴더를 선택해 주세요.", Toast.LENGTH_LONG).show()
            } else {
                try {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    prefs.edit().putBoolean(ScreenshotObserver.ENABLED, true).apply()
                } catch (_: SecurityException) {
                    Toast.makeText(this, "스크린샷 폴더 읽기 권한을 저장할 수 없어요.", Toast.LENGTH_LONG).show()
                }
            }
        }
        render()
    }

    private fun dailySource(): Boolean = ordinarySource ?: currentReview(displayScope, handScope).board.let {
        it.ordinaryCount() > 0
    }

    private fun accuracySettings() {
        val review = currentReview(displayScope, handScope)
        val isCurrent = displayScope == keyboardProfile && handScope == prefs.calibrationHand()
        settingRow(settingGroup(page), "기준", "${if (dailySource()) "평소 입력" else "측정 문장"} · ${handScope.label} · ${profileName(displayScope)}", kind = RowKind.CHOOSE) { chooseScope() }
        groupTitle(page, if (isCurrent) "지금 입력에 쓰는 값" else "선택한 손과 화면의 값")
        val values = settingGroup(page)
        val board = review.board.board
        fun stateRow(title: String, applied: Boolean, detail: String = "") {
            val line = row(values).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(48); setPadding(dp(12), 0, dp(12), 0) }
            text(line, title, 16).layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            statusBadge(line, (if (applied && !isCurrent) "저장됨 · 미적용" else if (applied) "적용 중" else "기본값") + detail, applied && isCurrent)
        }
        val hand = handScope
        stateRow("키 경계", board.boundaryAdjusted)
        stateRow("긋기 각도", prefs.contains(manualAngleKey(displayScope, hand)) || prefs.contains(review.angleKey) ||
            review.keyAngles.isNotEmpty() || (isCurrent && prefs.anglePreset() == AnglePreset.CUSTOM))
        fun description(value: String) {
            text(values, value, 14, R.color.settings_secondary).setPadding(dp(16), 0, dp(16), dp(8))
        }
        val codaOn = prefs.codaEnabled(review.scope)
        toggle(values, "홑받침 전용 경계 사용", codaOn) {
            prefs.edit().putBoolean("codaEnabled.${review.scope}", it).apply()
            render()
        }
        description(when {
            !codaOn -> "홑받침에도 일반 키 경계를 사용해요."
            board.codaBoundaries.isEmpty() -> "이 배치에 적용할 홑받침 경계가 없어요. 문장 측정에서 검증되면 사용해요."
            else -> board.codaBoundaries.joinToString(" · ") { "${it.donor} → ${it.target} ${it.percent}%" }
        })
        val lengthOn = prefs.lengthEnabled(review.scope)
        toggle(values, "긋기 길이 보정 사용", lengthOn) {
            prefs.edit().putBoolean("lengthEnabled.${review.scope}", it).apply()
            render()
        }
        description(when {
            !review.hasSavedLength -> "저장한 길이가 없어 기본 길이 ${review.currentLength}dp를 사용해요."
            !lengthOn -> "기본 길이 ${review.currentLength}dp · 저장한 보정은 다시 켜면 적용돼요."
            prefs.contains(manualLengthKey(displayScope, hand)) -> "수동 길이 ${review.currentLength}dp"
            review.keyLengths.isNotEmpty() -> "공통 ${review.currentLength}dp · 키별 길이 ${review.keyLengths.joinToString(" ")}"
            else -> "저장한 길이 ${review.currentLength}dp"
        })
        if (review.keyReturnLengths.isNotEmpty()) description("키별 되돌림 길이 · ${review.keyReturnLengths.toList().joinToString(" ")}")
        if (lengthOn && prefs.contains(review.returnLengthKey)) description("공통 되돌림 길이 · ${review.currentReturn}dp")
        groupTitle(page, "측정과 확인")
        val tools = settingGroup(page)
        settingRow(tools, "타점 지도 보기", "${hand.label} · ${profileName(displayScope)}") { mapOpen = true; render() }
        if (displayScope == keyboardProfile) settingRow(tools, "측정 결과와 보정 조정") { openResults() }
        toggle(tools, "경계 보정 시 빨간 표시", prefs.getBoolean(DEBUG_BOUNDARY_FEEDBACK, false)) {
            prefs.edit().putBoolean(DEBUG_BOUNDARY_FEEDBACK, it).apply()
        }
        if (isCurrent && board.supportsDeleteCheck) {
            if (board.usingDeleteEdge) settingRow(settingGroup(page), "지우기 보정 해제…", "이 위치의 경계를 되돌려요. 측정 기록은 남아요.", kind = RowKind.DELETE) {
                AlertDialog.Builder(this).setMessage("이 위치의 지우기 보정을 해제할까요?").setNegativeButton("취소", null)
                    .setPositiveButton("해제") { _, _ -> prefs.edit().remove(board.deleteEdgePref).apply(); render() }.show()
            } else settingRow(tools, "지우기와 ㅣ 경계 확인") { withKeyboard {
                startActivity(android.content.Intent(this, PracticeActivity::class.java).putExtra("deleteEdgeCheck", true))
            } }
        }
        val records = review.trial
        val reset = settingGroup(page)
        settingRow(reset, "문장 측정 기록 삭제…",
            "${profileName(displayScope)}·${hand.label}의 타점 ${records.contactCount}개와 획 ${records.count}회를 지워요. 적용한 보정은 남아요.", kind = RowKind.DELETE) {
            AlertDialog.Builder(this).setMessage("이 손과 화면의 문장 측정 기록을 삭제할까요?")
                .setNegativeButton("취소", null).setPositiveButton("삭제") { _, _ -> records.clear(); render() }.show()
        }
    }

    private fun contextSettings() {
        val dictionary = PersonalDictionary(this)
        val enabled = prefs.getBoolean(CONTEXT_BOUNDARY, false)
        groupTitle(page, "입력 중 보정")
        val correction = settingGroup(page)
        toggle(correction, "문맥으로 자음 경계 보정 (실험)", enabled) { on ->
            prefs.edit().putBoolean(CONTEXT_BOUNDARY, on).apply()
            if (!on) dictionary.enabled = false
            render()
        }
        note(correction, "이웃 자음의 가능성이 비슷하면 보정을 줄여요. 글자를 지우면 그 단어를 마칠 때까지 보정을 멈춰요.")
        toggle(correction, "긋기·되돌림 각도 미세 보정", enabled && prefs.getBoolean(CONTEXT_ANGLE, false)) {
            prefs.edit().putBoolean(CONTEXT_ANGLE, it).apply()
            render()
        }.isEnabled = enabled
        note(correction, if (enabled) "키 중앙에서 시작한 긋기와 되돌림의 방향이 애매할 때만 적용해요."
            else "문맥 보정을 켜면 사용할 수 있어요.")

        groupTitle(page, "개인 사전")
        val personal = settingGroup(page)
        toggle(personal, "개인 사전 학습 및 사용", dictionary.enabled) { on ->
            if (on) prefs.edit().putBoolean(CONTEXT_BOUNDARY, true).apply()
            dictionary.enabled = on
            render()
        }
        note(personal, "켜면 문맥 보정도 켜져요. 공백이나 엔터로 확정한 한글의 입력 패턴 빈도를 기기에 저장해요. 끄면 학습과 사용이 멈추고 기록은 남아요.")
        settingRow(settingGroup(page), "개인 사전 지우기…", "기본 빈도표와 타점 보정은 유지해요.", kind = RowKind.DELETE) {
            AlertDialog.Builder(this).setMessage("개인 사전에서 학습한 입력 패턴을 모두 지울까요?")
                .setNegativeButton("취소", null)
                .setPositiveButton("지우기") { _, _ ->
                    dictionary.clear()
                    Toast.makeText(this, "개인 사전을 지웠어요.", Toast.LENGTH_SHORT).show()
                }.show()
        }
    }

    private fun statisticsSettings() {
        val stats = InputStatistics(this)
        val recording = prefs.getBoolean("statistics", false)
        val recordingGroup = settingGroup(page)
        toggle(recordingGroup, "평소 입력 기록하기", recording) {
            prefs.edit().putBoolean("statistics", it).apply()
            render()
        }
        note(recordingGroup, "보정 횟수와 타점, 긋기, 홑받침 음절과 고쳐 쓴 음절 쌍을 이 기기에 기록해요. 비밀번호와 개인 학습 금지 입력란은 제외해요.")

        groupTitle(page, "문맥 보정 · 누적")
        val table = settingGroup(page)
        fun line(title: String, applied: String, deleted: String, header: Boolean = false) {
            val line = row(table).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(44)
                setPadding(dp(16), dp(6), dp(16), dp(6))
                if (header) setBackgroundColor(getColor(R.color.settings_chip))
            }
            for ((i, value) in listOf(title, applied, deleted).withIndex()) {
                text(line, value, if (header) 14 else 16, when {
                    header -> R.color.settings_secondary
                    i == 1 -> R.color.settings_accent
                    else -> R.color.settings_ink
                }).apply {
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    if (i > 0) gravity = Gravity.END
                    if (!header && i == 1) typeface = android.graphics.Typeface.DEFAULT_BOLD
                }
            }
        }
        line("보정 종류", "적용", "직후 삭제", true)
        for (kind in ContextCorrection.entries) {
            line(kind.label, "%,d회".format(stats.applied(kind)), "%,d회".format(stats.deleted(kind)))
        }
        val delay = InputStatistics.RETRY_MS / 1000.0
        note(table, "보정 후 ${delay}초 안에 바로 지우기를 누른 횟수예요. 마음이 바뀌어 지운 경우도 포함돼요.")
        val hint = when {
            !recording -> "기록을 켠 동안만 집계해요. 꺼도 기존 기록은 남아요."
            !prefs.getBoolean(CONTEXT_BOUNDARY, false) -> "‘문맥 보정과 개인 사전’에서 문맥 보정을 켜 주세요."
            !prefs.getBoolean(CONTEXT_ANGLE, false) -> "각도 미세 보정이 꺼져 있어 자음 경계만 집계해요."
            else -> null
        }
        if (hint != null) note(table, hint)

        groupTitle(page, "타점 통계")
        settingRow(settingGroup(page), "타점 기록 보기", "저장된 타점 ${stats.recordedTouches()}회 · 모든 화면") { showStatistics() }
        settingRow(settingGroup(page), "통계 지우기…", "보정 통계, 타점과 리듬 기록을 지워요. 개인 사전은 유지해요.", kind = RowKind.DELETE) {
            AlertDialog.Builder(this).setMessage("보정 통계, 타점과 리듬 기록을 모두 지울까요?")
                .setNegativeButton("취소", null).setPositiveButton("지우기") { _, _ ->
                    stats.clear()
                    render()
                }.show()
        }
    }

    private fun rhythmSettings() {
        val stats = InputStatistics(this)
        groupTitle(page, "리듬 기록")
        val card = settingGroup(page).apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }
        val refresh = Runnable { showRhythm(card, stats) }
        val stop = stats.observeRhythm {
            card.removeCallbacks(refresh)
            card.post(refresh)
        }
        card.doOnDetach {
            stop()
            card.removeCallbacks(refresh)
        }
        showRhythm(card, stats)
    }

    private fun showRhythm(card: LinearLayout, stats: InputStatistics) {
        card.removeAllViews()
        val grades = RhythmScore.Grade.entries
        val hits = grades.sumOf(stats::recent)
        if (hits == 0L) {
            text(card, "게임 오버레이에서 리듬게임을 선택하고 글자를 입력해 보세요. 키보드를 닫으면 결과가 여기에 표시돼요.", 15)
        } else {
            val top = row(card)
            fun metric(title: String, value: String) {
                val col = column()
                top.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                text(col, title, 13, R.color.settings_secondary)
                text(col, value, 23).typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            val speed = RhythmScore.average(stats.rhythmStrokes, stats.rhythmMs)
            metric("한글 평균 타/분", speed.takeIf { it > 0 }?.toString() ?: "–")
            metric("최근 최대 콤보", stats.rhythmMax.toString())
            metric("역대 최고 콤보", stats.rhythmBest.toString())
            val timing = if (stats.rhythmStrokes == 0L) "" else
                "  ·  %,d타 / %.3f초".format(stats.rhythmStrokes, stats.rhythmMs / 1000.0)
            text(card, "최근 점수  %,d점".format(stats.rhythmPoints) + timing, 15, R.color.settings_accent)
                .setPadding(0, dp(6), 0, dp(12))
            fun line(name: String, last: String, all: String, color: Int) {
                val line = row(card).apply { setPadding(0, dp(5), 0, dp(5)) }
                for ((i, value) in listOf(name, last, all).withIndex()) {
                    text(line, value, 15, color).apply {
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        if (i > 0) gravity = Gravity.END
                        else typeface = android.graphics.Typeface.DEFAULT_BOLD
                    }
                }
            }
            line("판정", "최근", "누적", R.color.settings_secondary)
            for (grade in grades) {
                val n = stats.recent(grade)
                line(grade.name, "%,d".format(n), "%,d".format(stats.lifetime(grade)), R.color.settings_ink)
                ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = hits.toInt()
                    progress = n.toInt()
                    progressTintList = ColorStateList.valueOf(grade.color)
                    card.addView(this, -1, dp(5))
                }
            }
        }
        text(card, "‘한’과 ‘과’는 각각 3타예요. 공백과 영문은 세지 않고 ${RhythmScore.PAUSE_MS / 1000}초 이상 쉰 시간은 빼요. 점수판을 켜면 입력 내용 없이 숫자만 기기에 저장해요.", 13, R.color.settings_secondary)
            .setPadding(0, dp(12), 0, 0)
    }

    private fun fitSettings() {
        val hand = prefs.calibrationHand()
        val hands = listOf(AnglePreset.LEFT, AnglePreset.BOTH, AnglePreset.RIGHT)
        val review = currentReview()
        val panel = settingGroup(page)
        settingRow(panel, "입력에 쓰는 손", hand.label, kind = RowKind.CHOOSE) {
            choices("입력에 쓰는 손", hands.map { it.label }, hands.indexOf(hand)) { index ->
                if (hands[index] != hand) {
                    prefs.edit().putString("anglePreset", hands[index].name).apply()
                    render()
                }
            }
        }
        groupTitle(page, "${profileName(keyboardProfile)} · ${if (review.applied) "보정 적용 중" else "기본값"}")
        text(page, "평소처럼 문장을 입력하면 누르는 위치와 긋는 습관을 분석해요. 결과를 보고 적용할 수 있어요.", 16)
        fun measure(results: Boolean) {
            startActivity(android.content.Intent(this, PracticeActivity::class.java)
                .putExtra("guidedProfile", keyboardProfile).putExtra("reviewHand", hand.name)
                .putExtra("showResult", results))
        }
        button(page, "보정 시작하기") { withKeyboard { measure(false) } }.apply {
            gravity = Gravity.CENTER
            backgroundTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.settings_ink))
            setTextColor(getColor(R.color.settings_surface))
        }
        if (review.trial.count > 0 || review.trial.contactCount > 0) {
            settingRow(page, "측정 결과 보기", "${hand.label} · ${profileName(keyboardProfile)}") { withKeyboard { measure(true) } }
        }
        groupTitle(page, "정밀 보정")
        val tools = settingGroup(page)
        settingRow(tools, "방향 지정 측정", "자음별로 긋기 방향 확인") { withKeyboard {
            startActivity(android.content.Intent(this, PracticeActivity::class.java).putExtra("directionCheck", true))
        } }
        settingRow(tools, "직접 조절", "긋기 방향과 길이") {
            startActivity(android.content.Intent(this, MoaSettingsActivity::class.java))
        }
        settingRow(tools, "자세한 분석 보기", "타점 지도와 개별 키 측정") {
            startActivity(android.content.Intent(this, PracticeActivity::class.java)
                .putExtra("showResult", true).putExtra("ordinarySource", false))
        }
    }

    private fun chooseScope() {
        val panel = column().apply { setPadding(dp(16), 0, dp(16), 0) }
        fun group(title: String, labels: List<String>, selected: Int): RadioGroup {
            text(panel, title, 15)
            return RadioGroup(this).apply {
                orientation = RadioGroup.HORIZONTAL
                labels.forEachIndexed { i, name -> addView(RadioButton(this@SettingsActivity).apply {
                    id = View.generateViewId()
                    text = name
                    minHeight = dp(48)
                    isChecked = i == selected
                }) }
                panel.addView(this)
            }
        }
        val hands = listOf(AnglePreset.BOTH, AnglePreset.LEFT, AnglePreset.RIGHT)
        val source = group("기록 출처", listOf("측정 문장", "평소 입력"), if (dailySource()) 1 else 0)
        val hand = group("손", hands.map { it.label }, hands.indexOf(handScope))
        val display = group("화면", listOf("커버", "펼친 화면"), if (displayScope == "wide") 1 else 0)
        fun index(group: RadioGroup) = group.indexOfChild(group.findViewById(group.checkedRadioButtonId))
        AlertDialog.Builder(this).setTitle("보정 기준").setView(ScrollView(this).apply { addView(panel) })
            .setNegativeButton("취소", null).setPositiveButton("보기") { _, _ ->
                viewedProfile = if (index(display) == 1) "wide" else "compact"
                viewedHand = hands[index(hand)]
                ordinarySource = index(source) == 1
                render()
            }.show()
    }

    private fun openResults() {
        startActivity(android.content.Intent(this, PracticeActivity::class.java).putExtra("showResult", true)
            .putExtra("reviewHand", handScope.name).putExtra("ordinarySource", dailySource()))
    }

    private fun sampleField(display: String = keyboardProfile, trialLanguage: String = "ko") = EditText(this).apply {
        hint = "키보드 시험 입력"
        minHeight = dp(48)
        maxLines = 3
        imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        getInputExtras(true).apply {
            putString(TRIAL_PROFILE, display)
            putString(TRIAL_LANGUAGE, trialLanguage)
        }
        setText(sampleText)
        setSelection(length())
        doAfterTextChanged { sampleText = it.toString() }
    }

    private fun tryKeyboard() {
        val input = sampleField(profile, language)
        val dialog = AlertDialog.Builder(this).setView(input)
            .setPositiveButton("편집으로 돌아가기", null).create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.show()
        input.requestFocus()
        input.post { manager.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) }
    }

    private fun openEditor(lang: String, key: Int = View.NO_ID) {
        language = lang
        selected = key
        undo = null
        editor = true
        render()
    }

    private fun renderEditor(shell: LinearLayout) {
        val position = prefs.boardPosition(profile, language)
        val screen = profileName(profile)
        val lang = if (language == "ko") "한글" else "영문"
        pageTitle(page, "$lang 자판 편집", back = true)
        page.addView(TextView(this).apply {
            text = "편집 대상 · $screen  /  변경사항 자동 저장"
            setTextColor(getColor(R.color.settings_secondary))
            setPadding(dp(4), 0, dp(4), dp(8))
        })
        currentScreenShortcut(page)
        val toolbar = row(page)
        button(toolbar, "키 목록") {
            val keys = preview.keys.filter { it.visibility == View.VISIBLE }.toList()
            choices("편집할 키", keys.map { it.defaultLabel }, keys.indexOfFirst { it.id == selected }) { edit(keys[it]) }
        }.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        button(toolbar, "시험 입력") { withKeyboard { tryKeyboard() } }
            .layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        undoButton = button(page, "마지막 변경 되돌리기", action = ::restoreEdit).apply {
            isEnabled = undo != null
            alpha = if (isEnabled) 1f else .45f
        }
        val boardControls = column()
        page.addView(boardControls)
        val positions = BoardPosition.entries
        button(boardControls, "자판 배치 · ${position.label}") {
            choices("키보드 배치", positions.map { it.label }, position.ordinal) {
                rememberBoardSetting("position.$profile.$language")
                prefs.edit().putString("position.$profile.$language", positions[it].name).apply()
                render()
            }
        }
        fun boardSlider(title: String, key: String, initial: Int, range: IntRange) {
            val label = heading(boardControls, "$title   ${initial}%").apply { textSize = 15f }
            boardControls.addView(SeekBar(this).apply {
                minimumHeight = dp(48)
                min = range.first
                max = range.last
                progress = initial
                contentDescription = title
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    private var tracking = false
                    override fun onProgressChanged(bar: SeekBar, n: Int, user: Boolean) {
                        if (!user) return
                        if (!tracking) rememberBoardSetting(key)
                        prefs.edit().putInt(key, n).apply()
                        label.text = "$title   ${n}%"
                        preview.requestLayout()
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) {
                        tracking = true
                        rememberBoardSetting(key)
                    }
                    override fun onStopTrackingTouch(bar: SeekBar) { tracking = false }
                })
            })
        }
        val ctx = keyboardContext(this)
        val keyboard = ctx.inflateKeyboard()
        val frame = keyboard.keyboardFrameLayout
        frame.showControls = false
        frame.layoutParams.height = keyboardHeightPx(profile)
        preview = LayoutInflater.from(ctx).inflate(if (language == "ko") R.layout.open_moa_view else R.layout.querty_view, frame, false) as KeyLayout
        preview.profile = profile
        frame.setKeyboardView(preview)
        shell.addView(keyboard.root, -1, -2)

        if (profile == "wide" && language == "en" && position == BoardPosition.SPLIT) {
            boardSlider("분할 키 너비", SPLIT_ENGLISH_WIDTH, prefs.splitEnglishWidth, splitEnglishWidthRange)
            val size = text(boardControls, "", 14, R.color.settings_secondary)
            preview.findViewById<View>(R.id.qKey).addOnLayoutChangeListener { key, _, _, _, _, _, _, _, _ ->
                val density = resources.displayMetrics.density
                size.text = "Q 키 ${(key.width / density).roundToInt()} × ${(key.height / density).roundToInt()}dp · " +
                    "높이가 기준이에요. 자판 너비와 분할 간격에 맞춰 최대 폭이 제한돼요."
            }
        }
        boardSlider("자판 전체 너비", boardWidthKey(profile, language, position), boardWidth(profile, language, position), 30..100)
        if (position == BoardPosition.RIGHT || position == BoardPosition.LEFT)
            boardSlider("가장자리 여백", "boardMargin.$profile.$language", prefs.boardMargin(profile, language), 0..25)
        if (position == BoardPosition.SPLIT)
            boardSlider("분할 간격", "splitGap.$profile.$language", prefs.splitGap(profile, language), 4..42)
        boardOptions = boardControls
        controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(controls)
        preview.keys.forEach { key ->
            key.editing = true
            key.refresh()
            key.setOnClickListener { edit(key) }
            bindDrag(key)
        }
        val key = preview.keys.firstOrNull { it.id == selected }
        if (key == null) heading(controls, "아래 자판에서 키를 선택하세요") else edit(key)
    }

    private fun bindDrag(key: EditableKey) {
        var startX = 0f
        var startY = 0f
        var originalX = 0
        var originalY = 0
        var originalWidth = 100
        var startWidth = 1
        var resize = false
        var dragging = false
        key.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    originalWidth = key.dimension(KeyDimension.WIDTH)
                    startWidth = key.width
                    resize = key.id == selected && event.x >= key.width * .72f
                    originalX = key.dimension(KeyDimension.X)
                    originalY = key.dimension(KeyDimension.Y)
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY
                    if (!dragging && kotlin.math.hypot(dx, dy) > ViewConfiguration.get(this).scaledTouchSlop) {
                        dragging = true
                        remember(key)
                        edit(key)
                    }
                    if (dragging) {
                        val density = resources.displayMetrics.density
                        val x = (originalX + dx/density).roundToInt().coerceIn(KeyDimension.X.min, KeyDimension.X.max)
                        val y = (originalY + dy/density).roundToInt().coerceIn(KeyDimension.Y.min, KeyDimension.Y.max)
                        if (resize) {
                            val size = (originalWidth * (1 + dx / startWidth)).roundToInt()
                                .coerceIn(KeyDimension.WIDTH.min, KeyDimension.WIDTH.max)
                            prefs.edit().putInt(key.geometryPrefix + KeyDimension.WIDTH.name, size).apply()
                        } else prefs.edit().putInt(key.geometryPrefix + KeyDimension.X.name, x)
                            .putInt(key.geometryPrefix + KeyDimension.Y.name, y).apply()
                        preview.requestLayout()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> { if (dragging) edit(key) else key.performClick(); true }
                MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        prefs.edit().putInt(key.geometryPrefix + KeyDimension.WIDTH.name, originalWidth)
                            .putInt(key.geometryPrefix + KeyDimension.X.name, originalX)
                            .putInt(key.geometryPrefix + KeyDimension.Y.name, originalY).apply()
                        preview.requestLayout()
                        edit(key)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun showStatistics() {
        val stats = InputStatistics(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        panel.addView(TextView(this).apply {
            text = "한글 자판에서 누른 위치와 긋기 방향을 집계합니다. 입력을 지운 직후 비슷한 키를 다시 누르면 수정 후보로 셉니다. 홑받침은 조합·확정한 음절과 고쳐 쓴 음절 쌍의 횟수를 저장합니다."
        })
        val totals = stats.totals()
        val dialog = AlertDialog.Builder(this).setTitle("타점 기록")
            .setView(ScrollView(this).apply { addView(panel) }).setPositiveButton("닫기", null).create()
        val screen = profileName(keyboardProfile)
        val map = KeyboardThumbnail(keyboardContext(this), R.layout.open_moa_view, keyboardProfile)
        val keys = map.board.keys.associateBy { it.defaultLabel }
        // The persisted label is owned by InputStatistics. Only show pairs of physical keys.
        val prefix = InputStatistics.correctionPrefix(keyboardProfile)
        val pair = totals.firstOrNull { entry ->
            entry.key.startsWith(prefix) && entry.key.substringAfterLast(" → ", "") in keys
        }
        if (pair != null) {
            val source = pair.key.removePrefix(prefix).substringBefore(" ")
            val target = pair.key.substringAfterLast(" → ")
            keys[source]?.foreground = surface(0x558e333a, 0xffed7e86.toInt())
            keys[target]?.foreground = surface(0x55305091, accent)
            heading(panel, "자주 고쳐 누른 키")
            panel.addView(map, -1, dp(160))
            panel.addView(TextView(this).apply { text = "$screen · $source → $target · ${pair.value}회" })
            val actions = row(panel)
            for (label in listOf(source, target).distinct()) {
                val key = keys[label] ?: continue
                button(actions, "$label 키 편집") {
                    dialog.dismiss()
                    profile = keyboardProfile
                    openEditor("ko", key.id)
                }
            }
        }
        panel.addView(TextView(this).apply {
            setPadding(0, dp(12), 0, 0)
            text = if (totals.isEmpty()) "저장된 타점 ${stats.recordedTouches()}회 · 추가 집계 없음" else totals.joinToString("\n") { "${it.key}   ${it.value}회" }
        })
        dialog.show()
    }

    private fun geometrySettings(key: EditableKey) = KeyDimension.entries.map { key.geometryPrefix + it.name }
    private fun actionSettings(key: EditableKey) = listOf("tap.text", "tap.function", "hold.text", "hold.function")
        .map { "${key.keyId}.$it" }

    private fun rememberBoardSetting(name: String) = rememberValues(listOf(name), View.NO_ID)
    private fun remember(key: EditableKey) = rememberValues(geometrySettings(key) + actionSettings(key), key.id)

    private fun rememberValues(names: List<String>, keyId: Int) {
        undo = snapshot(names)
        undoKey = keyId
        undoButton?.apply { isEnabled = true; alpha = 1f }
    }

    private fun restoreEdit() {
        restoreValues(undo ?: return)
        selected = undoKey
        undo = null
        render()
    }

    private fun edit(key: EditableKey) {
        selected = key.id
        preview.keys.forEach {
            it.isSelected = it == key
            it.foreground = if (it == key) surface(0, accent) else null
        }
        controls.removeAllViews()
        val header = row(controls)
        heading(header, "${key.defaultLabel} 키").layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        boardOptions.visibility = View.GONE
        heading(controls, "키 동작 · 두 화면에 적용").apply { textSize = 15f }
        for ((press, labelText) in listOf("tap" to "탭", "hold" to "길게 누르기")) {
            button(controls, "$labelText · ${key.assignmentLabel(press) ?: "기본 동작"}") { assign(key, press) }
        }
        fun restore(names: List<String>) {
            rememberValues(names, key.id)
            val changes = prefs.edit()
            names.forEach(changes::remove)
            changes.apply()
            key.refresh()
            preview.requestLayout()
            edit(key)
        }
        button(controls, "키 동작 복원 · 두 화면") { restore(actionSettings(key)) }
        val consonant = key.defaultLabel
        if (language == "ko" && consonant.length == 1 && consonant[0] in SentenceReview.CONSONANTS) {
            val hand = prefs.calibrationHand()
            val scope = "$profile.$hand"
            val name = "returnDistance.$scope.$consonant"
            val outward = keyDistancePx(profile, consonant, hand)
            val current = (keyReturnDistancePx(profile, consonant, hand, outward) / resources.displayMetrics.density).roundToInt()
            val saved = prefs.getInt(name, current)
            val status = if (prefs.lengthEnabled(scope)) "${saved}dp" else "길이 보정 꺼짐"
            val title = "${profileName(profile)} · ${hand.label} · $consonant 되돌림 길이"
            button(controls, "$title · $status") {
                editLength(title, saved) { value ->
                    rememberValues(listOf(name), key.id)
                    prefs.edit().putInt(name, value).apply()
                    edit(key)
                }
            }
            if (prefs.contains(name)) button(controls, "$consonant 되돌림 길이 해제") { restore(listOf(name)) }
        }
        heading(controls, "크기와 위치 · ${profileName(profile)}").apply { textSize = 15f }
        val sizeLabel = TextView(this)
        controls.addView(sizeLabel)
        fun showSize() {
            val density = resources.displayMetrics.density
            sizeLabel.text = "실제 터치 영역   ${(key.width / density).roundToInt()} × ${(key.height / density).roundToInt()} dp"
        }
        showSize()
        key.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                if (sizeLabel.parent == null) key.removeOnLayoutChangeListener(this) else showSize()
            }
        })
        controls.addView(TextView(this).apply {
            text = "선택한 키의 오른쪽 가장자리를 끌어 너비를 조절하세요."
            setPadding(0, dp(4), 0, dp(6))
        })
        val chooser = Spinner(this)
        val fields = KeyDimension.values()
        chooser.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, fields.map { it.label })
        chooser.setSelection(field.ordinal)
        controls.addView(chooser, -1, dp(48))
        val strip = row(controls)
        val label = TextView(this).apply { gravity = Gravity.CENTER }
        val bar = SeekBar(this)
        fun update(n: Int) {
            prefs.edit().putInt(key.geometryPrefix + field.name, n).apply()
            label.text = "$n${field.unit}"
            key.refresh()
            preview.requestLayout()
        }
        val smaller = button(strip, "−") { remember(key); bar.progress = (bar.progress - 1).coerceAtLeast(bar.min); update(bar.progress) }
        strip.addView(bar, LinearLayout.LayoutParams(0, dp(48), 1f))
        val bigger = button(strip, "+") { remember(key); bar.progress = (bar.progress + 1).coerceAtMost(bar.max); update(bar.progress) }
        controls.addView(label)
        fun showField() {
            bar.min = field.min
            bar.max = field.max
            bar.progress = key.dimension(field)
            smaller.contentDescription = "${field.label} 줄이기"
            bigger.contentDescription = "${field.label} 늘리기"
            bar.contentDescription = field.label
            label.text = "${bar.progress}${field.unit}"
        }
        showField()
        chooser.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                field = fields[pos]
                showField()
            }
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, n: Int, user: Boolean) { if (user) update(n) }
            override fun onStartTrackingTouch(bar: SeekBar) { remember(key) }
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
        button(controls, "이 화면의 크기·위치·글자 크기 복원") { restore(geometrySettings(key)) }
        button(controls, "키 선택 해제") { selected = View.NO_ID; render() }
    }

    private fun palette(select: (String) -> Unit) {
        val categories = mapOf(
            "숫자" to "1234567890①②③④⑤⑥⑦⑧⑨⑩½⅓¼¾",
            "문자" to "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz",
            "기호" to "!@#$%&*()[]{}<>+=~^/?₩€£★♡♥→←↑↓"
        )
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tabs = row(panel)
        val grid = GridView(this).apply { numColumns = 6; stretchMode = GridView.STRETCH_COLUMN_WIDTH }
        panel.addView(grid, -1, dp(220))
        val dialog = AlertDialog.Builder(this).setTitle("문자 팔레트").setView(panel).setNegativeButton("닫기", null).create()
        fun show(chars: String) {
            val items = chars.map { it.toString() }
            grid.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, items)
            grid.setOnItemClickListener { _, _, index, _ -> select(items[index]); dialog.dismiss() }
        }
        for ((title, chars) in categories) button(tabs, title) { show(chars) }
        show(categories.values.first())
        dialog.show()
    }

    private fun assign(key: EditableKey, press: String) {
        val prefix = "${key.keyId}.$press"
        val functions = assignableFunctions.keys.toList()
        fun save(text: String?, action: String?) {
            remember(key)
            prefs.edit().putString("$prefix.text", text).putString("$prefix.function", action).apply()
            key.refresh()
            edit(key)
        }
        val options = listOf("기본 동작", "문자 또는 문구", "문자 팔레트") + assignableFunctions.values
        val action = prefs.getString("$prefix.function", null)
        val current = if (action != null) functions.indexOfFirst { it.name == action } + 3
            else if (prefs.contains("$prefix.text")) 1 else 0
        choices(if (press == "hold") "길게 누르기 동작" else "탭 동작", options, current) {
            when (it) {
                0 -> save(null, null)
                1 -> {
                    val input = EditText(this).apply { setText(prefs.getString("$prefix.text", "")); hint = "입력할 문구" }
                    AlertDialog.Builder(this).setTitle("문자 또는 문구").setView(input)
                        .setPositiveButton("저장") { _, _ -> save(input.text.toString().ifEmpty { null }, null) }
                        .setNegativeButton("취소", null).show()
                }
                2 -> palette { text -> save(text, null) }
                else -> save(null, functions[it - 3].name)
            }
        }
    }
}
