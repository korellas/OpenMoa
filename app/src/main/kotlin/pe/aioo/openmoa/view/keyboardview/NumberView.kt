package pe.aioo.openmoa.view.keyboardview

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.TextView
import pe.aioo.openmoa.databinding.NumberViewBinding
import pe.aioo.openmoa.view.message.SpecialKey
import pe.aioo.openmoa.view.onKeyClickAndHold
import pe.aioo.openmoa.view.sendKeyMessage
import pe.aioo.openmoa.view.keytouchlistener.RepeatKeyTouchListener
import pe.aioo.openmoa.view.keytouchlistener.SimpleKeyTouchListener
import pe.aioo.openmoa.view.message.SpecialKeyMessage
import pe.aioo.openmoa.view.message.StringKeyMessage

class NumberView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null, defStyle: Int = 0) :
    NumberPadLayout(context, attrs, defStyle) {

    private val binding: NumberViewBinding

    init {
        binding = NumberViewBinding.inflate(LayoutInflater.from(context), this, true)
        setOnTouchListeners()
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
                onKeyClickAndHold(
                    click = { sendKeyMessage(SpecialKeyMessage(SpecialKey.HANJA_NUMBER_PUNCTUATION)) },
                    hold = { sendKeyMessage(SpecialKeyMessage(SpecialKey.HANJA)) }
                )
            }
            zeroKey.input("0")
            spaceKey.setOnTouchListener(SimpleKeyTouchListener(context, StringKeyMessage(" ")))
            enterKey.setOnTouchListener(
                SimpleKeyTouchListener(context, SpecialKeyMessage(SpecialKey.ENTER))
            )
        }
    }

}
