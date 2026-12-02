package pe.aioo.openmoa

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import pe.aioo.openmoa.config.*
import pe.aioo.openmoa.stats.ContactBoundary
import pe.aioo.openmoa.hangul.SwipeAngles
import kotlin.math.*

class MoaSettingsActivity : KeyboardSettingsScreen() {
    private val prefs by lazy { keyboardPreferences }
    private var anglePage = false
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        anglePage = state?.getBoolean("anglePage") ?: false
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("anglePage", anglePage)
    }


    private fun render() {
        handlePageBack(anglePage) { anglePage = false; render() }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        setContentView(ScrollView(this).apply { addView(column) })
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        column.addView(header)
        header.addView(ImageButton(this, null, android.R.attr.borderlessButtonStyle).apply {
            setPadding(0, 0, 0, 0)
            setImageResource(R.drawable.ic_back)
            contentDescription = "뒤로"
            setOnClickListener { if (anglePage) { anglePage = false; render() } else finish() }
        }, dp(48), dp(52))
        header.addView(TextView(this).apply {
            text = if (anglePage) "긋기 각도" else "모아키 설정"
            textSize = 23f
            setPadding(dp(12), 0, 0, 0)
        })
        val preset = prefs.anglePreset()
        val scope = "$keyboardProfile.${prefs.calibrationHand()}"
        val angleKey = "calibrated.$scope.*"
        val lengthKey = "distance.$scope.*"
        if (!anglePage) {
            val lengths = mapOf(10 to "짧게", 16 to "일반", 24 to "길게")
            val distance = prefs.keyDistance(keyboardProfile, "*")
            val distanceDp = keyDistanceDp(keyboardProfile, "*", prefs.calibrationHand()).roundToInt()
            fun option(title: String, value: String, click: () -> Unit) {
                column.addView(Button(this).apply {
                    text = "$title   ·   $value"
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    setPadding(dp(20), 0, dp(20), 0)
                    setOnClickListener { click() }
                }, -1, dp(64))
            }
            option("긋기 각도", preset.label + if (prefs.contains(angleKey)) " · 문장 보정 적용 중" else "") { anglePage = true; render() }
            option("긋기 길이", "$distanceDp dp · " + if (prefs.contains(lengthKey)) "문장 보정 적용 중" else (lengths[distance] ?: "직접 설정")) {
                AlertDialog.Builder(this).setTitle("긋기 길이")
                    .setSingleChoiceItems(lengths.values.toTypedArray(), lengths.keys.indexOf(distance)) { dialog, i ->
                        prefs.edit().remove(lengthKey).putInt("gestureDistance", lengths.keys.elementAt(i)).apply()
                        dialog.dismiss()
                        render()
                    }.show()
            }
            val boundary = ContactBoundary.read(prefs, scope)
            val grid = pe.aioo.openmoa.stats.GridShift.decode(prefs.getString("touchGrid.$scope", null))
            val correction = grid?.let { "격자 가로 ${it.x}% · 세로 ${it.y}% 적용 중" }
                ?: boundary?.let { "터치 경계 ${it.donor} → ${it.target} ${it.percent}% 저장됨" } ?: "터치 경계 기본값"
            val live = pe.aioo.openmoa.view.ContactBoard(this,keyboardProfile,prefs.calibrationHand(),emptyList()).board.layers
            val touchSummary = if (live.visible.isEmpty() && live.virtual.isEmpty()) correction
                else "보이는 경계 ${live.visible.size}곳 · 키별 판정 ${live.virtual.size}곳 적용 중"
            option("문장 측정 결과", touchSummary) {
                startActivity(android.content.Intent(this, PracticeActivity::class.java).putExtra("showResult", true))
            }
            val perKey = "ㅃㅉㄸㄲㅆㅂㅈㄷㄱㅅㅁㄴㅇㄹㅎㅋㅌㅊㅍ".filter { prefs.contains("calibrated.$scope.$it") || prefs.contains("distance.$scope.$it") }
            if (perKey.isNotEmpty()) column.addView(TextView(this).apply {
                text = "키별 보정 우선 적용 · " + perKey.toList().joinToString(" ")
            })
            return
        }
        val group = RadioGroup(this)
        val buttons = AnglePreset.values().associateWith { choice ->
            RadioButton(this).apply { id = View.generateViewId(); text = choice.label; minHeight = dp(44) }
        }
        val wheel = AngleWheel(this, prefs.keyAngles(keyboardProfile, "*")) { angles ->
            prefs.edit().remove(angleKey).apply()
            prefs.saveSwipeAngles(angles)
            group.check(buttons.getValue(AnglePreset.CUSTOM).id)
        }
        val wide = resources.configuration.screenWidthDp >= 600
        val workspace = LinearLayout(this).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            column.addView(this, -1, -2)
        }
        workspace.addView(wheel, LinearLayout.LayoutParams(if (wide) 0 else -1, dp(if (wide) 300 else 248), if (wide) 1f else 0f))
        val options = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        workspace.addView(options, LinearLayout.LayoutParams(if (wide) 0 else -1, -2, if (wide) 1f else 0f))
        options.addView(TextView(this).apply { text = "경계점을 끌어 모음 범위를 조절하세요. 가운데에서 그으면 판정을 시험할 수 있습니다." })
        options.addView(Button(this).apply {
            text = "입력 각도 측정"
            setOnClickListener { startActivity(android.content.Intent(context, PracticeActivity::class.java)) }
        })
        options.addView(group)
        for ((choice, button) in buttons) {
            group.addView(button)
            button.setOnClickListener {
                val change = prefs.edit().putString("anglePreset", choice.name)
                if (choice == AnglePreset.CUSTOM) change.putString("customHand", prefs.calibrationHand().name)
                change.apply()
                wheel.angles = prefs.keyAngles(keyboardProfile, "*")
                wheel.invalidate()
            }
        }
        group.check(buttons.getValue(preset).id)
    }
}

