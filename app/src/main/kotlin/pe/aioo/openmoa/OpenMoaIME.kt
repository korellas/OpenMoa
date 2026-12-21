package pe.aioo.openmoa

import androidx.core.view.doOnAttach
import androidx.core.view.descendants
import pe.aioo.openmoa.config.keyTypeface
import pe.aioo.openmoa.view.inflateKeyboard
import pe.aioo.openmoa.config.keyboardHeightPx
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.util.Size
import android.content.SharedPreferences
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
import android.view.inputmethod.InputConnection
import pe.aioo.openmoa.hangul.HanjaDictionary
import pe.aioo.openmoa.hangul.HanjaReading
import pe.aioo.openmoa.view.HanjaPanel
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.inline.InlinePresentationSpec
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.ImageViewStyle
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi
import androidx.core.content.ContextCompat
import androidx.core.view.isEmpty
import pe.aioo.openmoa.config.keyboardContext
import pe.aioo.openmoa.config.capsLockLanguageSwitch
import pe.aioo.openmoa.config.keyboardPreferences
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.stats.InputStatistics
import pe.aioo.openmoa.stats.isPasswordInput
import pe.aioo.openmoa.stats.isPrivateInput
import pe.aioo.openmoa.config.keyboardProfile
import pe.aioo.openmoa.config.Config
import pe.aioo.openmoa.databinding.OpenMoaImeBinding
import pe.aioo.openmoa.hangul.HangulAssembler
import pe.aioo.openmoa.hangul.ContextBoundary
import pe.aioo.openmoa.hangul.PersonalDictionary
import pe.aioo.openmoa.config.CONTEXT_BOUNDARY
import pe.aioo.openmoa.config.CONTEXT_ANGLE
import java.util.concurrent.CompletableFuture
import org.json.JSONObject
import pe.aioo.openmoa.hangul.dubeolsikJamo
import pe.aioo.openmoa.view.keyboardview.*
import pe.aioo.openmoa.view.keyboardview.qwerty.QuertyView
import pe.aioo.openmoa.config.FIGHT_OVERLAY
import pe.aioo.openmoa.config.FIGHT_FIXED
import pe.aioo.openmoa.config.FIGHT_POSITION
import pe.aioo.openmoa.config.FIGHT_CHARACTER
import pe.aioo.openmoa.config.fighter
import pe.aioo.openmoa.config.RHYTHM_FIXED
import pe.aioo.openmoa.config.RHYTHM_POSITION
import pe.aioo.openmoa.config.RHYTHM_SCORE
import pe.aioo.openmoa.config.RHYTHM_TRANSPARENCY
import pe.aioo.openmoa.view.RhythmBar
import pe.aioo.openmoa.view.KeyLayout
import pe.aioo.openmoa.view.message.BaseKeyMessage
import pe.aioo.openmoa.view.message.LiteralKeyMessage
import pe.aioo.openmoa.view.message.SpecialKeyMessage
import pe.aioo.openmoa.view.message.StringKeyMessage
import pe.aioo.openmoa.view.message.SpecialKey
import android.widget.Button
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.roundToInt

class OpenMoaIME : InputMethodService() {

    private lateinit var binding: OpenMoaImeBinding
    private lateinit var keyboardViews: Map<IMEMode, View>
    private val hanjaDictionary by lazy {
        HanjaDictionary(assets.open("hanja.txt").bufferedReader().use { it.readText() })
    }
    private var hanjaPanel: HanjaPanel? = null
    private val clipboardHistory by lazy { ClipboardHistory(this) }
    private var screenshotObserver: ScreenshotObserver? = null
    private val otpEngine by lazy { ClipboardOtp(applicationContext) }
    private val otpWorker = Executors.newSingleThreadExecutor()
    private var otpTask: Future<*>? = null
    private val otpHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val expireOtp = Runnable { renderClipboardOtp() }
    private var otpSupported = false
    private var otpViewActive = false
    private var otpClip: ClipboardHistory.Clip? = null
    private var otpCodes = emptyList<String>()
    private val insertedOtpCodes = mutableSetOf<String>()
    private var inlineGeneration = 0
    private var insertPanel: pe.aioo.openmoa.view.InsertPanel? = null
    private val clipListener = android.content.ClipboardManager.OnPrimaryClipChangedListener {
        captureClipboard()
        refreshClipboardOtp()
        insertPanel?.refreshClips()
    }

    private val privateInput get() = currentInputStarted && currentInputEditorInfo?.isPrivateInput() == true

    private fun captureClipboard() {
        clipboardHistory.capture(allow = !privateInput) { insertPanel?.refreshClips() }
    }

    private fun updateScreenshotObserver() {
        screenshotObserver?.stopWatching()
        screenshotObserver = null
        if (!keyboardPreferences.getBoolean(ScreenshotObserver.ENABLED, false)) return
        val tree = ScreenshotObserver.grantedTree(this) ?: return
        screenshotObserver = ScreenshotObserver(this, tree) { source, clip ->
            if (source === screenshotObserver && !privateInput &&
                !getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) {
                try {
                    clipboardHistory.manager.setPrimaryClip(clip)
                } catch (_: SecurityException) {
                    // The folder grant can be revoked between the event and publication.
                    updateScreenshotObserver()
                }
            }
        }.also { it.startWatching() }
    }

    private fun otpRemaining(clip: ClipboardHistory.Clip?) =
        ClipboardOtp.remainingMillis(clip?.time ?: 0, System.currentTimeMillis())

    private fun refreshClipboardOtp() {
        if (!otpSupported || !otpViewActive) return
        val clip = clipboardHistory.current(textOnly = true)?.takeIf { otpRemaining(it) > 0 }
        if (clip == otpClip) {
            renderClipboardOtp()
            return
        }
        val previousText = otpClip?.text
        otpClip = clip
        insertedOtpCodes.clear()
        if (clip?.text == previousText) {
            renderClipboardOtp()
            return
        }
        otpTask?.cancel(false)
        otpCodes = emptyList()
        renderClipboardOtp()
        val text = clip?.text ?: return
        otpTask = otpWorker.submit {
            val codes = otpEngine.extract(text)
            mainExecutor.execute {
                if (otpClip?.text == text) {
                    otpCodes = codes
                    renderClipboardOtp()
                }
            }
        }
    }

