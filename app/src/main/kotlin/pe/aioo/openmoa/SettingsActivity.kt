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
    private var themesExpanded = false
    private var homeSection = "자판"
    private var sampleText = ""
    private var themeEditor: KeyboardThemeEditor? = null
    private var editor = false
    private var undo: (() -> Unit)? = null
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
        themesExpanded = state?.getBoolean("themesExpanded") ?: false
        homeSection = state?.getString("homeSection") ?: "자판"
        val draft = state?.getBundle("themeDraft")
        if (draft == null) render() else showThemeEditor(draft)
    }


    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        themeEditor?.let { out.putBundle("themeDraft", it.draftState()) }
        out.putBoolean("themesExpanded", themesExpanded)
        out.putString("homeSection", homeSection)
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

    private fun button(parent: LinearLayout, label: String, icon: Int = 0, action: () -> Unit) {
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

    private fun showThemeEditor(draft: Bundle? = null) {
        val close = { render() }
        handlePageBack(true, close)
        val view = KeyboardThemeEditor(this, draft, close)
        themeEditor = view
        setContentView(view)
    }

    private fun render() {
        themeEditor = null
        handlePageBack(editor) { editor = false; render() }
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusableInTouchMode = true
        }
        setContentView(shell)
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        shell.addView(ScrollView(this).apply { addView(page) }, LinearLayout.LayoutParams(-1, 0, 1f))
        if (editor) {
            renderEditor(shell)
            return
        }
        val wideHome = resources.configuration.screenWidthDp >= 600
        val top = page
        if (wideHome) {
            shell.orientation = LinearLayout.HORIZONTAL
            shell.getChildAt(0).layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
            page = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(16), dp(16), dp(16))
            }
            shell.addView(ScrollView(this).apply { addView(page) }, LinearLayout.LayoutParams(0, -1, 1f))
        }
        heading(top, "한획").apply {
            textSize = 28f
            setPadding(dp(3), dp(16), 0, dp(12))
        }
        val manager = getSystemService(InputMethodManager::class.java)
        val component = ComponentName(this, OpenMoaIME::class.java)
        val enabled = manager.enabledInputMethodList.any { it.component == component }
        val status = if (manager.currentInputMethodInfo?.component == component) "사용 중" else if (enabled) "선택 가능" else "사용 설정 필요"
        button(top, "한획 키보드 · $status") {
            if (enabled) manager.showInputMethodPicker()
            else startActivity(android.content.Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        val sample = sampleField()
        top.addView(sample)
        button(top, "첫 글자 써 보기") {
            val trial = EditText(this).apply { hint = "ㄱ을 누른 채 오른쪽으로 그어 보세요" }
            val guide = AlertDialog.Builder(this).setTitle("ㄱ → 가").setMessage("ㄱ에서 오른쪽으로 그어 손을 떼면 ‘가’가 입력됩니다.")
                .setView(trial).setPositiveButton("완료", null).setNegativeButton("건너뛰기", null).create()
            guide.show()
            guide.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            trial.requestFocus()
            trial.post { manager.showSoftInput(trial, InputMethodManager.SHOW_IMPLICIT) }
        }
        if (wideHome) {
            for (section in listOf("자판", "입력 정확도", "입력 보조"))
                button(top, if (homeSection == section) "$section · 선택됨" else section) { homeSection = section; render() }
        }
        fun section(name: String, build: () -> Unit) {
            if (wideHome && homeSection != name) return
            heading(page, name)
            build()
        }
        section("자판") {
            val profiles = listOf("커버 · 일반 화면", "펼친 화면")
            val wide = if (profile == "wide") 1 else 0
            button(page, "편집할 화면 · ${profiles[wide]}") {
                choices("편집할 화면", profiles, wide) { profile = if (it == 1) "wide" else "compact"; render() }
            }
            val boards = row(page)
            for ((lang, name) in listOf("ko" to "한글", "en" to "영문")) {
                val layout = if (lang == "ko") R.layout.open_moa_view else R.layout.querty_view
                card(boards, "$name 자판 편집", KeyboardThumbnail(keyboardContext(this), layout, profile), false) {
                    openEditor(lang)
                }
            }
            val custom = prefs.getBoolean("customTheme", false)
            val system = prefs.getBoolean("systemTheme", false)
            val paper = prefs.getBoolean("paperTheme", false)
            val themeName = if (custom) "사용자 색상" else if (paper) "한지" else if (system) "시스템 색상" else "먹"
            button(page, "테마 · $themeName") { themesExpanded = !themesExpanded; render() }
            if (themesExpanded) {
                val presetRow = row(page)
                val otherRow = row(page)
                for (name in listOf("먹", "한지", "시스템 색상")) {
                    val ctx = if (name == "한지") android.view.ContextThemeWrapper(this, R.style.Theme_OpenMoa_Paper)
                        else keyboardContext(this, name == "시스템 색상")
                    val active = !custom && name == (if (paper) "한지" else if (system) "시스템 색상" else "먹")
                    card(if (name == "시스템 색상") otherRow else presetRow, name,
                        KeyboardThumbnail(ctx, R.layout.open_moa_view, profile), active) {
                        prefs.edit().putBoolean("customTheme", false).putBoolean("paperTheme", name == "한지")
                            .putBoolean("systemTheme", name == "시스템 색상").apply()
                        render()
                    }
                }
                card(otherRow, "사용자 색상", KeyboardThumbnail(customKeyboardContext(this, savedKeyboardColors()),
                    R.layout.open_moa_view, profile), custom) { showThemeEditor() }
            }
            val heights = listOf(240, 280, 320)
            val names = listOf("낮게", "표준", "높게")
            val heightIndex = heights.indexOf(prefs.getInt("heightDp.$profile", 280)).coerceAtLeast(0)
            val heightLabel = if (originalBoardProportions && !prefs.contains("heightDp.$profile")) "기존 높이" else names[heightIndex]
            button(page, "자판 높이 · $heightLabel") {
                choices("자판 높이", names, heightIndex) {
                    prefs.edit().putInt("heightDp.$profile", heights[it]).apply()
                    render()
                }
            }
            page.addView(Switch(this).apply {
                text = "키 위 숫자 힌트"
                minHeight = dp(48)
                isChecked = prefs.getBoolean("numberHints", true)
                setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("numberHints", checked).apply(); render() }
            })
        }
        section("입력 정확도") {
            button(page, "입력 보정 상태", R.drawable.ic_graph) {
                startActivity(android.content.Intent(this, PracticeActivity::class.java).putExtra("showResult", true))
            }
            button(page, "문장으로 입력 측정", R.drawable.ic_angle) { startActivity(android.content.Intent(this, PracticeActivity::class.java)) }
            button(page, "방향 지정 측정", R.drawable.ic_angle) {
                startActivity(android.content.Intent(this, PracticeActivity::class.java).putExtra("directionCheck", true))
            }
            button(page, "입력 손과 수동 보정", R.drawable.ic_adjust) { startActivity(android.content.Intent(this, MoaSettingsActivity::class.java)) }
        }
        section("입력 보조") {
            page.addView(Switch(this).apply {
                text = "영문 자동 대문자"
                minHeight = dp(48)
                isChecked = prefs.englishAutoCapitalization
                setOnCheckedChangeListener { _, checked -> prefs.englishAutoCapitalization = checked }
            })
            val holdOptions = holdDelays.map { if (it == 0) "시스템 설정" else "${it} ms" }
            val selectedDelay = holdDelays.indexOf(prefs.getInt("holdDelayMs", 0)).coerceAtLeast(0)
            button(page, "길게 누르기 · ${holdOptions[selectedDelay]}") {
                choices("길게 누르는 시간", holdOptions, selectedDelay) {
                    prefs.edit().putInt("holdDelayMs", holdDelays[it]).apply()
                    render()
                }
            }
            val clips = ClipboardHistory(this)
            button(page, "클립보드 기록 · " + if (clips.enabled) "켜짐" else "꺼짐") {
                android.app.AlertDialog.Builder(this).setTitle("클립보드 기록")
                    .setItems(arrayOf(if (clips.enabled) "기록 끄기" else "기록 켜기", "저장한 기록 비우기")) { _, i ->
                        if (i == 0) { clips.enabled = !clips.enabled; render() }
                        else android.app.AlertDialog.Builder(this).setMessage("저장한 클립보드 기록을 비울까요?")
                            .setNegativeButton("취소",null).setPositiveButton("비우기") { _, _ -> clips.clear() }.show()
                    }.show()
            }
            button(page, "입력 통계", R.drawable.ic_graph) { showStatistics() }
            page.addView(Switch(this).apply {
                text = "입력 팝업 미리보기"
                minHeight = dp(48)
                isChecked = prefs.getBoolean("gesturePreview", true)
                setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("gesturePreview", checked).apply() }
            })
        }

    }

    private fun sampleField() = EditText(this).apply {
        hint = "키보드 시험 입력"
        minHeight = dp(48)
        maxLines = 3
        setText(sampleText)
        setSelection(length())
        doAfterTextChanged { sampleText = it.toString() }
    }

    private fun tryKeyboard() {
        val manager = getSystemService(InputMethodManager::class.java)
        if (manager.currentInputMethodInfo?.component != ComponentName(this, OpenMoaIME::class.java)) {
            manager.showInputMethodPicker()
            return
        }
        val input = sampleField().apply {
            imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            getInputExtras(true).apply {
                putString(TRIAL_PROFILE, profile)
                putString(TRIAL_LANGUAGE, language)
            }
        }
        val dialog = AlertDialog.Builder(this).setView(input)
            .setPositiveButton("편집으로 돌아가기", null).create()
        input.requestFocus()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.show()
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
        val screen = if (profile == "wide") "펼친 화면" else "커버 · 일반 화면"
        val lang = if (language == "ko") "한글" else "영문"
        val header = row(page)
        heading(header, "$screen · $lang · ${position.label}").layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        button(header, "시험 입력") { tryKeyboard() }
        val toolbar = row(page)
        button(toolbar, "완료") { editor = false; render() }
        val positions = BoardPosition.values()
        button(toolbar, "자판 배치") {
            choices("키보드 배치", positions.map { it.label }, position.ordinal) {
                rememberBoardSetting("position.$profile.$language")
                prefs.edit().putString("position.$profile.$language", positions[it].name).apply()
                render()
            }
        }
        button(toolbar, "키 목록") {
            val keys = preview.keys.filter { it.visibility == View.VISIBLE }.toList()
            choices("편집할 키", keys.map { it.defaultLabel }, keys.indexOfFirst { it.id == selected }) { edit(keys[it]) }
        }
        button(toolbar, "전체 자판") { selected = View.NO_ID; render() }
        undoButton = Button(this).apply {
            text = "마지막 변경 되돌리기"
            isEnabled = undo != null
            setOnClickListener { val restore = undo; undo = null; restore?.invoke() }
            page.addView(this)
        }
        val boardControls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(boardControls)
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
        panel.addView(Switch(this).apply {
            minimumHeight = dp(48)
            text = "이 기기에 통계 저장"
            isChecked = prefs.getBoolean("statistics", false)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("statistics", on).apply() }
        })
        panel.addView(TextView(this).apply {
            text = "평소 한글 자판에서 누른 위치를 키별로 집계합니다. 입력 보정 상태 → 평소 입력에서 지도를 볼 수 있습니다. 자음 키 가장자리와 긋기 방향 경계도 셉니다. 입력 후 1.5초 안에 지우고 다시 1.5초 안에 비슷하게 입력하면 수정 후보로 집계합니다. 홑받침은 조합한 음절, 확정한 음절, 삭제 직후 바꾼 음절 쌍의 횟수를 저장합니다."
        })
        val totals = stats.totals()
        val dialog = AlertDialog.Builder(this).setTitle("입력 통계")
            .setView(ScrollView(this).apply { addView(panel) }).setPositiveButton("닫기", null).create()
        val screen = if (profile == "wide") "펼친 화면" else "커버 · 일반 화면"
        val map = KeyboardThumbnail(keyboardContext(this), R.layout.open_moa_view, profile)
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
                    openEditor("ko", key.id)
                }
            }
        }
        panel.addView(TextView(this).apply {
            setPadding(0, dp(12), 0, 0)
            text = if (totals.isEmpty()) "집계된 입력이 없습니다." else totals.joinToString("\n") { "${it.key}   ${it.value}회" }
        })
        button(panel, "통계 지우기") {
            AlertDialog.Builder(this).setMessage("이 기기에 저장한 입력 통계를 지울까요?")
                .setNegativeButton("취소", null).setPositiveButton("지우기") { _, _ ->
                    stats.clear()
                    dialog.dismiss()
                    showStatistics()
                }.show()
        }
        dialog.show()
    }

    private fun rememberBoardSetting(name: String) {
        val previous = prefs.all[name]
        undo = {
            val changes = prefs.edit()
            when (previous) {
                is String -> changes.putString(name, previous)
                is Int -> changes.putInt(name, previous)
                else -> changes.remove(name)
            }
            changes.apply()
            render()
        }
        undoButton?.isEnabled = true
    }

    private fun remember(key: EditableKey) {
        val geometry = KeyDimension.values().associate { dimension ->
            val name = key.geometryPrefix + dimension.name
            name to if (prefs.contains(name)) key.dimension(dimension) else null
        }
        val actions = listOf("tap.text", "tap.function", "hold.text", "hold.function")
            .associate { part -> "${key.keyId}.$part".let { it to prefs.getString(it, null) } }
        val id = key.id
        undo = {
            val edit = prefs.edit()
            geometry.forEach { (k, v) -> if (v == null) edit.remove(k) else edit.putInt(k, v) }
            actions.forEach { (k, v) -> edit.putString(k, v) }
            edit.apply()
            selected = id
            render()
        }
        undoButton?.isEnabled = true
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
        button(strip, "−") { remember(key); bar.progress = (bar.progress - 1).coerceAtLeast(bar.min); update(bar.progress) }
        strip.addView(bar, LinearLayout.LayoutParams(0, dp(48), 1f))
        button(strip, "+") { remember(key); bar.progress = (bar.progress + 1).coerceAtMost(bar.max); update(bar.progress) }
        controls.addView(label)
        fun showField() {
            bar.min = field.min
            bar.max = field.max
            bar.progress = key.dimension(field)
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
        heading(controls, "키 동작 · 두 화면에 적용").apply { textSize = 15f }
        for ((press, labelText) in listOf("tap" to "탭", "hold" to "길게 누르기")) {
            button(controls, "$labelText · ${key.assignmentLabel(press) ?: "기본 동작"}") { assign(key, press) }
        }
        button(controls, "이 키 기본값 복원") {
            remember(key)
            val changes = prefs.edit()
            for (press in listOf("tap", "hold")) {
                changes.remove("${key.keyId}.$press.function").remove("${key.keyId}.$press.text")
            }
            KeyDimension.values().forEach { changes.remove(key.geometryPrefix + it.name) }
            changes.apply()
            key.refresh()
            preview.requestLayout()
            edit(key)
        }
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
