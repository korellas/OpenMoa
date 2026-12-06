package pe.aioo.openmoa.view.keyboardview

import android.annotation.SuppressLint
import pe.aioo.openmoa.view.sendKeyMessage
import android.content.Context
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.constraintlayout.widget.ConstraintLayout
import pe.aioo.openmoa.R
import pe.aioo.openmoa.config.Config
import pe.aioo.openmoa.config.BoardPosition
import pe.aioo.openmoa.config.boardPosition
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.config.keyboardProfile
import pe.aioo.openmoa.view.message.SpecialKey
import pe.aioo.openmoa.databinding.OpenMoaViewBinding
import pe.aioo.openmoa.view.keytouchlistener.CrossKeyTouchListener
import pe.aioo.openmoa.view.keytouchlistener.JaumKeyTouchListener
import pe.aioo.openmoa.view.keytouchlistener.RepeatKeyTouchListener
import pe.aioo.openmoa.view.keytouchlistener.SimpleKeyTouchListener
import pe.aioo.openmoa.view.message.SpecialKeyMessage
import pe.aioo.openmoa.view.message.StringKeyMessage

class OpenMoaView : ConstraintLayout {

    internal var recordTouch: ((String, String, Float, Float) -> Unit)? = null
    var collectStatistics: () -> Boolean = { false }


    constructor(context: Context) : super(context) {
        init()
    }
    constructor(context: Context, attrs: AttributeSet) : super(context, attrs) {
        init()
    }
    constructor(context: Context, attrs: AttributeSet, defStyle: Int) : super(
        context,
        attrs,
        defStyle
    ) {
        init()
    }

    private lateinit var binding: OpenMoaViewBinding
    private var measuringTap = false
    private var touchedMoeum: String? = null

    private val alignments = listOf(BoardPosition.LEFT, BoardPosition.CENTER, BoardPosition.RIGHT)
    private var positionBar: android.widget.LinearLayout? = null
    private var grip: View? = null

    private fun setPosition(position: BoardPosition) {
        context.keyboardPreferences.edit().putString("position.wide.ko", position.name).apply()
        binding.root.requestLayout()
    }

