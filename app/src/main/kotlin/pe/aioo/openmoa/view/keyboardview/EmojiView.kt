package pe.aioo.openmoa.view.keyboardview

import android.annotation.SuppressLint
import pe.aioo.openmoa.view.sendKeyMessage
import android.content.Context
import android.util.AttributeSet
import androidx.constraintlayout.widget.ConstraintLayout
import pe.aioo.openmoa.R
import pe.aioo.openmoa.databinding.EmojiViewBinding
import pe.aioo.openmoa.view.keytouchlistener.RepeatKeyTouchListener
import pe.aioo.openmoa.view.keytouchlistener.SimpleKeyTouchListener
import pe.aioo.openmoa.view.message.SpecialKey
import pe.aioo.openmoa.view.message.SpecialKeyMessage

class EmojiView : ConstraintLayout {

    constructor(context: Context) : super(context) {
        init()
    }
    constructor(context: Context, attrs: AttributeSet) : super(context, attrs) {
        init()
    }
    constructor(context: Context, attrs: AttributeSet, defStyle: Int) : super(
        context,
        attrs,
        defStyle,
    ) {
        init()
    }

    private lateinit var binding: EmojiViewBinding

    @SuppressLint("ClickableViewAccessibility")
    private fun init() {
        inflate(context, R.layout.emoji_view, this)
        binding = EmojiViewBinding.bind(this)

        binding.emojiPickerView.setOnEmojiPickedListener { item ->
            sendKeyMessage(pe.aioo.openmoa.view.message.StringKeyMessage(item.emoji))
        }

        binding.closeButton.setOnTouchListener(
            SimpleKeyTouchListener(context, SpecialKeyMessage(SpecialKey.EMOJI))
        )
        binding.backspaceKey.setOnTouchListener(
            RepeatKeyTouchListener(context, SpecialKeyMessage(SpecialKey.BACKSPACE))
        )
        binding.enterKey.setOnTouchListener(
            SimpleKeyTouchListener(context, SpecialKeyMessage(SpecialKey.ENTER))
        )
    }

}
