package pe.aioo.openmoa.view.keyboardview

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.TextView
import pe.aioo.openmoa.R
import pe.aioo.openmoa.config.BoardPosition
import pe.aioo.openmoa.config.boardMargin
import pe.aioo.openmoa.config.boardPosition
import pe.aioo.openmoa.config.boardWidth
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.config.keyboardProfile
import pe.aioo.openmoa.config.numberPosition
import pe.aioo.openmoa.databinding.NumberViewBinding
import pe.aioo.openmoa.view.message.SpecialKey
import pe.aioo.openmoa.view.sendKeyMessage
import pe.aioo.openmoa.view.keytouchlistener.RepeatKeyTouchListener
import pe.aioo.openmoa.view.keytouchlistener.SimpleKeyTouchListener
import pe.aioo.openmoa.view.message.SpecialKeyMessage
import pe.aioo.openmoa.view.message.StringKeyMessage

class NumberView : FrameLayout {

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

    private lateinit var binding: NumberViewBinding
    internal var profile = context.keyboardProfile

    private fun init() {
        binding = NumberViewBinding.inflate(LayoutInflater.from(context), this, true)
        setOnTouchListeners()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val params = binding.root.layoutParams as LayoutParams
        val prefs = context.keyboardPreferences
        val numberPosition = prefs.numberPosition(profile)
        val position = numberPosition ?: when (val saved = prefs.boardPosition(profile, "ko")) {
            BoardPosition.SPLIT -> BoardPosition.RIGHT
            else -> saved
        }
        if ((profile == "wide" || numberPosition != null) && MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
            val available = MeasureSpec.getSize(widthMeasureSpec)
            val widthPercent = when {
                numberPosition == null -> prefs.boardWidth(profile, "ko", position)
                profile == "wide" -> 54
                else -> 88
            }
            val span = available * widthPercent / 100
            val margin = minOf(available - span, available * prefs.boardMargin(profile, "ko") / 100)
            params.width = span
            params.gravity = when (position) {
                BoardPosition.LEFT -> Gravity.LEFT
                BoardPosition.RIGHT -> Gravity.RIGHT
                else -> Gravity.CENTER_HORIZONTAL
            }
            params.leftMargin = if (position == BoardPosition.LEFT) margin else 0
            params.rightMargin = if (position == BoardPosition.RIGHT) margin else 0
        } else {
            params.width = LayoutParams.MATCH_PARENT
            params.leftMargin = 0
            params.rightMargin = 0
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setOnTouchListeners() {
        fun TextView.input(label: String) {
            setOnTouchListener(SimpleKeyTouchListener(context, StringKeyMessage(label), previewLabel = label))
        }
        binding.apply {
            plusKey.input("+")
            oneKey.input("1")
            twoKey.input("2")
            threeKey.input("3")
            minusKey.input("-")
            asteriskKey.input("*")
            fourKey.input("4")
            fiveKey.input("5")
            sixKey.input("6")
            dotKey.input(".")
            slashKey.input("/")
            sevenKey.input("7")
            eightKey.input("8")
            nineKey.input("9")
            backspaceKey.setOnTouchListener(
                RepeatKeyTouchListener(context, SpecialKeyMessage(SpecialKey.BACKSPACE))
            )
            languageKey.setOnTouchListener(
                SimpleKeyTouchListener(context, SpecialKeyMessage(SpecialKey.LANGUAGE))
            )
            hanjaNumberPunctuationKey.apply {
                contentDescription = "기호 전환, 길게 누르면 한자 변환"
                setOnClickListener { sendKeyMessage(SpecialKeyMessage(SpecialKey.HANJA_NUMBER_PUNCTUATION)) }
                setOnLongClickListener { sendKeyMessage(SpecialKeyMessage(SpecialKey.HANJA)); true }
            }
            zeroKey.input("0")
            spaceKey.setOnTouchListener(SimpleKeyTouchListener(context, StringKeyMessage(" ")))
            enterKey.setOnTouchListener(
                SimpleKeyTouchListener(context, SpecialKeyMessage(SpecialKey.ENTER))
            )
        }
    }

}
