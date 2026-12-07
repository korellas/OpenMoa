package pe.aioo.openmoa

import android.app.AlertDialog
import android.content.ComponentName
import android.os.Bundle
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import pe.aioo.openmoa.view.KeyboardThumbnail
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import pe.aioo.openmoa.config.*
import pe.aioo.openmoa.stats.SentenceMeasurements
import pe.aioo.openmoa.view.ContactBoard
import pe.aioo.openmoa.stats.InputStatistics
import pe.aioo.openmoa.view.EditableKey
import pe.aioo.openmoa.view.KeyLayout
import kotlin.math.roundToInt

class SettingsActivity : KeyboardSettingsScreen() {
    companion object {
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
    private enum class Section(val title: String, val summary: String, val shortcut: String) {
        INPUT("입력 옵션", "자동 대문자, 길게 누르기, 입력 미리보기", "입력"),
        BOARD("자판 편집", "한글·영문 키, 배치와 높이", "자판"),
        THEME("테마", "자판 모양과 색상", "테마"),
        CLIPS("클립보드", "기록 저장 및 삭제", "클립보드"),
        ACCURACY("입력 보정 및 통계", "사용 중인 보정, 입력 기록과 측정", "보정")
    }
    private var section = Section.ACCURACY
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
        section = Section.entries.find { it.name == state?.getString("section") } ?: Section.ACCURACY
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
        out.putString("section", section.name)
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

    private fun button(parent: LinearLayout, label: String, icon: Int = 0, action: () -> Unit): Button {
        val item = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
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
        cornerRadius = dp(20).toFloat()
        setColor(fill)
        if (stroke != 0) setStroke(dp(2), stroke)
    }

    private fun row(parent: LinearLayout) = LinearLayout(this).also { parent.addView(it, -1, -2) }

    private fun card(parent: LinearLayout, title: String, thumb: KeyboardThumbnail, active: Boolean, open: () -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = surface(getColor(R.color.settings_surface), if (active) accent else getColor(R.color.settings_border))
            elevation = dp(2).toFloat()
            contentDescription = title
            isSelected = active
            isFocusable = true
            setOnClickListener { open() }
        }
        parent.addView(card, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        card.addView(thumb, -1, -2)
        card.addView(TextView(this).apply {
            text = title
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
            setTextColor(if (active) accent else getColor(R.color.settings_ink))
        })
    }

    private val wide get() = resources.configuration.screenWidthDp >= 600

    private fun rememberScroll() {
        for ((key, view) in scrollViews) scrollPositions.putInt(key, view.scrollY)
    }

    private fun backToParent() {
        when {
            themeEditor != null -> themeEditor = null
            editor -> editor = false
            else -> return
        }
        render()
    }

    private fun showThemeEditor(draft: Bundle? = null) {
        rememberScroll()
        scrollViews.clear()
        setupPanel = null
        val view = KeyboardThemeEditor(this, draft, ::backToParent)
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
            textSize = 26f
            isAccessibilityHeading = true
        }
    }

    private fun settingGroup(parent: LinearLayout): LinearLayout = column().also {
        it.background = surface(getColor(R.color.settings_surface))
        it.clipToOutline = true
        parent.addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
    }