private class AngleWheel(context: Context, var angles: SwipeAngles, val save: (SwipeAngles) -> Unit) : View(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val accent = 0xff81a7ff.toInt()
    private val density = resources.displayMetrics.density
    private val radius get() = min(width, height) * .40f
    private val cx get() = width / 2f
    private val cy get() = height / 2f
    private var handle = -1
    private var probe: Double? = null
    private var original = 0.0

    init { contentDescription = "긋기 각도 조절판" }

    private fun x(angle: Double, r: Float) = cx + cos(Math.toRadians(angle)).toFloat() * r
    private fun y(angle: Double, r: Float) = cy + sin(Math.toRadians(angle)).toFloat() * r

    override fun onDraw(canvas: Canvas) {
        val ring = radius
        val active = probe?.let { angles.classify(it).first }
        for ((i, direction) in angles.directions.withIndex()) {
            val end = angles.end(i)
            val span = angles.width(i)
            pen.color = if (direction == active) 0xff324463.toInt() else if (i % 2 == 0) 0xff252831.toInt() else 0xff1c1e24.toInt()
            canvas.drawArc(cx-ring, cy-ring, cx+ring, cy+ring, (end-span).toFloat(), span.toFloat(), true, pen)
        }
        for ((i, direction) in angles.directions.withIndex()) {
            val end = angles.end(i)
            val middle = angles.center(i)
            pen.color = 0xff545965.toInt()
            pen.strokeWidth = density
            canvas.drawLine(cx, cy, x(end, ring), y(end, ring), pen)
            pen.color = if (i == handle) -1 else accent
            canvas.drawCircle(x(end, ring), y(end, ring), 5.5f*density, pen)
            pen.color = -1
            pen.textSize = 14*density
            canvas.drawText(direction.label, x(middle, ring*.68f), y(middle, ring*.68f), pen)
            pen.color = 0xffc1c7d4.toInt()
            pen.textSize = 10*density
            canvas.drawText("${angles.width(i).roundToInt()}°", x(middle, ring*.68f), y(middle, ring*.68f)+12*density, pen)
        }
        pen.color = accent
        probe?.let { canvas.drawLine(cx, cy, x(it, ring*.45f), y(it, ring*.45f), pen) }
        canvas.drawCircle(cx, cy, 4*density, pen)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val angle = Math.toDegrees(atan2((event.y-cy).toDouble(), (event.x-cx).toDouble()))
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                handle = angles.directions.indices.minByOrNull { hypot(event.x-x(angles.end(it), radius), event.y-y(angles.end(it),radius)) } ?: -1
                if (hypot(event.x-x(angles.end(handle),radius), event.y-y(angles.end(handle),radius)) > 24*density) handle = -1
                if (handle >= 0) original = angles.end(handle)
                parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (handle >= 0) angles.move(handle, angle) else probe = angle
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (handle >= 0) {
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        angles.move(handle, angle)
                        if (abs(angles.end(handle)-original) > .01) save(angles)
                    } else angles.move(handle, original)
                }
                handle = -1
                probe = null
                parent.requestDisallowInterceptTouchEvent(false)
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
        }
        invalidate()
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
