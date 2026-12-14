package pe.aioo.openmoa.view

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.ImageButton
import com.google.android.material.color.MaterialColors
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ancestors
import pe.aioo.openmoa.view.message.BaseKeyMessage
import pe.aioo.openmoa.R
import pe.aioo.openmoa.databinding.KeyboardFrameLayoutBinding
import pe.aioo.openmoa.databinding.OpenMoaImeBinding
import pe.aioo.openmoa.config.BoardPosition
import pe.aioo.openmoa.config.boardPosition
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.config.boardMarginPx
import pe.aioo.openmoa.config.boardSpanPx
import pe.aioo.openmoa.config.dockPositions
import pe.aioo.openmoa.config.originalBoardProportions
import kotlin.math.abs
import pe.aioo.openmoa.view.keyboardview.NumberPadLayout
import kotlin.math.roundToInt

internal fun Context.inflateKeyboard() = OpenMoaImeBinding.inflate(LayoutInflater.from(this)).apply {
    if (!originalBoardProportions) {
        root.setPadding(0, 0, 0, 0)
        val side = resources.getDimensionPixelSize(R.dimen.keyboard_frame_side)
        keyboardFrameLayout.setPadding(side, resources.getDimensionPixelSize(R.dimen.keyboard_frame_top),
            side, resources.getDimensionPixelSize(R.dimen.keyboard_frame_bottom))
    }
}

internal data class KeyboardSlot(val referenceWidth: Int, val width: Int, val topMargin: Int)

internal fun Context.keyboardSlot(profile: String?, language: String, dock: BoardPosition?,
                                  available: Int, horizontalPadding: Int, height: Int): KeyboardSlot {
    val shortDp = resources.configuration.smallestScreenWidthDp
    val reference = if (shortDp > 0)
        ((shortDp * resources.displayMetrics.density).roundToInt() - horizontalPadding).coerceIn(0, available)
    else available
    val width = if (profile == "wide" && (dock == BoardPosition.FULL || dock == BoardPosition.SPLIT))
        available else reference
    var topMargin = 0
    if (profile == "wide" && dock != null && dock in dockPositions) {
        val travel = available - boardSpanPx(reference, profile, language, dock, height = height)
        val buttonSize = moveButtonSize()
        if (travel in 1 until 2 * buttonSize) topMargin = buttonSize
    }
    return KeyboardSlot(reference, width, topMargin)
}

private fun Context.moveButtonSize() = (48 * resources.displayMetrics.density).roundToInt()

class KeyboardFrameLayout : FrameLayout {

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

    var onKeyMessage: ((BaseKeyMessage) -> Unit)? = null
    internal var showControls = true
    internal val keyPreview = KeyPreview()
    internal var rhythmBar: RhythmBar? = null
        set(value) {
            field?.dismiss()
            field = value
        }

    private lateinit var binding: KeyboardFrameLayoutBinding

    private val slot get() = binding.keyboardLayout
    private var keys: KeyLayout? = null
    internal val firstRowCenter: Int
        get() {
            val key = keys?.keys?.filter { it.visibility == VISIBLE && it.height > 0 }?.minByOrNull { it.top }
            return paddingTop + slot.top + (key?.let { it.top + it.height / 2 } ?: 0)
        }
    private var numberPad: NumberPadLayout? = null
    private val profile get() = numberPad?.profile ?: keys?.profile
    private val language get() = keys?.geometryLanguage ?: "ko"
    private val position get() = numberPad?.position ?: profile?.let {
        context.keyboardPreferences.boardPosition(it, language)
    }
    private lateinit var leftButton: ImageButton
    private lateinit var rightButton: ImageButton
    internal lateinit var cursorTools: CursorTools
        private set
    private lateinit var splitHandle: EnglishSplitHandle

    private var splitOffset = 0f
    private var boardLeft = 0f
    private var boardWidth = 0
    private var edgeMargin = 0
    private var pendingStart: Float? = null
    private var animator: ValueAnimator? = null
    private var downX = 0f
    private var startX = 0f
    private var dragging = false
    private var pressedButton: View? = null