    private fun renderClipboardOtp() {
        if (!::binding.isInitialized) return
        val group = binding.clipboardOtpGroup
        otpHandler.removeCallbacks(expireOtp)
        val remaining = otpRemaining(otpClip)
        val codes = if (otpViewActive && remaining > 0 && otpCodes.any { it !in insertedOtpCodes }) {
            val existing = if (InputStatistics.allowed(currentInputEditorInfo)) {
                currentInputConnection?.getExtractedText(ExtractedTextRequest(), 0)?.text
            } else null
            otpCodes.filterNot { it in insertedOtpCodes || existing?.contains(it) == true }
        } else emptyList()
        if (group.tag != codes) {
            group.removeAllViews()
            group.tag = codes
            for (code in codes) {
                group.addView(Button(group.context).apply {
                    text = getString(R.string.clipboard_otp, code)
                    minHeight = toDp(48)
                    textSize = 18f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(MaterialColors.getColor(this, R.attr.keyForeground))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = toDp(12).toFloat()
                        setColor(MaterialColors.getColor(group, R.attr.keyBackground))
                        setStroke(toDp(1), MaterialColors.getColor(group, R.attr.keyForegroundLocked))
                    }
                    setPadding(toDp(16), 0, toDp(16), 0)
                    setOnClickListener {
                        if (!otpViewActive || !isInputViewShown || code !in otpCodes || code in insertedOtpCodes)
                            return@setOnClickListener
                        if (otpRemaining(otpClip) == 0L || clipboardHistory.current(textOnly = true) != otpClip) {
                            refreshClipboardOtp()
                            return@setOnClickListener
                        }
                        val connection = currentInputConnection ?: return@setOnClickListener
                        finishComposing()
                        if (connection.commitText(code, 1)) {
                            insertedOtpCodes.add(code)
                            renderClipboardOtp()
                            setShiftAutomatically()
                        }
                    }
                })
            }
        }
        if (codes.isNotEmpty()) otpHandler.postDelayed(expireOtp, remaining)
        binding.clipboardOtpScroll.visibility = if (codes.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun commitImage(connection: android.view.inputmethod.InputConnection, uri: android.net.Uri, mime: String): Boolean {
        val content = android.view.inputmethod.InputContentInfo(uri, android.content.ClipDescription("사진", arrayOf(mime)), null)
        return runCatching {
            connection.commitContent(content, android.view.inputmethod.InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
        }.getOrDefault(false)
    }

    private fun InputConnection.hanjaReading(): HanjaReading? {
        val surrounding = getSurroundingText(HanjaReading.WINDOW, 0, 0)
        if (surrounding != null && surrounding.offset >= 0) {
            return HanjaReading.from(surrounding.text, surrounding.selectionStart, surrounding.selectionEnd, surrounding.offset)
        }
        val extracted = getExtractedText(ExtractedTextRequest().apply { hintMaxChars = HanjaReading.WINDOW }, 0)
            ?: return null
        val text = extracted.text ?: return null
        if (extracted.partialStartOffset >= 0) return null
        return HanjaReading.from(text, extracted.selectionStart, extracted.selectionEnd, extracted.startOffset)
    }

    private fun showHanja() {
        val connection = currentInputConnection ?: return
        val type = currentInputEditorInfo.inputType
        if ((type and InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT ||
            (type and InputType.TYPE_MASK_VARIATION) in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) {
            android.widget.Toast.makeText(this, "일반 텍스트 입력란에서 한자를 변환할 수 있습니다.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        finishComposing()
        val input = connection.hanjaReading()
        val panel = HanjaPanel(themedContext ?: this) { setKeyboard(imeMode) }
        hanjaPanel = panel
        binding.keyboardFrameLayout.setKeyboardView(panel)
        if (input == null) {
            panel.message("변환할 한글을 입력하거나 선택하세요.")
            return
        }
        fun active() = hanjaPanel === panel && currentInputConnection === connection && isInputViewShown
        java.util.concurrent.CompletableFuture.supplyAsync { hanjaDictionary.lookup(input) }
            .whenCompleteAsync({ match, error ->
                if (!active()) return@whenCompleteAsync
                when {
                    error != null -> panel.message("한자 사전을 열 수 없습니다.")
                    match == null -> panel.message("‘${input.text}’에 해당하는 한자가 없습니다.")
                    else -> panel.show(match) { word ->
                        if (active()) {
                            val unchanged = connection.hanjaReading() == input
                            val sent = unchanged && connection.replaceText(input.end - match.reading.length, input.end, word, 1, null)
                            setKeyboard(imeMode)
                            if (!sent) android.widget.Toast.makeText(this, "원문이나 커서 위치를 확인하고 다시 변환하세요.", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }, mainExecutor)
    }

    private fun showInsertPanel(images: Boolean) {
        finishComposing()
        captureClipboard()
        val connection = currentInputConnection ?: return
        lateinit var panel: pe.aioo.openmoa.view.InsertPanel
        fun active() = insertPanel === panel && currentInputConnection === connection && isInputViewShown
        panel = pe.aioo.openmoa.view.InsertPanel(themedContext ?: this, clipboardHistory, images,
            insertImage = { uri, mime ->
                val accepted = active() && commitImage(connection, uri, mime)
                if (accepted) setKeyboard(imeMode)
                accepted
            },
            pasteImage = { uri, replace ->
                active() && runCatching {
                    if (replace) clipboardHistory.manager.setPrimaryClip(android.content.ClipData.newUri(contentResolver, "사진", uri))
                    if (clipboardHistory.manager.primaryClip?.getItemAt(0)?.uri == uri &&
                        connection.performContextMenuAction(android.R.id.paste)) {
                        setKeyboard(imeMode)
                        true
                    } else false
                }.getOrDefault(false)
            },
            insert = { value ->
                if (active() && connection.commitText(value, 1)) {
                    setKeyboard(imeMode)
                    setShiftAutomatically()
                }
            },
            close = { setKeyboard(imeMode) })
        binding.keyboardFrameLayout.setKeyboardView(panel)
        insertPanel = panel
    }

    private val statistics by lazy { InputStatistics(this) }
    private fun collectsStatistics() = isInputViewShown && keyboardPreferences.getBoolean("statistics", false) &&
        InputStatistics.allowed(currentInputEditorInfo) &&
        currentInputEditorInfo?.let { it.packageName != packageName ||
            (it.privateImeOptions != PracticeActivity.DRILL && it.privateImeOptions != PracticeActivity.FIELD) } == true

    private var preferencesChanged = false
    private var themeChanged = false
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == "statistics") statistics.resetGesture()
        if (key == null || key == ScreenshotObserver.ENABLED) updateScreenshotObserver()
        when {
            key == null || key == "customTheme" || key == "paperTheme" || key == "systemTheme" ||
                key == "originalBoardProportions" || key.startsWith("theme.color.") -> themeChanged = true
            key == RHYTHM_SCORE || key == FIGHT_OVERLAY || key == FIGHT_CHARACTER ->
                if (isInputViewShown) updateRhythmBar(currentInputEditorInfo)
            key == RHYTHM_FIXED || key == RHYTHM_POSITION || key == RHYTHM_TRANSPARENCY ||
                key == FIGHT_FIXED || key == FIGHT_POSITION ->
                if (isInputViewShown) binding.keyboardFrameLayout.rhythmBar?.placementChanged()
            key == ScreenshotObserver.ENABLED || key == "imgbbHidden" || key.startsWith("layout135Restored.") -> Unit
            else -> preferencesChanged = true
        }
    }
    private var themedContext: Context? = null
    private val hangulAssembler = HangulAssembler()
    private val boundaryModel by lazy {
        val files = assets
        CompletableFuture.supplyAsync {
            ContextBoundary(JSONObject(files.open("moa-actions.json").bufferedReader().use { it.readText() }))
        }
    }
    private var imeMode = IMEMode.IME_KO
    private var modeBeforeTrial: IMEMode? = null
    private var inputProfile = ""
    private var previousImeMode = IMEMode.IME_KO
    private var composingText = ""
    private val dictionary by lazy { PersonalDictionary(this) }
    private var learnableWord = false
    private var editingWord = false

    private fun contextAllowed(info: EditorInfo?) = info != null && !info.isPrivateInput() &&
        info.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
        !(info.packageName == packageName && (info.privateImeOptions == PracticeActivity.FIELD ||
            info.privateImeOptions == PracticeActivity.DRILL)) && keyboardPreferences.getBoolean(CONTEXT_BOUNDARY, false)

    private fun finishComposing(separator: Boolean = false) {
        statistics.resetGesture()
        statistics.finishCoda(if (collectsStatistics()) hangulAssembler.getUnresolved() else null)
        val finished = currentInputConnection?.finishComposingText() == true
        if (separator && finished && learnableWord && contextAllowed(currentInputEditorInfo)) {
            dictionary.learn(composingText)
        }
        learnableWord = false
        editingWord = false
        hangulAssembler.clear()
        composingText = ""
    }

    private fun sendKeyDownUpEvent(keyCode: Int, metaState: Int = 0, withShift: Boolean = false) {
        var eventTime = SystemClock.uptimeMillis()
        if (withShift) {
            currentInputConnection.sendKeyEvent(
                KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT)
            )
        }
        currentInputConnection.sendKeyEvent(
            KeyEvent(
                eventTime,
                eventTime,
                KeyEvent.ACTION_DOWN,
                keyCode,
                0,
                if (withShift) metaState or KeyEvent.META_SHIFT_ON else metaState,
                0,
                0,
                KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
            )
        )
        eventTime = SystemClock.uptimeMillis()
        currentInputConnection.sendKeyEvent(
            KeyEvent(
                eventTime,
                eventTime,
                KeyEvent.ACTION_UP,
                keyCode,
                0,
                0,
                0,
                0,
                KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
            )
        )
        if (withShift) {
            currentInputConnection.sendKeyEvent(
                KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT)
            )
        }
    }

    override fun onCreate() {
        super.onCreate()
        clipboardHistory.manager.addPrimaryClipChangedListener(clipListener)
        otpWorker.execute {
            val supported = otpEngine.supported()
            mainExecutor.execute {
                otpSupported = supported
                refreshClipboardOtp()
            }
        }
        keyboardPreferences.registerOnSharedPreferenceChangeListener(preferenceListener)
        updateScreenshotObserver()
    }

    private fun handleKeyMessage(message: BaseKeyMessage) {
        val connection = currentInputConnection ?: return
        val stroke = (message as? StringKeyMessage)?.stroke
        val collecting = collectsStatistics()
        when {
            !collecting -> statistics.resetSession()
            stroke != null -> statistics.stroke(stroke)
            message is SpecialKeyMessage && message.key == SpecialKey.BACKSPACE -> statistics.backspace(SystemClock.uptimeMillis(), hangulAssembler.getUnresolved())
            (message as? StringKeyMessage)?.gestureContinuation != true -> statistics.resetGesture()
        }
        val beforeComposingText = composingText
        when (message) {
            is LiteralKeyMessage -> {
                finishComposing()
                connection.commitText(message.text, 1)
                setShiftAutomatically()
                return
            }
            is SpecialKeyMessage -> {
                val key = message.key
                if (key == SpecialKey.BACKSPACE || key == SpecialKey.DELETE) {
                    binding.keyboardFrameLayout.rhythmBar?.onDelete()
                }
                if (key != SpecialKey.BACKSPACE && key != SpecialKey.ENTER) statistics.finishCoda(null)
                // Process for special key
                when (key) {
                    SpecialKey.HANJA -> {
                        showHanja()
                        return
                    }
                    SpecialKey.CLIPBOARD, SpecialKey.IMGBB -> {
                        showInsertPanel(key == SpecialKey.IMGBB)
                        return
                    }
                    SpecialKey.SETTINGS -> {
                        startActivity(Intent(this@OpenMoaIME, SettingsActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        return
                    }
                    SpecialKey.BACKSPACE -> {
                        // Keep the retry unmodified even if the user deletes the entire syllable.
                        if (composingText.isNotEmpty()) editingWord = true
                        val editor = currentInputEditorInfo
                        if (editor?.packageName == packageName && editor.privateImeOptions == PracticeActivity.FIELD)
                            PracticeActivity.deleted?.invoke()
                        val unresolved = hangulAssembler.getUnresolved()
                        if (unresolved == null) statistics.codaDeleted(null, null)
                        if (unresolved != null) {
                            composingText = composingText.substring(
                                0, composingText.length - unresolved.length
                            )
                            hangulAssembler.removeLastJamo()
                            val after = hangulAssembler.getUnresolved()
                            statistics.codaDeleted(unresolved, after)
                            after?.let {
                                composingText += it
                            }
                        } else {
                            if (composingText.isEmpty()) {
                                sendKeyDownUpEvent(KeyEvent.KEYCODE_DEL)
                            } else {
                                composingText = composingText.substring(
                                    0, composingText.lastIndex
                                )
                            }
                        }
                    }
                    SpecialKey.ENTER -> {
                        binding.keyboardFrameLayout.rhythmBar?.onSeparator()
                        finishComposing(separator = true)
                        val action = currentInputEditorInfo.imeOptions and (
                            EditorInfo.IME_MASK_ACTION or
                            EditorInfo.IME_FLAG_NO_ENTER_ACTION
                        )
                        when (action) {
                            EditorInfo.IME_ACTION_GO,
                            EditorInfo.IME_ACTION_NEXT,
                            EditorInfo.IME_ACTION_SEARCH,
                            EditorInfo.IME_ACTION_SEND,
                            EditorInfo.IME_ACTION_DONE -> {
                                connection.performEditorAction(action)
                            }
                            else -> {
                                sendKeyDownUpEvent(KeyEvent.KEYCODE_ENTER)
                            }
                        }
                    }
                    SpecialKey.LANGUAGE -> {
                        setKeyboard(
                            when (imeMode) {
                                IMEMode.IME_KO -> IMEMode.IME_EN
                                IMEMode.IME_EN -> IMEMode.IME_KO
                                IMEMode.IME_KO_PUNCTUATION,
                                IMEMode.IME_KO_NUMBER,
                                IMEMode.IME_KO_ARROW,
                                IMEMode.IME_KO_PHONE,
                                IMEMode.IME_EMOJI -> IMEMode.IME_KO
                                IMEMode.IME_EN_PUNCTUATION,
                                IMEMode.IME_EN_NUMBER,
                                IMEMode.IME_EN_ARROW,
                                IMEMode.IME_EN_PHONE -> IMEMode.IME_EN
                            }
                        )
                    }
                    SpecialKey.HANJA_NUMBER_PUNCTUATION -> {
                        setKeyboard(
                            when (imeMode) {
                                IMEMode.IME_KO,
                                IMEMode.IME_KO_NUMBER,
                                IMEMode.IME_KO_ARROW,
                                IMEMode.IME_KO_PHONE,
                                IMEMode.IME_EMOJI -> IMEMode.IME_KO_PUNCTUATION
                                IMEMode.IME_EN,
                                IMEMode.IME_EN_NUMBER,
                                IMEMode.IME_EN_ARROW,
                                IMEMode.IME_EN_PHONE -> IMEMode.IME_EN_PUNCTUATION
                                IMEMode.IME_KO_PUNCTUATION -> IMEMode.IME_KO_NUMBER
                                IMEMode.IME_EN_PUNCTUATION -> IMEMode.IME_EN_NUMBER
                            }
                        )
                    }
                    SpecialKey.ARROW -> {
                        setKeyboard(
                            when (imeMode) {
                                IMEMode.IME_KO,
                                IMEMode.IME_KO_NUMBER,
                                IMEMode.IME_KO_PUNCTUATION,
                                IMEMode.IME_KO_ARROW,
                                IMEMode.IME_KO_PHONE,
                                IMEMode.IME_EMOJI -> IMEMode.IME_KO_ARROW
                                IMEMode.IME_EN,
                                IMEMode.IME_EN_NUMBER,
                                IMEMode.IME_EN_PUNCTUATION,
                                IMEMode.IME_EN_ARROW,
                                IMEMode.IME_EN_PHONE -> IMEMode.IME_EN_ARROW
                            }
                        )
                    }
                    SpecialKey.ARROW_UP -> sendKeyDownUpEvent(KeyEvent.KEYCODE_DPAD_UP)
                    SpecialKey.ARROW_LEFT -> sendKeyDownUpEvent(KeyEvent.KEYCODE_DPAD_LEFT)
                    SpecialKey.ARROW_RIGHT -> sendKeyDownUpEvent(KeyEvent.KEYCODE_DPAD_RIGHT)
                    SpecialKey.ARROW_DOWN -> sendKeyDownUpEvent(KeyEvent.KEYCODE_DPAD_DOWN)
                    SpecialKey.COPY_ALL -> {
                        sendKeyDownUpEvent(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)
                        sendKeyDownUpEvent(KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON)
                    }
                    SpecialKey.COPY -> {
                        currentInputConnection?.performContextMenuAction(android.R.id.copy)
                    }
                    SpecialKey.CUT_ALL -> {
                        sendKeyDownUpEvent(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)
                        sendKeyDownUpEvent(KeyEvent.KEYCODE_X, KeyEvent.META_CTRL_ON)
                    }
                    SpecialKey.CUT -> {
                        sendKeyDownUpEvent(KeyEvent.KEYCODE_X, KeyEvent.META_CTRL_ON)
                    }
                    SpecialKey.HOME -> {
                        sendKeyDownUpEvent(
                            KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.META_CTRL_ON
                        )
                    }
                    SpecialKey.END -> {
                        sendKeyDownUpEvent(
                            KeyEvent.KEYCODE_MOVE_END, KeyEvent.META_CTRL_ON
                        )
                    }
                    SpecialKey.DELETE -> {
                        sendKeyDownUpEvent(KeyEvent.KEYCODE_DEL)
                    }
                    SpecialKey.PASTE -> {
                        finishComposing()
                        val clip = clipboardHistory.current()
                        val acceptsImage = clip?.mime?.let { mime ->
                            currentInputEditorInfo?.contentMimeTypes?.any { android.content.ClipDescription.compareMimeTypes(mime, it) }
                        } == true
                        if (!acceptsImage || clip?.image == null || !commitImage(connection, clip.image, clip.mime)) {
                            connection.performContextMenuAction(android.R.id.paste)
                        }
                        setShiftAutomatically()
                        return
                    }
                    SpecialKey.SELECT_ALL -> {
                        sendKeyDownUpEvent(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)
                    }
                    SpecialKey.SELECT_ARROW_UP -> sendKeyDownUpEvent(KeyEvent.KEYCODE_DPAD_UP, withShift = true)
                    SpecialKey.SELECT_ARROW_LEFT -> sendKeyDownUpEvent(KeyEvent.KEYCODE_DPAD_LEFT, withShift = true)
                    SpecialKey.SELECT_ARROW_RIGHT -> sendKeyDownUpEvent(KeyEvent.KEYCODE_DPAD_RIGHT, withShift = true)
                    SpecialKey.SELECT_ARROW_DOWN -> sendKeyDownUpEvent(KeyEvent.KEYCODE_DPAD_DOWN, withShift = true)
                    SpecialKey.SELECT_END -> {
                        sendKeyDownUpEvent(
                            KeyEvent.KEYCODE_MOVE_END, KeyEvent.META_CTRL_ON, true
                        )
                    }
                    SpecialKey.SELECT_HOME -> {
                        sendKeyDownUpEvent(
                            KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.META_CTRL_ON, true
                        )
                    }
                    SpecialKey.EMOJI -> {
                        if (imeMode == IMEMode.IME_EMOJI) {
                            setKeyboard(previousImeMode)
                        } else {
                            previousImeMode = imeMode
                            setKeyboard(IMEMode.IME_EMOJI)
                        }
                    }
                }
            }
            is StringKeyMessage -> {
                val key = message.key
                if (key == " ") binding.keyboardFrameLayout.rhythmBar?.onSeparator()
                val letter = key.singleOrNull()
                if (letter != null && (letter in 'A'..'Z' || letter in 'a'..'z')) {
                    binding.keyboardFrameLayout.rhythmBar?.score?.endHangulRun()
                    // Process for Alphabet key
                    statistics.finishCoda(null)
                    composingText += key
                } else if (key.matches(HangulAssembler.JAMO_REGEX)) {
                    // Process for Jamo key
                    if (composingText.isEmpty()) {
                        learnableWord = imeMode == IMEMode.IME_KO && contextAllowed(currentInputEditorInfo) && dictionary.enabled
                    }
                    if (message.corrected || message.codaCandidate != null) learnableWord = false
                    val before = hangulAssembler.getUnresolved()
                    before?.let {
                        composingText = composingText.substring(
                            0, composingText.length - it.length
                        )
                    }
                    val tapBase = before.takeIf { collecting && stroke?.plainTap == true && hangulAssembler.acceptsSimpleCoda }
                    val resolved = hangulAssembler.appendJamo(key, message.codaCandidate)
                    val after = hangulAssembler.getUnresolved()
                    binding.keyboardFrameLayout.rhythmBar?.onHangul(before, resolved, after)
                    if (collecting) statistics.codaInput(resolved, tapBase, after, stroke?.distributionScope, stroke, message.codaCandidate ?: key)
                    resolved?.let { composingText += it }
                    after?.let {
                        composingText += it
                    }
                } else {
                    // Process for another key
                    finishComposing(separator = key == " ")
                    connection.commitText(key, 1)
                }
            }
        }
        if (beforeComposingText != composingText) {
            val accepted = connection.setComposingText(composingText, 1)
            if (!accepted) learnableWord = false
            if (message is StringKeyMessage) {
                if (accepted && collecting) message.correction?.let {
                    statistics.correctionApplied(it, SystemClock.uptimeMillis())
                }
                binding.keyboardFrameLayout.rhythmBar?.onTyped(beforeComposingText, composingText, message.swipe)
            }
        }
        setShiftAutomatically()
    }

    private fun setKeyboard(mode: IMEMode) {
        insertPanel = null
        hanjaPanel = null
        finishComposing()
        keyboardViews[mode]?.let {
            when (it) {
                is PunctuationView -> {
                    it.setPageOrNextPage(0)
                    it.setLanguage(mode == IMEMode.IME_EN_PUNCTUATION)
                }
                is NumberPadLayout -> {
                    it.profile = inputProfile
                    if (it is PhoneView) it.setPageOrNextPage(0)
                }
                is ArrowView -> it.setSelectingOrToggleSelecting(false)
            }
            binding.keyboardFrameLayout.setKeyboardView(it)
        }
        imeMode = mode
    }

    private fun setShiftAutomatically() {
        (keyboardViews[imeMode] as? QuertyView)?.updateAutomaticShift {
            val inputType = currentInputEditorInfo?.inputType ?: InputType.TYPE_NULL
            (currentInputConnection?.getCursorCapsMode(inputType) ?: 0) != 0
        }
    }

    private val koreanMode get() = when (imeMode) {
        IMEMode.IME_KO, IMEMode.IME_KO_PUNCTUATION, IMEMode.IME_KO_NUMBER,
        IMEMode.IME_KO_ARROW, IMEMode.IME_KO_PHONE, IMEMode.IME_EMOJI -> true
        else -> false
    }

    private val handledKeys = mutableSetOf<Int>()
    private var pendingRightAlt = false

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        statistics.resetGesture()
        learnableWord = false
        editingWord = false
        pendingRightAlt = false
        handledKeys.clear()
        if (restarting && composingText.isNotEmpty()) finishComposing()
    }

    override fun onFinishInput() {
        super.onFinishInput()
        editingWord = false
        learnableWord = false
        hangulAssembler.clear()
        composingText = ""
    }

    private fun toggleHardwareLanguage() {
        val next = if (koreanMode) IMEMode.IME_EN else IMEMode.IME_KO
        if (isInputViewShown) {
            setKeyboard(next)
            setShiftAutomatically()
        } else {
            finishComposing()
            imeMode = next
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val editor = currentInputEditorInfo
        if (!currentInputStarted || editor == null || currentInputConnection == null ||
            editor.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT ||
            editor.isPasswordInput() || !event.isFromSource(InputDevice.SOURCE_KEYBOARD) ||
            event.flags and KeyEvent.FLAG_SOFT_KEYBOARD != 0
        ) return super.onKeyDown(keyCode, event)

        if (keyCode != KeyEvent.KEYCODE_ALT_RIGHT) pendingRightAlt = false
        val useCapsLock = keyboardPreferences.capsLockLanguageSwitch
        val plain = event.hasNoModifiers()
        val typing = plain || event.hasModifiers(KeyEvent.META_SHIFT_ON)
        when {
            !useCapsLock && keyCode == KeyEvent.KEYCODE_ALT_RIGHT && !event.isShiftPressed && !event.isCtrlPressed &&
                !event.isMetaPressed && event.metaState and KeyEvent.META_ALT_LEFT_ON == 0 -> {
                if (event.repeatCount == 0) pendingRightAlt = true
            }
            plain && (keyCode == KeyEvent.KEYCODE_LANGUAGE_SWITCH ||
                useCapsLock && keyCode == KeyEvent.KEYCODE_CAPS_LOCK) -> {
                if (event.repeatCount == 0) toggleHardwareLanguage()
            }
            useCapsLock && !koreanMode && typing && event.isCapsLockOn &&
                keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> {
                // Android toggles the lock state even when the IME consumes Caps Lock.
                val letter = event.getUnicodeChar(event.metaState and KeyEvent.META_CAPS_LOCK_ON.inv())
                if (letter <= 0) return super.onKeyDown(keyCode, event)
                if (composingText.isNotEmpty()) finishComposing()
                currentInputConnection.commitText(String(Character.toChars(letter)), 1)
            }
            else -> {
                val jamo = if (koreanMode && typing)
                    dubeolsikJamo(keyCode, event.isShiftPressed) else null
                val delete = plain && keyCode == KeyEvent.KEYCODE_DEL && hangulAssembler.getUnresolved() != null
                if (jamo == null && !delete) {
                    if (!KeyEvent.isModifierKey(keyCode) && composingText.isNotEmpty()) finishComposing()
                    return super.onKeyDown(keyCode, event)
                }
                composeHardwareJamo(jamo)
            }
        }
        handledKeys.add(keyCode)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!handledKeys.remove(keyCode)) return super.onKeyUp(keyCode, event)
        if (keyCode == KeyEvent.KEYCODE_ALT_RIGHT) {
            if (pendingRightAlt && !event.isCanceled && currentInputStarted) toggleHardwareLanguage()
            pendingRightAlt = false
        }
        return true
    }

    private fun composeHardwareJamo(jamo: String?) {
        statistics.resetGesture()
        learnableWord = false
        val connection = currentInputConnection ?: return
        val prefix = composingText.removeSuffix(hangulAssembler.getUnresolved().orEmpty())
        val resolved = if (jamo == null) {
            hangulAssembler.removeLastJamo()
            ""
        } else hangulAssembler.appendJamo(jamo, dubeolsik = true).orEmpty()
        composingText = hangulAssembler.getUnresolved().orEmpty()
        connection.beginBatchEdit()
        try {
            if (prefix.isNotEmpty() || resolved.isNotEmpty()) connection.commitText(prefix + resolved, 1)
            connection.setComposingText(composingText, 1)
        } finally {
            connection.endBatchEdit()
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean =
        keyboardProfile != "wide" && super.onEvaluateFullscreenMode()

    override fun onCreateInputView(): View {
        super.onCreateInputView()
        val ctx = keyboardContext(this).also { themedContext = it }
        window.window?.apply {
            val backgroundColor = MaterialColors.getColor(
                ctx, R.attr.keyboardBackground, ContextCompat.getColor(this@OpenMoaIME, R.color.keyboard_background)
            )
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(backgroundColor))
            val light = androidx.core.graphics.ColorUtils.calculateLuminance(backgroundColor) > .5
            insetsController?.setSystemBarsAppearance(
                if (light) APPEARANCE_LIGHT_NAVIGATION_BARS else 0, APPEARANCE_LIGHT_NAVIGATION_BARS
            )
        }
        val punctuationView = PunctuationView(ctx)
        val numberView = NumberView(ctx)
        val arrowView = ArrowView(ctx).apply {
            canMoveCursor = {
                // Some editors cannot supply surrounding text but still handle direction keys.
                currentInputConnection?.getSurroundingText(1, 1, 0)?.text?.isEmpty() != true
            }
        }
        val phoneView = PhoneView(ctx)
        val emojiView = EmojiView(ctx)
        keyboardViews = mapOf(
            IMEMode.IME_KO to OpenMoaView(ctx).apply {
                collectStatistics = ::collectsStatistics
                recordTouch = statistics::recordTouch
                findViewById<pe.aioo.openmoa.view.KeyLayout>(R.id.constraintLayout).apply {
                    practiceStroke = { key, angle, vowel, distance ->
                        val info = currentInputEditorInfo
                        if (info?.packageName == packageName && info.privateImeOptions == PracticeActivity.DRILL)
                            PracticeActivity.stroke?.invoke(key, angle, vowel, distance) == true
                        else false
                    }
                    acceptsSimpleCoda = { hangulAssembler.acceptsSimpleCoda }
                    measurementHand = {
                        val info = currentInputEditorInfo
                        if (info?.packageName == packageName && (info.privateImeOptions == PracticeActivity.FIELD ||
                                info.privateImeOptions == PracticeActivity.DRILL)) PracticeActivity.measuringHand?.invoke() else null
                    }
                    targetTap = { board, x, y ->
                        val info = currentInputEditorInfo
                        info?.packageName == packageName && info.privateImeOptions == PracticeActivity.DRILL &&
                            PracticeActivity.targetTap?.invoke(board,x,y) == true
                    }
                    ordinaryStatistics = { if (collectsStatistics()) statistics else null }
                    onSentenceDown = { board, x, y -> PracticeActivity.contact?.invoke(board, x, y) }
                    sentenceReceiver = {
                        val info = currentInputEditorInfo
                        if (info?.packageName == packageName && info.privateImeOptions == PracticeActivity.FIELD)
                            PracticeActivity.sample else null
                    }
                }
            },
            IMEMode.IME_EN to QuertyView(ctx),
            IMEMode.IME_KO_PUNCTUATION to punctuationView,
            IMEMode.IME_EN_PUNCTUATION to punctuationView,
            IMEMode.IME_KO_NUMBER to numberView,
            IMEMode.IME_EN_NUMBER to numberView,
            IMEMode.IME_KO_ARROW to arrowView,
            IMEMode.IME_EN_ARROW to arrowView,
            IMEMode.IME_KO_PHONE to phoneView,
            IMEMode.IME_EN_PHONE to phoneView,
            IMEMode.IME_EMOJI to emojiView,
        )
        for (board in listOf(numberView, arrowView, phoneView)) {
            board.descendants.filterIsInstance<android.widget.TextView>().forEach { it.typeface = ctx.keyTypeface }
        }
        binding = ctx.inflateKeyboard()
        val view = binding.root
        inlineGeneration++
        val bottomPadding = view.paddingBottom
        view.setOnApplyWindowInsetsListener { root, insets ->
            val navigation = insets.getInsets(android.view.WindowInsets.Type.navigationBars())
            root.setPadding(root.paddingLeft, root.paddingTop, root.paddingRight, bottomPadding + navigation.bottom)
            insets
        }
        view.doOnAttach { it.requestApplyInsets() }
        binding.keyboardFrameLayout.onKeyMessage = ::handleKeyMessage
        binding.keyboardFrameLayout.cursorTools.moveCursor = { keyCode, extend ->
            if (currentInputConnection != null) {
                if (composingText.isNotEmpty()) finishComposing()
                sendKeyDownUpEvent(keyCode, withShift = extend)
            }
        }
        inputProfile = keyboardProfile
        binding.keyboardFrameLayout.layoutParams.height = keyboardHeightPx(inputProfile)
        setKeyboard(imeMode)
        preferencesChanged = false
        themeChanged = false
        return view
    }

    private fun updateRhythmBar(info: EditorInfo?) {
        val frame = binding.keyboardFrameLayout
        val trial = info?.packageName == packageName && info.extras?.containsKey(SettingsActivity.TRIAL_PROFILE) == true
        val enabled = keyboardPreferences.getBoolean(RHYTHM_SCORE, false) && info != null &&
            (trial || (info.packageName != packageName && !info.isPrivateInput() &&
                info.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT))
        val fighter = if (enabled && keyboardPreferences.getBoolean(FIGHT_OVERLAY, false)) keyboardPreferences.fighter else null
        if (enabled == (frame.rhythmBar != null) && frame.rhythmBar?.fighter == fighter) return
        frame.rhythmBar = if (enabled) RhythmBar(frame) else null
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        captureClipboard()
        statistics.resetSession()
        if (themeChanged) setInputView(onCreateInputView())
        val korean = keyboardViews.getValue(IMEMode.IME_KO).findViewById<KeyLayout>(R.id.constraintLayout)
        val model = if (contextAllowed(info)) boundaryModel else null
        fun activeModel() = if (editingWord || !contextAllowed(currentInputEditorInfo)) null else model?.getNow(null)
        korean.contextWeights = if (model == null) null else { vowel ->
            activeModel()?.weights(composingText, vowel, dictionary)
        }
        korean.contextAngle = if (model == null || !keyboardPreferences.getBoolean(CONTEXT_ANGLE, false)) null
        else { key, from, to -> activeModel()?.angleWidth(composingText, key, from, to, dictionary) ?: 0.0 }
        updateRhythmBar(info)
        binding.keyboardFrameLayout.cursorTools.apply {
            resetGesture()
            hasSelection = info != null && info.initialSelStart >= 0 && info.initialSelEnd >= 0 &&
                info.initialSelStart != info.initialSelEnd
        }
        otpViewActive = true
        refreshClipboardOtp()
        val trial = info?.takeIf { it.packageName == packageName }?.extras
        val profile = trial?.getString(SettingsActivity.TRIAL_PROFILE)
        val trialMode = when (trial?.getString(SettingsActivity.TRIAL_LANGUAGE)) {
            "ko" -> IMEMode.IME_KO
            "en" -> IMEMode.IME_EN
            else -> null
        }
        val activeProfile = if (trialMode != null && (profile == "compact" || profile == "wide")) profile else keyboardProfile
        if (inputProfile != activeProfile || preferencesChanged) {
            inputProfile = activeProfile
            preferencesChanged = false
            for (mode in listOf(IMEMode.IME_KO, IMEMode.IME_EN, IMEMode.IME_EN_PUNCTUATION)) {
                keyboardViews.getValue(mode).findViewById<KeyLayout>(R.id.constraintLayout).apply {
                    this.profile = activeProfile
                    keys.forEach { it.refresh() }
                    requestLayout()
                }
            }
            binding.keyboardFrameLayout.layoutParams = binding.keyboardFrameLayout.layoutParams.apply {
                height = keyboardHeightPx(activeProfile)
            }
        }
        keyboardViews[IMEMode.IME_KO]?.findViewById<pe.aioo.openmoa.view.KeyLayout>(R.id.constraintLayout)?.requestLayout()
        val action = if (info != null && info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION == 0)
            info.imeOptions and EditorInfo.IME_MASK_ACTION else EditorInfo.IME_ACTION_NONE
        for (mode in listOf(IMEMode.IME_KO, IMEMode.IME_EN, IMEMode.IME_EN_PUNCTUATION)) {
            keyboardViews[mode]?.findViewById<pe.aioo.openmoa.view.EditableKey>(R.id.enterKey)?.setEditorAction(action)
        }
        if (trialMode != null) {
            if (modeBeforeTrial == null) modeBeforeTrial = imeMode
            setKeyboard(trialMode)
            setShiftAutomatically()
            return
        }
        if (info != null && info.packageName == packageName && (info.privateImeOptions == PracticeActivity.DRILL || info.privateImeOptions == PracticeActivity.FIELD)) {
            setKeyboard(IMEMode.IME_KO)
            return
        }
        when ((info?.inputType ?: 0) and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER -> {
                setKeyboard(
                    when(imeMode) {
                        IMEMode.IME_KO,
                        IMEMode.IME_KO_PUNCTUATION,
                        IMEMode.IME_KO_NUMBER,
                        IMEMode.IME_KO_ARROW,
                        IMEMode.IME_KO_PHONE,
                        IMEMode.IME_EMOJI -> IMEMode.IME_KO_NUMBER
                        IMEMode.IME_EN,
                        IMEMode.IME_EN_PUNCTUATION,
                        IMEMode.IME_EN_NUMBER,
                        IMEMode.IME_EN_ARROW,
                        IMEMode.IME_EN_PHONE -> IMEMode.IME_EN_NUMBER
                    }
                )
            }
            InputType.TYPE_CLASS_PHONE -> {
                setKeyboard(
                    when(imeMode) {
                        IMEMode.IME_KO,
                        IMEMode.IME_KO_PUNCTUATION,
                        IMEMode.IME_KO_NUMBER,
                        IMEMode.IME_KO_ARROW,
                        IMEMode.IME_KO_PHONE,
                        IMEMode.IME_EMOJI -> IMEMode.IME_KO_PHONE
                        IMEMode.IME_EN,
                        IMEMode.IME_EN_PUNCTUATION,
                        IMEMode.IME_EN_NUMBER,
                        IMEMode.IME_EN_ARROW,
                        IMEMode.IME_EN_PHONE -> IMEMode.IME_EN_PHONE
                    }
                )
            }
            else -> {
                setKeyboard(if (koreanMode) IMEMode.IME_KO else IMEMode.IME_EN)
                setShiftAutomatically()
            }
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        otpViewActive = false
        renderClipboardOtp()
        inlineGeneration++
        if (::binding.isInitialized) {
            clearInlineSuggestions()
            binding.keyboardFrameLayout.cursorTools.resetGesture()
            binding.keyboardFrameLayout.keyPreview.dismiss()
            updateRhythmBar(null)
        }
        if (insertPanel != null || hanjaPanel != null) setKeyboard(imeMode)
        if (::keyboardViews.isInitialized) {
            val board = keyboardViews[imeMode]?.findViewById<View>(R.id.constraintLayout)
            (board as? pe.aioo.openmoa.view.KeyLayout)?.keys?.forEach { it.cancelHold() }
        }
        statistics.resetSession()
        modeBeforeTrial?.let { imeMode = it }
        modeBeforeTrial = null
        super.onFinishInputView(finishingInput)
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(
            oldSelStart,
            oldSelEnd,
            newSelStart,
            newSelEnd,
            candidatesStart,
            candidatesEnd
        )
        if (::binding.isInitialized) binding.keyboardFrameLayout.cursorTools.hasSelection =
            newSelStart >= 0 && newSelEnd >= 0 && newSelStart != newSelEnd
        if (otpCodes.isNotEmpty() && otpViewActive) renderClipboardOtp()
        if (composingText.isNotEmpty() &&
            (newSelStart != candidatesEnd || newSelEnd != candidatesEnd)
        ) {
            statistics.resetSession()
            finishComposing()
        }
    }

    override fun onDestroy() {
        inlineGeneration++
        if (::binding.isInitialized) binding.keyboardFrameLayout.onKeyMessage = null
        otpViewActive = false
        otpClip = null
        otpCodes = emptyList()
        otpHandler.removeCallbacks(expireOtp)
        otpWorker.shutdownNow()
        clipboardHistory.manager.removePrimaryClipChangedListener(clipListener)
        screenshotObserver?.stopWatching()
        screenshotObserver = null
        keyboardPreferences.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        super.onDestroy()
    }

    @SuppressLint("RestrictedApi")
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest {
        val styleBuilder = UiVersions.newStylesBuilder()
        val foregroundColor = MaterialColors.getColor(
            themedContext ?: this, R.attr.keyForeground,
            ContextCompat.getColor(this, R.color.key_foreground)
        )
        val style = InlineSuggestionUi.newStyleBuilder()
            .setSingleIconChipStyle(
                ViewStyle.Builder()
                    .setBackground(
                        Icon.createWithResource(this, R.drawable.selector_key_background)
                    )
                    .setPadding(toDp(4), toDp(4), toDp(4), toDp(4))
                    .build()
            )
            .setChipStyle(
                ViewStyle.Builder()
                    .setBackground(
                        Icon.createWithResource(this, R.drawable.selector_key_background)
                    )
                    .setPadding(toDp(4), toDp(4), toDp(4), toDp(4))
                    .build()
            )
            .setStartIconStyle(
                ImageViewStyle.Builder()
                    .setPadding(0, 0, 0, 0)
                    .setLayoutMargin(toDp(4), 0, toDp(4), 0)
                    .build()
            )
            .setEndIconStyle(
                ImageViewStyle.Builder()
                    .setPadding(0, 0, 0, 0)
                    .setLayoutMargin(toDp(4), 0, toDp(4), 0)
                    .build()
            )
            .setTitleStyle(
                TextViewStyle.Builder()
                    .setTextColor(foregroundColor)
                    .setPadding(0, 0, 0, 0)
                    .setLayoutMargin(toDp(4), 0, toDp(4), 0)
                    .setTextSize(14F)
                    .build()
            )
            .setSubtitleStyle(
                TextViewStyle.Builder()
                    .setTextColor(MaterialColors.getColor(themedContext ?: this, R.attr.keyForegroundMuted, foregroundColor))
                    .setPadding(0, 0, 0, 0)
                    .setLayoutMargin(toDp(4), 0, toDp(4), 0)
                    .setTextSize(14F)
                    .build()
            )
            .build()
        styleBuilder.addStyle(style)
        val styleBundle = styleBuilder.build()
        // According to the document, when this list has only one element,
        // the first element should be used repeatedly. But it doesn't work that way on 1Password.
        // So I decide on the size of this list as the number of suggestions.
        // https://developer.android.com/reference/android/view/inputmethod/InlineSuggestionsRequest.Builder#public-constructors_1
        val presentationSpecs = List(Config.maxSuggestionCount) {
            InlinePresentationSpec.Builder(
                Size(toDp(32), getHeight()), Size(toDp(640), getHeight())
            ).setStyle(styleBundle).build()
        }
        return InlineSuggestionsRequest.Builder(presentationSpecs)
            .setMaxSuggestionCount(Config.maxSuggestionCount)
            .build()
    }

    private fun getHeight(): Int {
        return toDp(32)
    }

    private fun toDp(pixel: Int): Int {
        return (pixel * resources.displayMetrics.density).roundToInt()
    }

    private fun clearInlineSuggestions() {
        binding.suggestionStripLayout.visibility = View.GONE
        binding.suggestionStripStartChipGroup.removeAllViews()
        binding.suggestionStripScrollableChipGroup.removeAllViews()
        binding.suggestionStripEndChipGroup.removeAllViews()
    }

    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        if (!this::binding.isInitialized) return false
        val generation = ++inlineGeneration
        clearInlineSuggestions()
        response.inlineSuggestions.forEach { inlineSuggestion ->
            val size = Size(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            inlineSuggestion.inflate(this, size, mainExecutor) { view ->
                if (view == null || generation != inlineGeneration) return@inflate
                binding.suggestionStripLayout.visibility = View.VISIBLE
                if (inlineSuggestion.info.isPinned) {
                    if (binding.suggestionStripStartChipGroup.isEmpty()) {
                        binding.suggestionStripStartChipGroup.addView(view)
                    } else {
                        binding.suggestionStripEndChipGroup.addView(view)
                    }
                } else {
                    binding.suggestionStripScrollableChipGroup.addView(view)
                }
            }
        }
        return true
    }
}
