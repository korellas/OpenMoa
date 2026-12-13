package pe.aioo.openmoa

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import pe.aioo.openmoa.config.*
import pe.aioo.openmoa.view.KeyboardThumbnail
import kotlin.math.roundToInt

internal class KeyboardThemeEditor(
    context: Context, state: Bundle?, showEnglish: Boolean, close: () -> Unit
) : LinearLayout(context) {
    private val roles = KeyboardColor.values()
    private val colors = context.savedKeyboardColors().mapValues { (role, saved) ->
        state?.getInt(role.name, saved) ?: saved
    }.toMutableMap()
    private var role = roles[state?.getInt("selection") ?: 0]
    private var english = state?.getBoolean("english", showEnglish) ?: showEnglish
    private val preview = FrameLayout(context)
    private val value = TextView(context)
    private val swatch = View(context)
    private val warning = TextView(context)
    private val save = Button(context)
    private val channels = listOf("빨강", "초록", "파랑")
    private val bars = channels.map { SeekBar(context) }
    private var previewPending = false
    private val refreshPreview = Runnable {
        previewPending = false
        val ctx = customKeyboardContext(context, colors)
        val layout = if (english) R.layout.querty_view else R.layout.open_moa_view
        val thumb = KeyboardThumbnail(ctx, layout, context.keyboardProfile)
        if (role == KeyboardColor.PRESSED)
            thumb.board.findViewById<View>(if (english) R.id.qKey else R.id.giyeokKey).isPressed = true
        preview.removeAllViews()
        preview.addView(thumb, -1, -2)
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()

    init {
        orientation = VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(8))
        val scroll = ScrollView(context)
        addView(scroll, LayoutParams(-1, 0, 1f))
        val content = LinearLayout(context).apply { orientation = VERTICAL }
        scroll.addView(content)
        content.addView(TextView(context).apply { text = "사용자 테마"; textSize = 24f })
        content.addView(CheckBox(context).apply {
            text = "영문 자판으로 미리보기"
            minHeight = dp(48)
            isChecked = english
            setOnCheckedChangeListener { _, checked ->
                english = checked
                updateControls()
            }
        })
        content.addView(preview, -1, -2)
        val picker = Spinner(context).apply {
            minimumHeight = dp(48)
            contentDescription = "편집할 색상"
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, roles.map { it.label })
            setSelection(role.ordinal)
        }
        val selection = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        content.addView(selection)
        selection.addView(picker, LayoutParams(0, dp(52), 1f))
        selection.addView(swatch, dp(28), dp(28))
        selection.addView(value.apply { setPadding(dp(8), 0, 0, 0) })
        bars.forEachIndexed { index, bar ->
            val label = channels[index]
            content.addView(TextView(context).apply { text = label })
            content.addView(bar.apply {
                contentDescription = label
                max = 255
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        colors[role] = Color.rgb(bars[0].progress, bars[1].progress, bars[2].progress)
                        updateControls()
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            }, -1, dp(48))
        }
        content.addView(warning.apply {
            setTextColor(context.getColor(R.color.settings_error))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        })
        val actions = LinearLayout(context).apply { gravity = Gravity.END }
        addView(actions, -1, -2)
        actions.addView(Button(context).apply {
            text = "취소"
            setOnClickListener { close() }
        })
        actions.addView(save.apply {
            text = "저장"
            setOnClickListener {
                context.saveKeyboardColors(colors)
                close()
            }
        })
        picker.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>) {}
            override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
                role = roles[position]
                showSelected()
            }
        }
        showSelected()
    }

    private fun showSelected() {
        val color = colors.getValue(role)
        bars[0].progress = Color.red(color)
        bars[1].progress = Color.green(color)
        bars[2].progress = Color.blue(color)
        updateControls()
    }

    private fun updateControls() {
        val color = colors.getValue(role)
        value.text = "#%06X".format(color and 0xffffff)
        swatch.background = GradientDrawable().apply {
            setColor(color)
            setStroke(dp(1), 0xffa5a9b3.toInt())
            cornerRadius = dp(6).toFloat()
        }
        val issue = contrastProblem(colors)
        warning.text = issue
        warning.visibility = if (issue == null) View.GONE else View.VISIBLE
        save.isEnabled = issue == null
        if (!previewPending) {
            previewPending = true
            postDelayed(refreshPreview, 80)
        }
    }

    fun draftState() = Bundle().apply {
        for ((role, color) in colors) putInt(role.name, color)
        putInt("selection", role.ordinal)
        putBoolean("english", english)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(refreshPreview)
        super.onDetachedFromWindow()
    }
}
