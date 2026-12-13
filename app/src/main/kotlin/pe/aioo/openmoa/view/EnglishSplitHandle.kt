package pe.aioo.openmoa.view

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.R
import pe.aioo.openmoa.config.BoardPosition
import pe.aioo.openmoa.config.boardWidthKey
import pe.aioo.openmoa.config.keyboardPreferences
import kotlin.math.abs

internal class EnglishSplitHandle(context: Context) : TextView(context) {
    private var board: KeyLayout? = null
    private var split = false
    private var middle = 0
    private var direction = 1
    private var down = 0f
    private var drag = false
    private var travel = 0f
    private var origin = 0f
    private var handleStart = 0f
    private var before = emptyMap<EditableKey, Float>()
    private val resting = DecelerateInterpolator(2f)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        gravity = Gravity.CENTER
        isFocusable = true
        visibility = INVISIBLE
        textSize = 22f
        setTextColor(MaterialColors.getColor(context, R.attr.keyForeground, currentTextColor))
        setBackgroundResource(R.drawable.selector_key_background)
        setOnClickListener { toggle() }
    }

    fun clearBoard() {
        board?.keys?.forEach { it.animate().cancel(); it.translationX = 0f }
        board = null
        before = emptyMap()
        drag = false
        visibility = INVISIBLE
    }

    fun place(keys: KeyLayout, dock: BoardPosition, slotLeft: Int, top: Int) {
        board = keys
        split = dock == BoardPosition.SPLIT
        origin = slotLeft.toFloat()
        val visible = keys.keys.filter { it.visibility == VISIBLE }.toList()
        if (visible.isEmpty()) return
        val left = visible.minOf { it.left } + slotLeft
        val right = visible.maxOf { it.right } + slotLeft
        val center = (left + right) / 2
        middle = center - slotLeft
        val space = keys.findViewById<EditableKey>(R.id.spaceKey)
        val next = keys.findViewById<EditableKey>(if (split) R.id.splitSpaceKey else R.id.commaQuestionDotExclamationKey)
        val w = minOf(layoutParams.width, next.left - space.right)
        val h = space.height
        measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        layout(slotLeft + space.right, top + space.top, slotLeft + space.right + w, top + space.bottom)
        direction = if (split) 1 else -1
        travel = if (split) (next.left - space.right - w) / 2f else keys.width / 6f
        if (!drag) translationX = 0f
        text = if (split) "›‹" else "‹›"
        contentDescription = if (split) "영문 자판 합치기" else "영문 자판 분할"
        visibility = VISIBLE
        if (before.isNotEmpty()) {
            for (key in visible) {
                val old = before[key] ?: continue
                key.translationX = old - origin - key.left
                key.animate().translationX(0f).setDuration(180).setInterpolator(resting).start()
            }
            before = emptyMap()
        }
    }

    private fun toggle() {
        val keys = board ?: return
        before = keys.keys.filter { it.visibility == VISIBLE }.associateWith { origin + it.x }
        keys.keys.forEach { it.animate().cancel(); it.translationX = 0f }
        val target = if (split) BoardPosition.FULL else BoardPosition.SPLIT
        val edit = context.keyboardPreferences.edit().putString("position.${keys.profile}.en", target.name)
        if (split) edit.putInt(boardWidthKey(keys.profile, "en", target), 100)
        edit.apply()
        keys.requestLayout()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val keys = board ?: return false
        val delta = event.rawX - down
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down = event.rawX
                handleStart = x
                isPressed = true
                drag = false
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (abs(delta) > slop) drag = true
                if (drag) {
                    val distance = (delta * direction).coerceIn(0f, travel)
                    keys.keys.filter { it.visibility == VISIBLE }.forEach { key ->
                        val onLeft = key.left + key.width / 2 < middle
                        key.animate().cancel()
                        key.translationX = if (onLeft == split) distance else -distance
                    }
                    x = handleStart + distance * direction
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    isPressed = false
                    val toggle = !drag || delta * direction > maxOf(slop * 2f, travel * .3f)
                    drag = false
                    if (toggle) performClick() else returnToRest(keys)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                drag = false
                returnToRest(keys)
            }
        }
        return true
    }

    private fun returnToRest(keys: KeyLayout) {
        x = handleStart
        keys.keys.forEach { it.animate().translationX(0f).setDuration(160).setInterpolator(resting).start() }
    }
}