    private fun settingRow(parent: LinearLayout, title: String, summary: String, active: Boolean = false, action: () -> Unit) {
        val item = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPadding(dp(16), dp(10), dp(12), dp(10))
            isFocusable = true
            isSelected = active
            setBackgroundColor(getColor(if (active) R.color.settings_accent_soft else R.color.settings_surface))
            foreground = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(getColor(R.color.settings_accent_soft)), null, null)
            setOnClickListener { action() }
        }
        val labels = column()
        item.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        labels.addView(TextView(this).apply {
            text = title
            textSize = 17f
            setTextColor(getColor(if (active) R.color.settings_accent else R.color.settings_ink))
        })
        labels.addView(TextView(this).apply {
            text = summary
            textSize = 14f
            setTextColor(getColor(R.color.settings_secondary))
        })
        item.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            rotation = 180f
            imageTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.settings_secondary))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, dp(20), dp(20))
        parent.addView(item, -1, -2)
    }

    private fun toggle(parent: LinearLayout, title: String, value: Boolean, change: (Boolean) -> Unit) {
        parent.addView(Switch(this).apply {
            text = title
            textSize = 16f
            minHeight = dp(56)
            setPadding(dp(16), dp(6), dp(16), dp(6))
            isChecked = value
            setOnCheckedChangeListener { _, on -> change(on) }
        }, -1, -2)
    }

    private val manager get() = getSystemService(InputMethodManager::class.java)
    private val component get() = ComponentName(this, OpenMoaIME::class.java)
    private fun selectedIme() = manager.currentInputMethodInfo?.component == component
    private fun enabledIme() = manager.enabledInputMethodList.any { it.component == component }

    override fun onRestart() {
        super.onRestart()
        if ((!wide || section == Section.ACCURACY) && !editor && themeEditor == null) render()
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
        val selected = selectedIme()
        val label = when {
            selected -> "키보드 시험 입력"
            enabledIme() -> "한획 키보드 선택"
            else -> "한획 키보드 켜기"
        }
        if (lastSetupLabel == label) return
        lastSetupLabel = label
        panel.removeAllViews()
        val summary = when {
            selected -> "한획 사용 중 · 한글 입력해 보기"
            enabledIme() -> "사용할 키보드에서 한획을 선택하세요"
            else -> "시스템 키보드 목록에서 한획을 켜세요"
        }
        settingRow(panel, label, summary) { withKeyboard { tryKeyboard(firstLetter = true) } }
    }

    private fun render() {
        rememberScroll()
        scrollViews.clear()
        setupPanel = null
        lastSetupLabel = null
        handlePageBack(editor, ::backToParent)
        val shell = column().apply { isFocusableInTouchMode = true }
        setContentView(shell)
        if (editor) {
            page = pane(shell, "editor.$profile.$language", -1, 0, 1f)
            renderEditor(shell)
            return
        }
        if (wide) shell.orientation = LinearLayout.HORIZONTAL
        val home = pane(shell, "home", if (wide) dp(248) else -1, if (wide) -1 else 0, if (wide) 0f else 1f)
        pageTitle(home, "한획 설정")
        setupPanel = settingGroup(home)
        refreshSetup()
        if (wide) {
            val list = settingGroup(home)
            for (entry in Section.entries) {
                settingRow(list, entry.title, entry.summary, entry == section) {
                    section = entry
                    render()
                }
            }
            page = pane(shell, section.name, 0, -1, 1f)
            pageTitle(page, section.title)
            if (section == Section.ACCURACY) touchOverview()
            sectionContent(section)
        } else {
            page = home
            val anchors = mutableMapOf("지도" to touchOverview())
            for (entry in Section.entries) {
                anchors[entry.shortcut] = heading(page, entry.title)
                sectionContent(entry)
            }
            val bar = HorizontalScrollView(this).apply { isFillViewport = true }
            shell.addView(bar, -1, -2)
            val links = LinearLayout(this)
            bar.addView(links)
            var highlight: android.animation.ObjectAnimator? = null
            for ((name, target) in anchors) {
                val link = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                    text = name
                    textSize = 14f
                    minWidth = dp(48)
                    minimumWidth = dp(48)
                    minHeight = dp(48)
                    setPadding(dp(6), 0, dp(6), 0)
                    contentDescription = "$name 바로가기"
                    setOnClickListener {
                        scrollViews.getValue("home").scrollTo(0, if (name == "지도") 0 else target.top)
                        highlight?.end()
                        highlight = android.animation.ObjectAnimator.ofArgb(target, "textColor",
                            accent, accent, target.currentTextColor).apply {
                            duration = 1200
                            start()
                        }
                        target.announceForAccessibility(target.text)
                    }
                }
                links.addView(link, LinearLayout.LayoutParams(-2, -2, 1f))
            }
        }
    }

    private fun sectionContent(entry: Section) {
        when (entry) {
            Section.INPUT -> inputOptions()
            Section.BOARD -> boardSettings()
            Section.THEME -> themeSettings()
            Section.CLIPS -> clipboardSettings()
            Section.ACCURACY -> accuracySettings()
        }
    }

    private fun touchOverview(): TextView {
        val display = keyboardProfile
        val hand = prefs.calibrationHand()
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
        val title = heading(page, "현재 적용된 경계")
        page.addView(TextView(this).apply { text = "$source 적용 중 · ${profileName(display)} · 보정 손 ${hand.label}" +
            (if (board.usingDeleteEdge && source != "지우기 경계") " · 지우기 경계 보정 중" else "") })
        val ordinary = map.ordinaryCount()
        val measured = map.plottedCount
        map.ordinary = ordinarySource ?: (ordinary > 0 || measured == 0)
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
        if (board.supportsDeleteCheck) {
            if (board.usingDeleteEdge) button(page, "지우기 경계 보정 해제") {
                prefs.edit().remove(board.deleteEdgePref).apply()
                render()
            } else button(page, "지우기와 ㅣ 경계 확인") { withKeyboard {
                startActivity(android.content.Intent(this, PracticeActivity::class.java).putExtra("deleteEdgeCheck", true))
            } }
        }
        if (board.codaBoundaries.isNotEmpty()) toggle(page, "홑받침 판정 경계 보기", false) {
            map.codaMode = it
            allKeys.visibility = View.GONE
            map.clearSelection()
            hint.text = legend()
        }
        toggle(page, "평소 입력 통계 수집", prefs.getBoolean("statistics", false)) {
            prefs.edit().putBoolean("statistics", it).apply()
        }
        button(page, "측정 결과와 보정 조정") {
            startActivity(android.content.Intent(this, PracticeActivity::class.java)
                .putExtra("showResult", true).putExtra("showMapDetails", true).putExtra("ordinarySource", map.ordinary))
        }
        return title
    }

    private fun inputOptions() {
        val group = settingGroup(page)
        toggle(group, "영문 자동 대문자", prefs.englishAutoCapitalization) { prefs.englishAutoCapitalization = it }
        toggle(group, "입력 팝업 미리보기", prefs.getBoolean("gesturePreview", true)) {
            prefs.edit().putBoolean("gesturePreview", it).apply()
        }
        val options = holdDelays.map { if (it == 0) "시스템 설정" else "${it} ms" }
        fun index() = holdDelays.indexOf(prefs.getInt("holdDelayMs", 0)).coerceAtLeast(0)
        lateinit var delay: Button
        delay = button(group, "길게 누르기 · ${options[index()]}") {
            choices("길게 누르는 시간", options, index()) {
                prefs.edit().putInt("holdDelayMs", holdDelays[it]).apply()
                delay.text = "길게 누르기 · ${options[it]}"
            }
        }
        button(page, "사용 중인 키보드 변경") { manager.showInputMethodPicker() }
    }

    private fun profileName(value: String) = if (value == "wide") "펼친 화면" else "커버 · 일반 화면"

    private fun currentScreenShortcut(parent: LinearLayout) {
        if (profile != keyboardProfile) {
            button(parent, "현재 화면 편집 · ${profileName(keyboardProfile)}") {
                undo = null
                profile = keyboardProfile
                render()
            }
        }
    }

    private fun boardSettings() {
        val profiles = listOf("compact", "wide")
        button(page, "편집 대상 · ${profileName(profile)}") {
            choices("편집할 화면", profiles.map(::profileName), profiles.indexOf(profile)) {
                profile = profiles[it]
                render()
            }
        }
        currentScreenShortcut(page)
        val boards = settingGroup(page)
        settingRow(boards, "한글 자판", "자음·모음 키와 배치") { openEditor("ko") }
        settingRow(boards, "영문 자판", "알파벳·숫자 키와 배치") { openEditor("en") }
        val numberPositions = listOf(null, BoardPosition.LEFT, BoardPosition.RIGHT)
        val defaultLabel = if (profile == "wide") "한글 자판 따름" else "전체 폭"
        val labels = numberPositions.map { it?.label ?: defaultLabel }
        val selectedPosition = numberPositions.indexOf(prefs.numberPosition(profile))
        settingRow(boards, "숫자패드 위치", labels[selectedPosition]) {
            choices("숫자패드 위치", labels, selectedPosition) {
                prefs.edit().putString("numberPosition.$profile", numberPositions[it]?.name).apply()
                render()
            }
        }
        val heights = listOf(240, 280, 320)
        val names = listOf("낮게", "표준", "높게")
        val index = heights.indexOf(prefs.getInt("heightDp.$profile", if (profile == "wide") 320 else 280)).coerceAtLeast(0)
        val label = if (profile != "wide" && originalBoardProportions && !prefs.contains("heightDp.$profile")) "기존 높이" else names[index]
        button(page, "자판 높이 · $label") {
            choices("자판 높이", names, index) {
                prefs.edit().putInt("heightDp.$profile", heights[it]).apply()
                render()
            }
        }
        toggle(page, "키 위 숫자 힌트", prefs.getBoolean("numberHints", true)) {
            prefs.edit().putBoolean("numberHints", it).apply()
        }
    }

    private fun themeSettings() {
        val custom = prefs.getBoolean("customTheme", false)
        val system = prefs.getBoolean("systemTheme", false)
        val paper = prefs.getBoolean("paperTheme", false)
        val theme = if (custom) "사용자 색상" else if (paper) "한지" else if (system) "시스템 색상" else "먹"
        heading(page, "현재 테마 · $theme")
        val first = row(page)
        val second = row(page)
        for (name in listOf("먹", "한지", "시스템 색상")) {
            val ctx = if (name == "한지") android.view.ContextThemeWrapper(this, R.style.Theme_OpenMoa_Paper)
                else keyboardContext(this, name == "시스템 색상")
            card(if (name == "시스템 색상") second else first, name,
                KeyboardThumbnail(ctx, R.layout.open_moa_view, profile), theme == name) {
                prefs.edit().putBoolean("customTheme", false).putBoolean("paperTheme", name == "한지")
                    .putBoolean("systemTheme", name == "시스템 색상").apply()
                render()
            }
        }
        card(second, "사용자 색상", KeyboardThumbnail(customKeyboardContext(this, savedKeyboardColors()),
            R.layout.open_moa_view, profile), custom) { showThemeEditor() }
    }

    private fun clipboardSettings() {
        val clips = ClipboardHistory(this)
        toggle(settingGroup(page), "클립보드 기록 저장", clips.enabled) { clips.enabled = it }
        settingRow(page, "저장한 기록 비우기", "고정한 문구와 사진 포함") {
            AlertDialog.Builder(this).setMessage("고정한 항목을 포함해 키보드에 저장된 클립보드 기록을 모두 지울까요?")
                .setNegativeButton("취소", null).setPositiveButton("모두 지우기") { _, _ -> clips.clear() }.show()
        }
    }

    private fun accuracySettings() {
        val settings = settingGroup(page)
        settingRow(settings, "입력 손과 수동 보정", "긋기 방향과 길이 조절") {
            startActivity(android.content.Intent(this, MoaSettingsActivity::class.java))
        }
        heading(page, "평소 입력 기록")
        val history = settingGroup(page)
        settingRow(history, "기록 보기", "저장된 타점 ${InputStatistics(this).recordedTouches()}회 · 모든 화면") { showStatistics() }
        heading(page, "측정")
        val practice = settingGroup(page)
        settingRow(practice, "문장으로 측정", "제시문과 실제 입력 비교") { withKeyboard {
            startActivity(android.content.Intent(this, PracticeActivity::class.java))
        } }
        settingRow(practice, "방향 지정 측정", "자음별 긋기 방향 연습") { withKeyboard {
            startActivity(android.content.Intent(this, PracticeActivity::class.java).putExtra("directionCheck", true))
        } }
    }

    private fun sampleField() = EditText(this).apply {
        hint = "키보드 시험 입력"
        minHeight = dp(48)
        maxLines = 3
        setText(sampleText)
        setSelection(length())
        doAfterTextChanged { sampleText = it.toString() }
    }

    private fun tryKeyboard(firstLetter: Boolean = false) {
        val input = sampleField().apply {
            imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            getInputExtras(true).apply {
                putString(TRIAL_PROFILE, if (firstLetter) keyboardProfile else profile)
                putString(TRIAL_LANGUAGE, if (firstLetter) "ko" else language)
            }
        }
        val dialog = AlertDialog.Builder(this).setView(input)
            .apply { if (firstLetter) setTitle("한글 시험 입력").setMessage("ㄱ을 누른 채 오른쪽으로 그어 ‘가’를 입력해 보세요.") }
            .setPositiveButton(if (firstLetter) "닫기" else "편집으로 돌아가기", null).create()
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
        fun boardSlider(title: String, name: String, initial: Int, range: IntRange) {
            val label = heading(boardControls, "$title   ${initial}%").apply { textSize = 15f }
            boardControls.addView(SeekBar(this).apply {
                minimumHeight = dp(48)
                min = range.first
                max = range.last
                progress = initial
                contentDescription = title
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, n: Int, user: Boolean) {
                        if (!user) return
                        prefs.edit().putInt("$name.$profile.$language", n).apply()
                        label.text = "$title   ${n}%"
                        preview.requestLayout()
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) { rememberBoardSetting("$name.$profile.$language") }
                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            })
        }
        boardSlider("자판 전체 너비", "boardWidth", prefs.boardWidth(profile, language, position), 30..100)
        if (position == BoardPosition.RIGHT || position == BoardPosition.LEFT)
            boardSlider("가장자리 여백", "boardMargin", prefs.boardMargin(profile, language), 0..25)
        if (position == BoardPosition.SPLIT)
            boardSlider("분할 간격", "splitGap", prefs.splitGap(profile, language), 4..42)
        val ctx = keyboardContext(this)
        preview = LayoutInflater.from(ctx).inflate(if (language == "ko") R.layout.open_moa_view else R.layout.querty_view, shell, false) as KeyLayout
        preview.profile = profile
        preview.setBackgroundColor(com.google.android.material.color.MaterialColors.getColor(ctx, R.attr.keyboardBackground, 0))
        shell.addView(preview, -1, keyboardHeightPx(profile))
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
        val dialog = AlertDialog.Builder(this).setTitle("입력 통계")
            .setView(ScrollView(this).apply { addView(panel) }).setPositiveButton("닫기", null).create()
        val screen = profileName(keyboardProfile)
        val map = KeyboardThumbnail(keyboardContext(this), R.layout.open_moa_view, keyboardProfile)
        val keys = map.board.keys.associateBy { it.defaultLabel }
        // The persisted label is owned by InputStatistics. Only show pairs of physical keys.
        val prefix = "$screen / 수정 후보 · "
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
        button(panel, "통계 지우기") {
            AlertDialog.Builder(this).setMessage("이 기기에 저장한 입력 통계를 지울까요?")
                .setNegativeButton("취소", null).setPositiveButton("지우기") { _, _ ->
                    stats.clear()
                    dialog.dismiss()
                    render()
                    showStatistics()
                }.show()
        }
        dialog.show()
    }

    private fun geometrySettings(key: EditableKey) = KeyDimension.entries.map { key.geometryPrefix + it.name }
    private fun actionSettings(key: EditableKey) = listOf("tap.text", "tap.function", "hold.text", "hold.function")
        .map { "${key.keyId}.$it" }

    private fun rememberBoardSetting(name: String) = rememberValues(listOf(name), View.NO_ID)
    private fun remember(key: EditableKey) = rememberValues(geometrySettings(key) + actionSettings(key), key.id)

    private fun rememberValues(names: List<String>, keyId: Int) {
        val values = prefs.all
        undo = Bundle().apply {
            for (name in names) when (val old = values[name]) {
                is Int -> putInt(name, old)
                else -> putString(name, old as? String)
            }
        }
        undoKey = keyId
        undoButton?.apply { isEnabled = true; alpha = 1f }
    }

    private fun restoreEdit() {
        val before = undo ?: return
        val changes = prefs.edit()
        for (name in before.keySet()) when (val old = before.get(name)) {
            is Int -> changes.putInt(name, old)
            is String -> changes.putString(name, old)
            else -> changes.remove(name)
        }
        changes.apply()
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
