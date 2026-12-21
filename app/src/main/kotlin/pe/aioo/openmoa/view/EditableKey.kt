package pe.aioo.openmoa.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.util.AttributeSet
import android.view.inputmethod.EditorInfo
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.TextView
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.R
import pe.aioo.openmoa.config.*
import pe.aioo.openmoa.hangul.MoeumGestureProcessor
import pe.aioo.openmoa.view.message.SpecialKey
import pe.aioo.openmoa.view.message.SpecialKeyMessage
import pe.aioo.openmoa.view.message.LiteralKeyMessage
import kotlin.math.hypot
import kotlin.math.roundToInt

@SuppressLint("AppCompatCustomView")
class EditableKey(context: Context, attrs: AttributeSet) : TextView(context, attrs) {
    private lateinit var board: KeyLayout
    private val prefs = context.keyboardPreferences
    private val density = resources.displayMetrics.density
    private val defaultFont = (textSize / density).roundToInt()
    private val hintTextPx = 11f * density
    private val hintPaint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = hintTextPx
        textAlign = Paint.Align.RIGHT
        color = MaterialColors.getColor(context, R.attr.keyForegroundMuted, currentTextColor)
    }
    private val alternates: String
    private val punctuationPalette get() = id == R.id.commaQuestionDotExclamationKey && holdLabel == null
    private var holdPopup: HoldPopup? = null
    private var movedAfterHold = false
    private val defaultHold: String?
    private val defaultHoldFunction: String?
    private var symbol = when (id) {
        R.id.tildeKey -> R.drawable.ic_copy
        R.id.caretKey -> R.drawable.ic_clipboard
        R.id.asteriskKey -> R.drawable.ic_adjust
        R.id.backspaceKey -> R.drawable.ic_erase
        R.id.shiftKey -> R.drawable.ic_shift
        R.id.enterKey -> R.drawable.ic_enter
        else -> 0
    }.let { if (it == 0) null else context.getDrawable(it)?.mutate() }
    private var tapLabel: String? = null
    private var holdLabel: String? = null
    private var holdCaption: String? = null
    private var down: MotionEvent? = null
    private var originX = 0f
    private var originY = 0f
    internal var redirectedDown = false
        private set
    private var reach = 0f
    private val ink = android.graphics.Rect()
    private var dragSlop = 0f
    private var forwarded = false
    private var consumedHold = false
    var editing = false
    internal var previewsTap = false
    val keyId get() = "${board.tag}.${resources.getResourceEntryName(id)}"
    internal val boardProfile get() = board.profile
    internal val geometryId get() = when (id) {
        R.id.nextKey -> R.id.shiftKey
        R.id.arrowKey -> R.id.commaQuestionDotExclamationKey
        else -> id
    }
    val geometryPrefix get() = "${board.profile}.${board.geometryLanguage}.${resources.getResourceEntryName(geometryId)}."
    // The editor action changes the enter key's caption, but its touch tile stays the same.
    val defaultLabel get() = if (id == R.id.enterKey) resources.getString(R.string.key_enter) else text.toString()
    val hasAssignment get() = tapLabel != null || holdLabel != null

    init {
        val values = context.obtainStyledAttributes(attrs, R.styleable.EditableKey)
        alternates = values.getString(R.styleable.EditableKey_holdAlternates).orEmpty()
        defaultHold = values.getString(R.styleable.EditableKey_holdText)
        defaultHoldFunction = values.getString(R.styleable.EditableKey_holdFunction)
        val function = values.getBoolean(R.styleable.EditableKey_functionKey, false)
        values.recycle()
        val base = MaterialColors.getColor(context, R.attr.keyBackground, 0)
        val isLetter = text.singleOrNull()?.let { it in "ㅃㅉㄸㄲㅆ" } == true
        val normal = if (id == R.id.enterKey) MaterialColors.getColor(context, R.attr.enterSurface,
            if (function) MaterialColors.getColor(context, R.attr.functionKeyBackground, base) else base)
        else if (function && !isLetter) MaterialColors.getColor(context, R.attr.functionKeyBackground, base) else base
        fun face(color: Int) = InsetDrawable(GradientDrawable().apply {
            setColor(color)
            cornerRadius = 8 * density
        }, (3f * density).roundToInt(), (2.9f * density).roundToInt(),
            (3f * density).roundToInt(), (2.9f * density).roundToInt())
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), face(MaterialColors.getColor(context, R.attr.keyBackgroundPressed, normal)))
            addState(intArrayOf(), face(normal))
        }
        includeFontPadding = false
        setPadding(0, 0, 0, 0)
        typeface = context.keyTypeface
        if (function && !isLetter) setTextColor(MaterialColors.getColor(context, R.attr.functionInk, currentTextColor))
        paint.isFakeBoldText = false
        gravity = Gravity.CENTER
        maxLines = 1
        setHorizontallyScrolling(false)
        ellipsize = TextUtils.TruncateAt.END
    }

    fun configure(layout: KeyLayout) {
        board = layout
        refresh()
    }

    fun dimension(field: KeyDimension): Int = prefs.getInt(geometryPrefix + field.name,
        if (field != KeyDimension.FONT) field.initial else when {
            id == R.id.spaceKey || id == R.id.splitSpaceKey -> 12
            text.toString() in listOf("ㅃ","ㅉ","ㄸ","ㄲ","ㅆ") || text.singleOrNull()?.isDigit() == true -> 18
            board.tag == "ko" && text.singleOrNull()?.let { it in 'ㄱ'..'ㅣ' || it == 'ㆍ' } == true -> 22
            defaultFont < 16 || (id == R.id.enterKey && text.toString() != defaultLabel && assignmentLabel("tap") == null) -> 15
            else -> defaultFont
        })

    private fun functionFor(press: String): String? {
        val default = if (press == "hold") defaultHoldFunction else null
        if (board.isSymbolBoard) return default
        val prefix = "$keyId.$press"
        if (prefs.contains("$prefix.text")) return null
        return prefs.getString("$prefix.function", default)
    }

    fun assignmentLabel(press: String): String? {
        val function = functionFor(press)
        if (function != null) return assignableFunctions[SpecialKey.valueOf(function)]
        return prefs.getString("$keyId.$press.text", if (press == "hold") defaultHold else null)
    }

    fun setEditorAction(action: Int) {
        val (caption, icon) = when (action) {
            EditorInfo.IME_ACTION_SEARCH -> "검색" to R.drawable.ic_action_search
            EditorInfo.IME_ACTION_GO -> "이동" to R.drawable.ic_action_go
            EditorInfo.IME_ACTION_NEXT -> "다음" to R.drawable.ic_action_next
            EditorInfo.IME_ACTION_SEND -> "전송" to R.drawable.ic_action_send
            EditorInfo.IME_ACTION_DONE -> "완료" to R.drawable.ic_action_done
            else -> defaultLabel to R.drawable.ic_enter
        }
        text = caption
        symbol = context.getDrawable(icon)?.mutate()
        refresh()
    }

    fun refresh() {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, dimension(KeyDimension.FONT).toFloat())
        if (id == R.id.enterKey) setTextColor(MaterialColors.getColor(context, R.attr.enterInk,
            MaterialColors.getColor(context, R.attr.keyForegroundLocked, currentTextColor)))
        showNumberHints = prefs.getBoolean("numberHints", true)
        tapLabel = assignmentLabel("tap")
        holdLabel = assignmentLabel("hold")
        val hold = holdLabel
        holdCaption = when {
            punctuationPalette -> "문장부호"
            hold == null || hold.singleOrNull()?.isDigit() == true -> null
            prefs.contains("$keyId.hold.text") && !prefs.getBoolean("userPhraseHints", true) -> null
            else -> when (functionFor("hold")) {
                SpecialKey.IMGBB.name -> "ImgBB"
                SpecialKey.HANJA.name -> "한자"
                else -> hold.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
            }
        }
        contentDescription = tapLabel ?: when (id) {
            R.id.tildeKey -> "복사"
            R.id.caretKey -> "붙여넣기"
            R.id.asteriskKey -> "설정"
            R.id.backspaceKey -> "지우기"
            R.id.spaceKey, R.id.splitSpaceKey -> "띄어쓰기"
            R.id.enterKey -> if (text.toString() == defaultLabel) "엔터" else text
            else -> text
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val label = tapLabel
        val symbol = this.symbol
        val insetX = 3f * density
        val insetY = 2.9f * density
        val hintSize = minOf(hintTextPx, height * .19f)
        hintPaint.textSize = hintSize
        val hintTop = insetY + 4 * density
        val hintBottom = insetY
        val centerY = height / 2f
        val mainTop: Float
        if (label == null && (id == R.id.spaceKey || id == R.id.splitSpaceKey)) {
            val language = if (board.isSymbolBoard) text.toString() else if (board.tag == "en") "English" else "한국어"
            paint.color = hintPaint.color
            mainTop = centerY - (paint.descent() - paint.ascent()) / 2
            canvas.drawText(language, (width - paint.measureText(language)) / 2,
                centerY - (paint.ascent() + paint.descent()) / 2, paint)
        } else if (label == null && symbol != null &&
            (id != R.id.shiftKey || text.toString() != "⬆︎")) {
            val size = minOf(textSize * 1.12f, width * .64f, height * .62f).roundToInt()
            val left = (width - size) / 2
            val top = (centerY - size / 2f).roundToInt()
            mainTop = top.toFloat()
            val color = if (id == R.id.enterKey && isPressed) MaterialColors.getColor(context, R.attr.keyForeground, currentTextColor) else currentTextColor
            symbol.setTint(color)
            symbol.setBounds(left, top, left + size, top + size)
            symbol.draw(canvas)
        } else {
            val requested = paint.textSize
            paint.textSize = minOf(requested, (height - insetY - hintBottom).coerceAtLeast(1f) * requested / paint.fontSpacing)
            val textWidth = (width - 8 * density).coerceAtLeast(0f)
            val value = if (id == R.id.commaQuestionDotExclamationKey && label == null) {
                val fullWidth = paint.measureText(text, 0, text.length)
                if (fullWidth > textWidth) paint.textSize *= textWidth / fullWidth
                text
            } else TextUtils.ellipsize(label ?: text, paint, textWidth, TextUtils.TruncateAt.END)
            paint.color = if (id == R.id.enterKey && isPressed) MaterialColors.getColor(context, R.attr.keyForeground, currentTextColor) else currentTextColor
            val glyph = value.toString()
            paint.getTextBounds(glyph, 0, glyph.length, ink)
            // Optical centering also works for isolated Hangul jamo drawn by a fallback font.
            val baseline = if (board.tag == "en" && glyph.length == 1 && glyph[0].lowercaseChar() in 'a'..'z')
                centerY - (paint.ascent() + paint.descent()) / 2 else centerY - ink.exactCenterY()
            mainTop = baseline + ink.top
            canvas.drawText(glyph, width / 2f - ink.exactCenterX(), baseline, paint)
            paint.textSize = requested
        }
        val caption = holdCaption
        if (!caption.isNullOrBlank() && caption.codePointCount(0, caption.length) == 1) {
            hintPaint.textSize = minOf(13f * density, height * .35f)
            hintPaint.getTextBounds(caption, 0, caption.length, ink)
            val top = insetY + density
            val room = (mainTop - top - density).coerceAtLeast(0f)
            if (ink.height() > room) {
                hintPaint.textSize *= room / ink.height()
                hintPaint.getTextBounds(caption, 0, caption.length, ink)
            }
            canvas.drawText(caption, width - insetX - 3 * density, top - ink.top, hintPaint)
        } else if (!caption.isNullOrBlank()) {
            val room = (mainTop - hintTop - density).coerceAtLeast(0f)
            hintPaint.textSize = minOf(hintSize, room)
            val maxWidth = width * .8f
            val shown = TextUtils.ellipsize(caption, hintPaint, maxWidth, TextUtils.TruncateAt.END)
            canvas.drawText(shown, 0, shown.length, width - insetX - 6 * density, hintTop - hintPaint.ascent(), hintPaint)
        } else if (showNumberHints && holdLabel?.singleOrNull()?.isDigit() == true) {
            canvas.drawText(holdLabel!!, width - insetX - 6 * density, hintTop - hintPaint.ascent(), hintPaint)
        }
    }

    private var showNumberHints = true

    override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (editing) {
            info.contentDescription = "$defaultLabel 키 편집"
            return
        }
        val hold = holdLabel ?: if (punctuationPalette) "문장부호" else return
        info.contentDescription = "${contentDescription}, 길게 누르면 $hold"
    }

    fun practiceStroke(key: String, angle: Double?, vowel: String?) = board.practiceStroke(key, angle, vowel, reach / density)

    internal val sentenceReceiver get() = board.sentenceReceiver()
    internal val inputHand get() = board.inputHand
    internal val distributionScope get() = board.touchMapScope
    internal val layoutScope get() = board.adaptiveScope
    internal fun codaCandidate() = board.codaCandidate(defaultLabel, left + originX, top + originY)
    internal fun contextCandidate(vowel: String?) = board.contextHit(this, left + originX, top + originY, vowel)
    internal val checkAngles get() = board.contextAngle != null && !board.overlapping && !redirectedDown &&
        defaultLabel in board.densityCells && minOf(originX, width - originX) >= width * .2f &&
        minOf(originY, height - originY) >= height * .2f

    internal fun adjustedVowel(gesture: MoeumGestureProcessor): String? {
        val alternative = gesture.alternative ?: return null
        if (!checkAngles) return null
        val width = board.contextAngle?.invoke(defaultLabel, gesture.vowel ?: return null, alternative.vowel) ?: return null
        return alternative.vowel.takeIf { alternative.degrees < width }
    }

    internal fun isRedirectedAt(x: Float, y: Float) = board.boundaryAdjusted &&
        (x < left || x >= right || y < top || y >= bottom || board.adaptive.hit(x, y) != defaultLabel)
    internal fun tapCell(): Pair<String, Int>? {
        val point = board.physical(left + originX, top + originY, "") ?: return null
        val bin = pe.aioo.openmoa.stats.InputStatistics.touchBin(point.x, point.y) ?: return null
        return point.key to bin
    }
    internal val reachDp get() = reach / density

    private fun sendAssignment(press: String) {
        val function = functionFor(press)
        if (function != null) sendKeyMessage(SpecialKeyMessage(SpecialKey.valueOf(function)))
        else assignmentLabel(press)?.let(::sendLiteral)
    }

    private fun sendLiteral(value: String) = sendKeyMessage(LiteralKeyMessage(value))

    private val longPress = Runnable {
        if (previewsTap) keyboardFrame?.keyPreview?.cancel(this)
        consumedHold = true
        if (prefs.keyboardHaptics) performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        val palette = punctuationPalette
        val labels = if (palette) listOf(".", "#", "*", "♡", "^", "~", ":", "@", "'", "!", "?", ",")
        else {
            val custom = prefs.contains("$keyId.hold.text") || prefs.contains("$keyId.hold.function")
            val letters = if (custom) "" else if (text.firstOrNull()?.isUpperCase() == true)
                alternates.uppercase() else alternates
            listOf(holdLabel ?: return@Runnable) + letters.map(Char::toString)
        }
        holdPopup = HoldPopup(this, labels, palette) { index ->
            if (!palette && index == 0) sendAssignment("hold") else sendLiteral(labels[index])
        }
    }

    // Defer the original DOWN so a mapped hold cannot also trigger a repeat or shift action.
    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (previewsTap && !editing) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> keyboardFrame?.keyPreview?.show(this, tapLabel ?: text)
                MotionEvent.ACTION_UP -> keyboardFrame?.keyPreview?.release(this)
                MotionEvent.ACTION_CANCEL -> keyboardFrame?.keyPreview?.cancel(this)
            }
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                originX = event.x
                originY = event.y
                reach = 0f
                redirectedDown = isRedirectedAt(left + originX, top + originY)
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                for (i in 0 until event.historySize) {
                    reach = maxOf(reach, hypot(event.getHistoricalX(i) - originX, event.getHistoricalY(i) - originY))
                }
                reach = maxOf(reach, hypot(event.x - originX, event.y - originY))
            }
        }
        if (editing || (!hasAssignment && !punctuationPalette)) return super.dispatchTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelHold()
                val label = defaultLabel
                val distance = if (label.length == 1 && label[0] in 'ㄱ'..'ㅎ')
                    context.keyDistancePx(board.profile, label, inputHand)
                else prefs.keyDistance(board.profile, label, inputHand) * density
                dragSlop = minOf(ViewConfiguration.get(context).scaledTouchSlop.toFloat(), distance)
                down = MotionEvent.obtain(event)
                isPressed = true
                keyPressFeedback(event)
                if (holdLabel != null || punctuationPalette) postDelayed(longPress, prefs.holdDelayMs())
            }
            MotionEvent.ACTION_MOVE -> {
                val start = down ?: return true
                if (consumedHold) {
                    trackHold(event)
                    return true
                }
                if (!forwarded && reach >= dragSlop) {
                    removeCallbacks(longPress)
                    forwarded = true
                    super.dispatchTouchEvent(start)
                }
                if (forwarded) super.dispatchTouchEvent(event)
            }
            MotionEvent.ACTION_UP -> {
                if (down == null) return true
                if (consumedHold) {
                    trackHold(event)
                    holdPopup?.release(event.x >= 0 && event.x < width && event.y >= 0 && event.y < height)
                } else {
                    if (!forwarded && tapLabel != null) sendAssignment("tap")
                    else {
                        if (!forwarded) down?.let { super.dispatchTouchEvent(it) }
                        super.dispatchTouchEvent(event)
                    }
                }
                clearTouch()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (forwarded) super.dispatchTouchEvent(event)
                cancelHold()
            }
        }
        return true
    }

    private fun trackHold(event: MotionEvent) {
        if (hypot(event.x - originX, event.y - originY) > ViewConfiguration.get(context).scaledTouchSlop)
            movedAfterHold = true
        if (punctuationPalette || movedAfterHold) holdPopup?.track(event.rawX, event.rawY)
    }

    fun cancelHold() {
        holdPopup?.dismiss()
        holdPopup = null
        clearTouch()
    }

    private fun clearTouch() {
        removeCallbacks(longPress)
        down?.recycle()
        down = null
        isPressed = false
        forwarded = false
        consumedHold = false
        movedAfterHold = false
    }

    override fun onDetachedFromWindow() {
        cancelHold()
        super.onDetachedFromWindow()
    }
}