    private fun init() {
        binding = OpenMoaViewBinding.inflate(android.view.LayoutInflater.from(context), this, true)
        setOnTouchListeners()
        if (context.keyboardProfile != "wide") return
        val dp = resources.displayMetrics.density
        val bar = android.widget.LinearLayout(context)
        for (position in alignments) {
            val button = android.widget.Button(context, null, android.R.attr.borderlessButtonStyle).apply {
                text = position.label
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 13f)
                setPadding(0, 0, 0, 0)
                setOnClickListener { setPosition(position) }
            }
            bar.addView(button, android.widget.LinearLayout.LayoutParams((48*dp).toInt(), (48*dp).toInt()))
        }
        positionBar = bar
        addView(bar, LayoutParams((144*dp).toInt(), (48*dp).toInt()))
        val handle = View(context).apply {
            contentDescription = "자판 위치 변경"
            isFocusable = true
            val color = com.google.android.material.color.MaterialColors.getColor(context, R.attr.keyForegroundMuted, 0xff999999.toInt())
            background = android.graphics.drawable.InsetDrawable(android.graphics.drawable.GradientDrawable().apply {
                setColor(color); cornerRadius = 2*dp
            }, (22*dp).toInt(), 0, (22*dp).toInt(), 0)
            setOnClickListener {
                val current = context.keyboardPreferences.boardPosition("wide", "ko")
                setPosition(alignments[(alignments.indexOf(current) + 1) % alignments.size])
            }
            var down = 0f
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> down = event.rawX
                    MotionEvent.ACTION_UP -> {
                        if (kotlin.math.abs(event.rawX - down) < android.view.ViewConfiguration.get(context).scaledTouchSlop) v.performClick()
                        else {
                            val origin = IntArray(2)
                            this@OpenMoaView.getLocationOnScreen(origin)
                            val fraction = (event.rawX - origin[0]) / this@OpenMoaView.width
                            setPosition(if (fraction < .33f) BoardPosition.LEFT else if (fraction > .67f) BoardPosition.RIGHT else BoardPosition.CENTER)
                        }
                    }
                }
                true
            }
        }
        grip = handle
        addView(handle, LayoutParams((48*dp).toInt(), (48*dp).toInt()))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val bar = positionBar ?: return
        val handle = grip ?: return
        val board = binding.root
        val left = board.keys.minOf { it.left }
        val right = board.keys.maxOf { it.right }
        val useLeft = left >= width-right
        val spare = if (useLeft) left else width-right
        val top = (height - handle.measuredHeight)/2
        val position = context.keyboardPreferences.boardPosition(board.profile, "ko")
        val usable = board.profile == "wide" && position in alignments
        handle.visibility = if (usable && spare >= handle.measuredWidth) VISIBLE else INVISIBLE
        val handleX = if (useLeft) left-handle.measuredWidth else right
        handle.layout(handleX, top, handleX+handle.measuredWidth, top+handle.measuredHeight)
        bar.visibility = if (usable && spare >= bar.measuredWidth + handle.measuredWidth) VISIBLE else INVISIBLE
        val barX = if (useLeft) (handleX-bar.measuredWidth)/2 else (right+handle.measuredWidth+width-bar.measuredWidth)/2
        bar.layout(barX,top,barX+bar.measuredWidth,top+bar.measuredHeight)
        for (i in alignments.indices) {
            val option = bar.getChildAt(i) as android.widget.Button
            option.isSelected = alignments[i] == position
            option.stateDescription = if (option.isSelected) "선택됨" else null
            option.setTextColor(com.google.android.material.color.MaterialColors.getColor(context,
                if (option.isSelected) R.attr.keyForegroundLocked else R.attr.keyForeground, option.currentTextColor))
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setOnTouchListeners() {
        binding.apply {
            tildeKey.setOnTouchListener(SimpleKeyTouchListener(context, SpecialKeyMessage(SpecialKey.COPY)))
            ssangbieupKey.setOnTouchListener(JaumKeyTouchListener(context, "ㅃ") { collectStatistics() })
            ssangjieutKey.setOnTouchListener(JaumKeyTouchListener(context, "ㅉ") { collectStatistics() })
            ssangdigeutKey.setOnTouchListener(JaumKeyTouchListener(context, "ㄸ") { collectStatistics() })
            ssanggiyeokKey.setOnTouchListener(JaumKeyTouchListener(context, "ㄲ") { collectStatistics() })
            ssangsiotKey.setOnTouchListener(JaumKeyTouchListener(context, "ㅆ") { collectStatistics() })
            emojiKey.setOnTouchListener(
                SimpleKeyTouchListener(context, StringKeyMessage("#"))
            )
            caretKey.setOnTouchListener(SimpleKeyTouchListener(context, SpecialKeyMessage(SpecialKey.PASTE)))
            bieupKey.setOnTouchListener(JaumKeyTouchListener(context, "ㅂ") { collectStatistics() })
            jieutKey.setOnTouchListener(JaumKeyTouchListener(context, "ㅈ") { collectStatistics() })
            digeutKey.setOnTouchListener(JaumKeyTouchListener(context, "ㄷ") { collectStatistics() })
            giyeokKey.setOnTouchListener(JaumKeyTouchListener(context, "ㄱ") { collectStatistics() })
            siotKey.setOnTouchListener(JaumKeyTouchListener(context, "ㅅ") { collectStatistics() })
            backspaceKey.setOnTouchListener(
                RepeatKeyTouchListener(context, SpecialKeyMessage(SpecialKey.BACKSPACE))
            )
            semicolonKey.setOnTouchListener(
                SimpleKeyTouchListener(context, StringKeyMessage("~"))
            )
            mieumKey.setOnTouchListener(JaumKeyTouchListener(context, "ㅁ") { collectStatistics() })
            nieunKey.setOnTouchListener(JaumKeyTouchListener(context, "ㄴ") { collectStatistics() })
            ieungKey.setOnTouchListener(JaumKeyTouchListener(context, "ㅇ") { collectStatistics() })
            rieulKey.setOnTouchListener(JaumKeyTouchListener(context, "ㄹ") { collectStatistics() })
            hieutKey.setOnTouchListener(JaumKeyTouchListener(context, "ㅎ") { collectStatistics() })
            asteriskKey.setOnTouchListener(
                SimpleKeyTouchListener(context, SpecialKeyMessage(SpecialKey.SETTINGS))
            )
            kieukKey.setOnTouchListener(JaumKeyTouchListener(context, "ㅋ") { collectStatistics() })
            tieutKey.setOnTouchListener(JaumKeyTouchListener(context, "ㅌ") { collectStatistics() })
            chieutKey.setOnTouchListener(JaumKeyTouchListener(context, "ㅊ") { collectStatistics() })
            pieupKey.setOnTouchListener(JaumKeyTouchListener(context, "ㅍ") { collectStatistics() })
            for (key in listOf(iKey, euKey, araeaKey)) {
                key.setOnTouchListener(SimpleKeyTouchListener(context, StringKeyMessage(key.text.toString())))
            }
            languageKey.setOnTouchListener(
                SimpleKeyTouchListener(context, SpecialKeyMessage(SpecialKey.LANGUAGE))
            )
            hanjaNumberPunctuationKey.setOnTouchListener(
                SimpleKeyTouchListener(
                    context, SpecialKeyMessage(SpecialKey.HANJA_NUMBER_PUNCTUATION)
                )
            )
            spaceKey.setOnTouchListener(SimpleKeyTouchListener(context, StringKeyMessage(" ")))
            commaQuestionDotExclamationKey.setOnTouchListener(
                CrossKeyTouchListener(
                    context,
                    listOf(
                        StringKeyMessage(","),
                        StringKeyMessage("!"),
                        StringKeyMessage("."),
                        StringKeyMessage("?"),
                    ),
                )
            )
            enterKey.setOnTouchListener(
                SimpleKeyTouchListener(context, SpecialKeyMessage(SpecialKey.ENTER))
            )
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val board = binding.root
        val x = ev.x - board.left
        val y = ev.y - board.top
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) measuringTap = board.targetTap?.invoke(board,x,y) == true
        if (measuringTap) {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) measuringTap = false
            return true
        }
        if ((ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN) && collectStatistics()) {
            val i = ev.actionIndex
            val px = ev.getX(i) - board.left
            val py = ev.getY(i) - board.top
            val physical = board.keys.firstOrNull { it.visibility == VISIBLE && px >= it.left && px < it.right &&
                py >= it.top && py < it.bottom }
            if (physical != null) recordTouch?.invoke(board.touchMapScope, physical.defaultLabel,
                (px - physical.left) / physical.width, (py - physical.top) / physical.height)
        }
        touchedMoeum.let { moeum ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_MOVE -> {
                    if (ev.action == MotionEvent.ACTION_DOWN ||
                        (ev.action == MotionEvent.ACTION_MOVE && touchedMoeum != null)
                    ) {
                        val key = if (board.usingDensity || board.usingDeleteEdge) board.resolvedKey(x,y) else
                            listOf(binding.iKey, binding.euKey, binding.araeaKey).firstOrNull {
                                x >= it.left && x < it.right && y >= it.top && y < it.bottom
                            }
                        if (key != null && (key === binding.iKey || key === binding.euKey || key === binding.araeaKey) && !key.hasAssignment) {
                            if (ev.action == MotionEvent.ACTION_DOWN && board.sentenceReceiver() != null)
                                board.onSentenceDown?.invoke(board,x,y)
                            val vowel = key.defaultLabel
                            if (moeum != vowel) {
                                binding.iKey.isPressed = key === binding.iKey
                                binding.euKey.isPressed = key === binding.euKey
                                binding.araeaKey.isPressed = key === binding.araeaKey
                                if (Config.hapticFeedback) key.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_PRESS)
                                if (moeum != null) sendKeyMessage(StringKeyMessage(moeum))
                            }
                            touchedMoeum = vowel
                            return true
                        }
                    }
                    Unit
                }
                MotionEvent.ACTION_UP -> {
                    if (moeum != null) {
                        binding.iKey.isPressed = false
                        binding.euKey.isPressed = false
                        binding.araeaKey.isPressed = false
                        sendKeyMessage(StringKeyMessage(moeum))
                        touchedMoeum = null
                        return true
                    }
                    Unit
                }
                MotionEvent.ACTION_CANCEL -> {
                    touchedMoeum = null
                    listOf(binding.iKey, binding.euKey, binding.araeaKey).forEach { it.isPressed = false }
                }
                else -> Unit
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}
