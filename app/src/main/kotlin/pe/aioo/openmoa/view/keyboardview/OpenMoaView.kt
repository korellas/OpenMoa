package pe.aioo.openmoa.view.keyboardview

import android.annotation.SuppressLint
import pe.aioo.openmoa.view.sendKeyMessage
import android.content.Context
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import androidx.constraintlayout.widget.ConstraintLayout
import pe.aioo.openmoa.R
import pe.aioo.openmoa.config.Config
import pe.aioo.openmoa.view.message.SpecialKey
import pe.aioo.openmoa.databinding.OpenMoaViewBinding
import pe.aioo.openmoa.view.keytouchlistener.CrossKeyTouchListener
import pe.aioo.openmoa.view.keytouchlistener.JaumKeyTouchListener
import pe.aioo.openmoa.view.keytouchlistener.RepeatKeyTouchListener
import pe.aioo.openmoa.view.keytouchlistener.SimpleKeyTouchListener
import pe.aioo.openmoa.view.message.SpecialKeyMessage
import pe.aioo.openmoa.view.message.StringKeyMessage

class OpenMoaView : ConstraintLayout {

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
    private var touchedMoeum: String? = null

    private fun init() {
        binding = OpenMoaViewBinding.inflate(android.view.LayoutInflater.from(context), this, true)
        setOnTouchListeners()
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
            caretKey.setOnTouchListener(SimpleKeyTouchListener(context, SpecialKeyMessage(SpecialKey.CLIPBOARD)))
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
        touchedMoeum.let { moeum ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_MOVE -> {
                    if (ev.action == MotionEvent.ACTION_DOWN ||
                        (ev.action == MotionEvent.ACTION_MOVE && touchedMoeum != null)
                    ) {
                        binding.iKey.apply {
                            if (!hasAssignment && ev.x in x..x + width && ev.y in y..y + height) {
                                if (moeum != "ㅣ") {
                                    isPressed = true
                                    binding.euKey.isPressed = false
                                    binding.araeaKey.isPressed = false
                                    if (Config.hapticFeedback) {
                                        performHapticFeedback(
                                            HapticFeedbackConstants.KEYBOARD_PRESS
                                        )
                                    }
                                    if (moeum != null) {
                                        sendKeyMessage(StringKeyMessage(moeum))
                                    }
                                }
                                touchedMoeum = "ㅣ"
                                return true
                            }
                        }
                        binding.euKey.apply {
                            if (!hasAssignment && ev.x in x..x + width && ev.y in y..y + height) {
                                if (moeum != "ㅡ") {
                                    isPressed = true
                                    binding.iKey.isPressed = false
                                    binding.araeaKey.isPressed = false
                                    if (Config.hapticFeedback) {
                                        performHapticFeedback(
                                            HapticFeedbackConstants.KEYBOARD_PRESS
                                        )
                                    }
                                    if (moeum != null) {
                                        sendKeyMessage(StringKeyMessage(moeum))
                                    }
                                }
                                touchedMoeum = "ㅡ"
                                return true
                            }
                        }
                        binding.araeaKey.apply {
                            if (!hasAssignment && ev.x in x..x + width && ev.y in y..y + height) {
                                if (moeum != "ㆍ") {
                                    isPressed = true
                                    binding.iKey.isPressed = false
                                    binding.euKey.isPressed = false
                                    if (Config.hapticFeedback) {
                                        performHapticFeedback(
                                            HapticFeedbackConstants.KEYBOARD_PRESS
                                        )
                                    }
                                    if (moeum != null) {
                                        sendKeyMessage(StringKeyMessage(moeum))
                                    }
                                }
                                touchedMoeum = "ㆍ"
                                return true
                            }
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
