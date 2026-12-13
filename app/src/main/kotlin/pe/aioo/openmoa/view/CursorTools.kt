package pe.aioo.openmoa.view

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.TextView
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.R
import pe.aioo.openmoa.config.BoardPosition
import pe.aioo.openmoa.config.cursorPadOnLeft
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.view.message.SpecialKey
import pe.aioo.openmoa.view.message.SpecialKeyMessage
import kotlin.math.abs
import kotlin.math.roundToInt

internal class CursorTools(context: Context) : FrameLayout(context) {
    var moveCursor: ((Int, Boolean) -> Unit)? = null
    private var armed = false
    var hasSelection = false
        set(value) {
            if (field == value) return
            field = value
            updateLabels()
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun control(label: String) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        isSingleLine = true
        isFocusable = true
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        setTextColor(MaterialColors.getColor(context, R.attr.keyForeground, currentTextColor))
        setBackgroundResource(R.drawable.selector_key_background)
        addView(this, LayoutParams(1, 1))
    }

    private val pad = control("커서")
    private val select = control("선택")
    private val paste = control("붙여넣기")
    private val edit = control("편집")
    private var popup: PopupMenu? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var held = false
    private val hold = Runnable {
        held = true
        pad.performLongClick()
    }

    init {
        visibility = INVISIBLE
        pad.contentDescription = "커서패드"
        pad.setOnClickListener { toggleSelection() }
        pad.setOnLongClickListener {
            armed = true
            updateLabels()
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            true
        }
        pad.setOnTouchListener { _, event -> track(event) }
        select.setOnClickListener { selectOrCopy() }
        paste.setOnClickListener { action(SpecialKey.PASTE) }
        paste.setOnLongClickListener { action(SpecialKey.CLIPBOARD); true }
        edit.setOnClickListener {
            popup = PopupMenu(context, edit).apply {
                menu.add(select.text).setOnMenuItemClickListener { selectOrCopy(); true }
                menu.add("붙여넣기").setOnMenuItemClickListener { action(SpecialKey.PASTE); true }
                menu.add("클립보드").setOnMenuItemClickListener { action(SpecialKey.CLIPBOARD); true }
                setOnDismissListener { popup = null }
                show()
            }
        }
    }

    private fun selectOrCopy() {
        if (hasSelection) action(SpecialKey.COPY) else toggleSelection()
    }

    private fun action(key: SpecialKey) {
        resetGesture()
        sendKeyMessage(SpecialKeyMessage(key))
    }

    private fun toggleSelection() {
        armed = !armed
        updateLabels()
    }

    private fun updateLabels() {
        pad.text = if (armed) "선택 중" else "커서"
        select.text = when {
            hasSelection -> "복사"
            armed -> "취소"
            else -> "선택"
        }
        pad.isSelected = armed
    }

    fun resetGesture() {
        pad.removeCallbacks(hold)
        pad.isPressed = false
        armed = false
        updateLabels()
        popup?.dismiss()
    }

    private fun track(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x
                downY = y
                lastX = x
                lastY = y
                moved = false
                held = false
                pad.isPressed = true
                pad.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val slop = ViewConfiguration.get(context).scaledTouchSlop
                if (abs(x - downX) > slop || abs(y - downY) > slop) {
                    moved = true
                    pad.removeCallbacks(hold)
                }
                if (moved) {
                    val dx = (x - lastX) / dp(12)
                    val dy = (y - lastY) / dp(24)
                    val horizontal = abs(dx) >= abs(dy)
                    val steps = (if (horizontal) dx else dy).toInt()
                    if (steps != 0) {
                        val code = if (horizontal) {
                            if (steps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
                        } else {
                            if (steps > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP
                        }
                        repeat(abs(steps)) { moveCursor?.invoke(code, armed) }
                        lastX = if (horizontal) lastX + steps * dp(12) else x
                        lastY = if (horizontal) y else lastY + steps * dp(24)
                    }
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    pad.removeCallbacks(hold)
                    pad.isPressed = false
                    if (!moved && !held) pad.performClick() else resetGesture()
                }
            }
            MotionEvent.ACTION_CANCEL -> resetGesture()
        }
        return true
    }

    // All coordinates are in this overlay. Its empty area passes touches through to the keys.
    fun arrange(boardLeft: Int, boardRight: Int, dock: BoardPosition, topBar: Boolean) {
        val unit = dp(48)
        val gap = dp(6)
        val center = dock == BoardPosition.CENTER
        val padLeft = dock == BoardPosition.RIGHT || (center && context.keyboardPreferences.cursorPadOnLeft)
        val mid = width / 2
        val leftEnd = if (topBar) mid - unit else boardLeft
        val rightStart = if (topBar) mid + unit else boardRight
        val padStart = if (padLeft) 0 else rightStart
        val padEnd = if (padLeft) leftEnd else width
        val editLeft = if (center || topBar) !padLeft else padLeft
        val editStart = if (editLeft) 0 else rightStart
        val editEnd = if (editLeft) leftEnd else width
        val shared = padLeft == editLeft
        val room = minOf(padEnd - padStart, editEnd - editStart)
        val besideArrow = !topBar && room >= 2 * unit + gap
        val arrow = if (besideArrow) unit else 0
        val controlWidth = minOf(dp(136), (room - arrow - gap).coerceAtLeast(unit), room)
        val controlHeight = if (topBar) unit else dp(56)
        val compact = controlWidth < dp(128)
        fun start(left: Boolean, from: Int, to: Int) =
            (from + to - controlWidth + if (left) -arrow else arrow) / 2

        fun place(view: View, x: Int, y: Int, w: Int, h: Int) {
            if (w < unit || h < unit) {
                view.visibility = INVISIBLE
                return
            }
            view.visibility = VISIBLE
            view.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            view.layout(x, y, x + w, y + h)
        }

        val padX = start(padLeft, padStart, padEnd)
        val editX = start(editLeft, editStart, editEnd)
        val padY = when {
            topBar -> 0
            !besideArrow -> height / 4 - controlHeight / 2
            shared -> height / 2 - controlHeight
            else -> (height - controlHeight) / 2
        }
        val editY = when {
            !shared -> padY
            besideArrow -> height / 2
            else -> 3 * height / 4 - controlHeight / 2
        }
        place(pad, padX, padY, controlWidth, controlHeight)
        if (compact) {
            select.visibility = INVISIBLE
            paste.visibility = INVISIBLE
            place(edit, editX, editY, controlWidth, controlHeight)
        } else {
            edit.visibility = INVISIBLE
            val half = controlWidth / 2
            place(select, editX, editY, half, controlHeight)
            place(paste, editX + half, editY, controlWidth - half, controlHeight)
        }
    }
}