    private fun init() {
        inflate(context, R.layout.keyboard_frame_layout, this)
        binding = KeyboardFrameLayoutBinding.bind(this)
        leftButton = moveButton(-1)
        rightButton = moveButton(1)
        cursorTools = CursorTools(context)
        addView(cursorTools, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        splitHandle = EnglishSplitHandle(context)
        val size = leftButton.layoutParams.width
        addView(splitHandle, LayoutParams(size, size, Gravity.LEFT or Gravity.TOP))
    }

    private fun moveButton(step: Int): ImageButton {
        val size = context.moveButtonSize()
        return ImageButton(context).apply {
            setImageResource(R.drawable.ic_back)
            rotation = if (step > 0) 180f else 0f
            imageTintList = ColorStateList.valueOf(MaterialColors.getColor(context, R.attr.keyForeground, android.graphics.Color.GRAY))
            setBackgroundResource(R.drawable.selector_key_background)
            contentDescription = if (step < 0) "자판 왼쪽으로 이동" else "자판 오른쪽으로 이동"
            visibility = INVISIBLE
            setOnClickListener {
                val index = dockPositions.indexOf(position)
                dockPositions.getOrNull(index + step)?.let(::settle)
            }
            setOnTouchListener { button, event -> handleTouch(button, event) }
            addView(this, LayoutParams(size, size, Gravity.CENTER_VERTICAL or Gravity.LEFT))
        }
    }

    private fun handleTouch(button: View, event: MotionEvent): Boolean {
        val delta = event.rawX - downX
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                animator?.cancel()
                pressedButton = button
                button.isPressed = true
                dragging = false
                downX = event.rawX
                startX = boardLeft + slot.translationX
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val slop = ViewConfiguration.get(context).scaledTouchSlop
                if (abs(delta) > slop) dragging = true
                if (dragging) {
                    // Gradually release the initial resistance as the finger moves away.
                    val travel = delta * abs(delta) / (abs(delta) + slop * 2)
                    moveTo((startX + travel).coerceIn(anchor(BoardPosition.LEFT), anchor(BoardPosition.RIGHT)))
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    pressedButton = null
                    button.isPressed = false
                    if (dragging) settle(dockPositions.minBy { abs(anchor(it) - boardLeft - slot.translationX) })
                    else button.performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedButton = null
                button.isPressed = false
                animateFrom(boardLeft + slot.translationX)
            }
        }
        return true
    }

    private fun anchor(target: BoardPosition): Float = when (target) {
        BoardPosition.LEFT -> paddingLeft + edgeMargin.toFloat()
        BoardPosition.RIGHT -> width - paddingRight - boardWidth - edgeMargin.toFloat()
        else -> (paddingLeft + width - paddingRight - boardWidth) / 2f
    }

    private fun settle(target: BoardPosition) {
        val from = boardLeft + slot.translationX
        if (target == position) {
            animateFrom(from)
            return
        }
        pendingStart = from
        val setting = if (numberPad != null) "numberPosition.$profile" else "position.$profile.$language"
        context.keyboardPreferences.edit().putString(setting, target.name).apply()
        (keys ?: numberPad)?.requestLayout()
    }

    private fun moveTo(x: Float) {
        slot.translationX = x - boardLeft
        val above = (slot.layoutParams as LayoutParams).topMargin > 0
        fun place(button: View, left: Float, enabled: Boolean) {
            button.x = if (above) (width - leftButton.width - rightButton.width) / 2f +
                (if (button === leftButton) 0 else leftButton.width) else left
            button.y = if (above) paddingTop.toFloat() else (height - button.height) / 2f
            button.visibility = if (button === pressedButton || enabled) VISIBLE else INVISIBLE
        }
        place(leftButton, x - leftButton.width, (above || x >= paddingLeft + leftButton.width) && position != BoardPosition.LEFT)
        place(rightButton, x + boardWidth, (above || x + boardWidth + rightButton.width <= width - paddingRight) && position != BoardPosition.RIGHT)
        if (keys?.tag == "ko" && slot.translationX == 0f && pressedButton == null) {
            cursorTools.visibility = VISIBLE
            cursorTools.arrange((x - cursorTools.left).roundToInt(),
                (x + boardWidth - cursorTools.left).roundToInt(), position ?: return, above)
        } else cursorTools.visibility = INVISIBLE
        if (splitHandle.visibility == VISIBLE && keys?.tag == "en") {
            splitHandle.translationX += slot.translationX - splitOffset
            splitOffset = slot.translationX
        }
    }

