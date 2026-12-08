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
        isFocusable = true
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        setTextColor(MaterialColors.getColor(context, R.attr.keyForeground, currentTextColor))
        setBackgroundResource(R.drawable.selector_key_background)
        addView(this, LayoutParams(1, 1))
    }

    private val pad = control("↔ 커서")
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
        pad.text = if (armed) "선택 중" else "↔ 커서"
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
        val padSpace = padEnd - padStart
        val compact = topBar || (if (shared) padSpace < dp(270) else editEnd - editStart < dp(136))

        fun place(view: View, x: Int, y: Int, w: Int, h: Int) {
            if (w < unit || h < unit) {
                view.visibility = INVISIBLE
                return
            }
            view.visibility = VISIBLE
            view.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            view.layout(x, y, x + w, y + h)
        }

        val editW = if (compact) unit else dp(76)
        val arrowSpace = if (topBar) 0 else unit
        val padRoom = padSpace - arrowSpace - 2 * gap
        val stacked = shared && compact
        val besideArrow = !stacked && padRoom >= unit
        val padH = when {
            topBar -> unit
            besideArrow -> minOf(dp(94), height)
            else -> minOf(dp(94), height / 2 - unit - 2 * gap)
        }
        val groupRoom = if (besideArrow) padRoom else padSpace - 2 * gap
        val editColumn = if (shared && !compact) editW + gap else 0
        val padW = minOf(dp(156), groupRoom - editColumn)
        val groupX = padStart + (padSpace - padW - editColumn +
            (if (!besideArrow) 0 else if (padLeft) -arrowSpace else arrowSpace)) / 2
        val padX = if (padLeft) groupX + editColumn else groupX
        val padY = when {
            topBar -> 0
            besideArrow -> (height - padH) / 2
            else -> height / 4 - padH / 2
        }
        place(pad, padX, padY.coerceAtLeast(0), padW, padH)

        val editSpace = editEnd - editStart
        val editBesideArrow = !stacked && editSpace >= editW + arrowSpace + 2 * gap
        val editX = if (editColumn > 0) {
            if (editLeft) groupX else groupX + padW + gap
        } else (editStart + editEnd - editW +
            (if (!editBesideArrow) 0 else if (editLeft) -arrowSpace else arrowSpace)) / 2
        val middle = when {
            topBar -> unit / 2
            editBesideArrow -> height / 2
            else -> height * 3 / 4
        }
        if (compact || editSpace < editW) {
            select.visibility = INVISIBLE
            paste.visibility = INVISIBLE
            place(edit, editX, middle - unit / 2, minOf(unit, editSpace), unit)
        } else {
            edit.visibility = INVISIBLE
            place(select, editX, middle - unit, editW, unit)
            place(paste, editX, middle, editW, unit)
        }
    }
}
