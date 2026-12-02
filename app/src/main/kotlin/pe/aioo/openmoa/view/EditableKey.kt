package pe.aioo.openmoa.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.TextView
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.R
import pe.aioo.openmoa.config.*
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
    private val defaultFont = TypedValue.deriveDimension(TypedValue.COMPLEX_UNIT_SP, textSize, resources.displayMetrics).roundToInt()
    private val hintTextPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9f, resources.displayMetrics)
    private val hintPaint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = hintTextPx
        textAlign = Paint.Align.RIGHT
        color = MaterialColors.getColor(context, R.attr.keyForegroundMuted, currentTextColor)
    }
    private val alternates: String
    private val punctuationPalette get() = id == R.id.commaQuestionDotExclamationKey && holdLabel == null
    private var holdPopup: HoldPopup? = null
    private var movedAfterHold = false
    val defaultHold: String?
    private val symbol = when (id) {
        R.id.tildeKey -> R.drawable.ic_copy
        R.id.caretKey -> R.drawable.ic_clipboard
        R.id.asteriskKey -> R.drawable.ic_adjust
        R.id.backspaceKey -> R.drawable.ic_erase
        else -> 0
    }.let { if (it == 0) null else context.getDrawable(it)?.mutate() }
    private var tapLabel: String? = null
    private var holdLabel: String? = null
    private var down: MotionEvent? = null
    private var originX = 0f
    private var originY = 0f
    private var reach = 0f
    private val ink = android.graphics.Rect()
    private var dragSlop = 0f
    private var forwarded = false
    private var consumedHold = false
    var editing = false
    val keyId get() = "${board.tag}.${resources.getResourceEntryName(id)}"
    internal val boardProfile get() = board.profile
    val geometryPrefix get() = "${board.profile}.$keyId."
    val defaultLabel get() = text.toString()
    val hasAssignment get() = tapLabel != null || holdLabel != null

    init {
        val values = context.obtainStyledAttributes(attrs, R.styleable.EditableKey)
        alternates = values.getString(R.styleable.EditableKey_holdAlternates).orEmpty()
        defaultHold = values.getString(R.styleable.EditableKey_holdText)
        val function = values.getBoolean(R.styleable.EditableKey_functionKey, false)
        values.recycle()
        val base = MaterialColors.getColor(context, R.attr.keyBackground, 0)
        val normal = if (function) MaterialColors.getColor(context, R.attr.functionKeyBackground, base) else base
        fun face(color: Int) = InsetDrawable(GradientDrawable().apply {
            setColor(color)
            cornerRadius = 5 * density
        }, (4.3f * density).roundToInt(), (2.9f * density).roundToInt(),
            (4.3f * density).roundToInt(), (2.9f * density).roundToInt())
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), face(MaterialColors.getColor(context, R.attr.keyBackgroundPressed, normal)))
            addState(intArrayOf(), face(normal))
        }
        includeFontPadding = false
        setPadding(0, 0, 0, 0)
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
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
        if (field == KeyDimension.FONT && board.tag == "ko" && defaultFont == 20) 23
        else if (field == KeyDimension.FONT) defaultFont else field.initial)

    private fun functionFor(press: String): String? {
        val prefix = "$keyId.$press"
        if (prefs.contains("$prefix.text")) return null
        return prefs.getString("$prefix.function",
            if (press == "hold") when (id) {
                R.id.emojiKey -> SpecialKey.EMOJI.name
                R.id.caretKey -> SpecialKey.PASTE.name
                R.id.pieupKey -> SpecialKey.IMGBB.name
                R.id.spaceKey, R.id.splitSpaceKey -> SpecialKey.CLIPBOARD.name
                else -> null
            } else null)
    }

    fun assignmentLabel(press: String): String? {
        val function = functionFor(press)
        if (function != null) return assignableFunctions[SpecialKey.valueOf(function)]
        return prefs.getString("$keyId.$press.text", if (press == "hold") defaultHold else null)
    }

    fun refresh() {
        textSize = dimension(KeyDimension.FONT).toFloat()
        tapLabel = assignmentLabel("tap")
        holdLabel = assignmentLabel("hold")
        contentDescription = tapLabel ?: when (id) {
            R.id.tildeKey -> "복사"
            R.id.caretKey -> "클립보드"
            R.id.asteriskKey -> "설정"
            R.id.backspaceKey -> "지우기"
            else -> text
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val label = tapLabel
        val insetX = 4.3f * density
        val insetY = 2.9f * density
        val hintSize = minOf(hintTextPx, height * .19f)
        hintPaint.textSize = hintSize
        val hintTop = insetY + density
        val hintBottom = if (holdLabel != null) hintTop + hintPaint.descent() - hintPaint.ascent() else insetY
        val centerY = (hintBottom + height - insetY) / 2
        if (label == null && (id == R.id.spaceKey || id == R.id.splitSpaceKey)) {
            paint.color = currentTextColor
            val mid = width / 2f
            val half = minOf(width * .18f, textSize * .85f)
            val y = height * .54f
            val line = (textSize * .075f).coerceAtLeast(1f)
            canvas.drawRoundRect(mid-half, y, mid+half, y+line, line/2, line/2, paint)
            canvas.drawRoundRect(mid-half, y-textSize*.17f, mid-half+line, y+line, line/2, line/2, paint)
            canvas.drawRoundRect(mid+half-line, y-textSize*.17f, mid+half, y+line, line/2, line/2, paint)
        } else if (label == null && symbol != null) {
            val size = minOf(textSize * 1.12f, width * .64f, height * .62f).roundToInt()
            val left = (width - size) / 2
            val top = (centerY - size / 2f).roundToInt()
            symbol.setTint(currentTextColor)
            symbol.setBounds(left, top, left + size, top + size)
            symbol.draw(canvas)
        } else {
            val requested = paint.textSize
            paint.textSize = minOf(requested, (height - insetY - hintBottom).coerceAtLeast(1f) * requested / paint.fontSpacing)
            val value = TextUtils.ellipsize(label ?: text, paint, (width - 8 * density).coerceAtLeast(0f), TextUtils.TruncateAt.END)
            paint.color = currentTextColor
            val glyph = value.toString()
            paint.getTextBounds(glyph, 0, glyph.length, ink)
            // Optical centering also works for isolated Hangul jamo drawn by a fallback font.
            val baseline = if (board.tag == "en" && glyph.length == 1 && glyph[0].lowercaseChar() in 'a'..'z')
                centerY - (paint.ascent() + paint.descent()) / 2 else centerY - ink.exactCenterY()
            canvas.drawText(glyph, width / 2f - ink.exactCenterX(), baseline, paint)
            paint.textSize = requested
        }
        holdLabel?.let {
            val hint = TextUtils.ellipsize(it, hintPaint, (width - 10 * density).coerceAtLeast(0f), TextUtils.TruncateAt.END)
            canvas.drawText(hint.toString(), width - insetX - 2 * density, hintTop - hintPaint.ascent(), hintPaint)
        }
    }

    fun practiceStroke(key: String, angle: Double?, vowel: String?) = board.practiceStroke(key, angle, vowel, reach / density)

    internal val sentenceReceiver get() = board.sentenceReceiver()
    internal val inputHand get() = board.inputHand
    internal val layoutScope get() = board.adaptiveScope
    internal fun codaCandidate() = board.codaCandidate(defaultLabel, left + originX, top + originY)
    internal val reachDp get() = reach / density

    private fun sendAssignment(press: String) {
        val function = functionFor(press)
        if (function != null) sendKeyMessage(SpecialKeyMessage(SpecialKey.valueOf(function)))
        else assignmentLabel(press)?.let(::sendLiteral)
    }

    private fun sendLiteral(value: String) = sendKeyMessage(LiteralKeyMessage(value))

    private val longPress = Runnable {
        consumedHold = true
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        val palette = punctuationPalette
        val labels = if (palette) listOf(".", "#", "*", "♡", "^", "~", "…", "@", "'", "!", "?", ",")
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
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { originX = event.x; originY = event.y; reach = 0f }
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
                performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_PRESS)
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