    private fun animateFrom(x: Float) {
        animator?.cancel()
        moveTo(x)
        animator = ValueAnimator.ofFloat(x, boardLeft).apply {
            duration = 200
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener { moveTo(it.animatedValue as Float) }
            start()
        }
    }

    private fun resetMotion() {
        animator?.cancel()
        pressedButton?.isPressed = false
        pressedButton = null
        pendingStart = null
        slot.translationX = 0f
        leftButton.visibility = INVISIBLE
        rightButton.visibility = INVISIBLE
    }

    fun setKeyboardView(view: View) {
        resetMotion()
        cursorTools.resetGesture()
        cursorTools.visibility = INVISIBLE
        splitHandle.clearBoard()
        splitOffset = 0f
        keyPreview.dismiss()
        if (view.parent === slot) {
            view.requestLayout()
            return
        }
        keys = view.findViewById<View>(R.id.constraintLayout) as? KeyLayout
        numberPad = view as? NumberPadLayout
        view.parent?.let {
            if (it is ViewGroup) {
                it.removeView(view)
            }
        }
        slot.removeAllViews()
        slot.addView(view)
        // Joined English keys can travel beyond their resting slot while splitting.
        val clip = keys?.tag != "en"
        (slot.parent as ViewGroup).clipChildren = clip
        slot.clipChildren = clip
        if (!clip) {
            (view as? ViewGroup)?.clipChildren = false
            keys?.clipChildren = false
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val params = slot.layoutParams as LayoutParams
        val shortDp = resources.configuration.smallestScreenWidthDp
        params.topMargin = 0
        if (shortDp > 0 && MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
            val outer = parent as? View
            val sidePadding = paddingLeft + paddingRight
            val dock = position
            val size = context.keyboardSlot(profile, language, dock,
                (MeasureSpec.getSize(widthMeasureSpec) - sidePadding).coerceAtLeast(0),
                sidePadding + (outer?.paddingLeft ?: 0) + (outer?.paddingRight ?: 0),
                MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom)
            keys?.referenceWidth = size.referenceWidth
            params.width = size.width
            params.topMargin = size.topMargin
            params.gravity = when (dock) {
                BoardPosition.LEFT -> Gravity.LEFT
                BoardPosition.RIGHT -> Gravity.RIGHT
                else -> Gravity.CENTER_HORIZONTAL
            }
        } else {
            keys?.referenceWidth = null
            params.width = LayoutParams.MATCH_PARENT
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        rhythmBar?.takeIf { it.fight != null }?.placementChanged()
        if (!showControls) return
        val dock = position
        val english = keys?.takeIf { it.tag == "en" && profile == "wide" }
        if (english != null && dock != null) {
            splitHandle.place(english, dock, paddingLeft + slot.left, paddingTop + slot.top)
            splitOffset = 0f
        }
        if (english == null && splitHandle.visibility == VISIBLE) splitHandle.clearBoard()
        if (profile != "wide" || dock == null || dock !in dockPositions) {
            cursorTools.visibility = INVISIBLE
            resetMotion()
            return
        }
        boardWidth = context.boardSpanPx(slot.width, "wide", language, dock, height = slot.height)
        edgeMargin = context.keyboardPreferences.boardMarginPx(slot.width, boardWidth, "wide", language)
        boardLeft = anchor(dock)
        val start = pendingStart
        pendingStart = null
        if (start != null) animateFrom(start)
        else moveTo(boardLeft + slot.translationX)
    }

    override fun onDetachedFromWindow() {
        resetMotion()
        cursorTools.resetGesture()
        cursorTools.visibility = INVISIBLE
        splitHandle.clearBoard()
        splitOffset = 0f
        keyPreview.dismiss()
        rhythmBar = null
        super.onDetachedFromWindow()
    }
}

internal val View.keyboardFrame get() = ancestors.filterIsInstance<KeyboardFrameLayout>().firstOrNull()

internal fun View.sendKeyMessage(message: BaseKeyMessage) {
    keyboardFrame?.onKeyMessage?.invoke(message)
}
