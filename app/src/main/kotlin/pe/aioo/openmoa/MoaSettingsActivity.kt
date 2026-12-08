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
            text = if (anglePage) "수동 각도 조절" else "입력 손과 수동 보정"
            textSize = 23f
            setPadding(dp(12), 0, 0, 0)
        })
        val hand = prefs.calibrationHand()
        val profile = keyboardProfile
        val scope = "$profile.$hand"
        val manualAngle = manualAngleKey(profile, hand)
        val manualLength = manualLengthKey(profile, hand)
        fun option(title: String, click: () -> Unit) {
            column.addView(Button(this).apply { text = title; setOnClickListener { click() } }, -1, -2)
        }
        if (anglePage) {
            column.addView(TextView(this).apply { text = "${hand.label} · 경계점을 끌어서 조절하세요." })
            val angles = prefs.keyAngles(profile, "*")
            column.addView(AngleWheel(this, angles), -1, dp(256))
            option("수동 각도 적용") {
                prefs.edit().putString(manualAngle, angles.directions.indices.joinToString(",") { angles.end(it).toString() }).apply()
                anglePage = false
                render()
            }
            return
        }
        val hands = listOf(AnglePreset.LEFT, AnglePreset.BOTH, AnglePreset.RIGHT)
        option("입력에 쓰는 손 · ${hand.label}") {
            AlertDialog.Builder(this).setTitle("입력에 쓰는 손")
                .setSingleChoiceItems(hands.map { it.label }.toTypedArray(), hands.indexOf(hand)) { dialog, i ->
                    if (hands[i] != hand) prefs.edit().putString("anglePreset",hands[i].name).apply()
                    dialog.dismiss(); render()
                }.show()
        }
        fun source(manual: String, measured: String, legacy: Boolean): String = when {
            prefs.contains(manual) -> "수동 적용 중"
            prefs.contains("$measured.$scope.*") -> "측정값"
            legacy -> "기존 설정"
            else -> "손 기본값"
        }
        val angleSource = source(manualAngle,"calibrated",prefs.anglePreset() == AnglePreset.CUSTOM)
        val lengthSource = if (prefs.lengthEnabled(scope)) source(manualLength,"distance",prefs.contains("gestureDistance")) else "길이 보정 꺼짐"
        val length = keyDistanceDp(profile,"*",hand).roundToInt()
        column.addView(TextView(this).apply {
            text = "공통 각도 · $angleSource\n공통 길이 · $length dp ($lengthSource)"
            textSize = 17f; setPadding(dp(8),dp(14),dp(8),dp(14))
        })
        option("입력 보정 상태") {
            startActivity(android.content.Intent(this, PracticeActivity::class.java).putExtra("showResult", true))
        }
        column.addView(TextView(this).apply {
            text = "수동 설정은 이 화면·이 손의 모든 자음에 우선 적용됩니다."
            setPadding(dp(8),dp(16),dp(8),dp(4))
        })
        option("각도 직접 조절") { anglePage = true; render() }
        if (prefs.contains(manualAngle)) option("수동 각도 해제") { prefs.edit().remove(manualAngle).apply(); render() }
        option("길이 직접 조절") {
            val field = EditText(this).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setSingleLine(); setText(length.toString()); selectAll()
            }
            val dialog = AlertDialog.Builder(this).setTitle("긋기 길이 (dp)").setView(field)
                .setNegativeButton("취소",null).setPositiveButton("수동 길이 적용",null).create()
            dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = field.text.toString().toIntOrNull()
                if (value == null || value < 1) field.error = "1 이상의 정수를 입력하세요"
                else { prefs.edit().remove("lengthEnabled.$scope").putInt(manualLength,value).apply(); dialog.dismiss(); render() }
            } }
            dialog.show()
        }
        if (prefs.contains(manualLength)) option("수동 길이 해제") { prefs.edit().remove(manualLength).apply(); render() }

    }
}

private class AngleWheel(context: Context, val angles: SwipeAngles) : View(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val accent = context.getColor(R.color.settings_accent)
    private val activeSurface = context.getColor(R.color.settings_accent_soft)
    private val surface = context.getColor(R.color.settings_surface)
    private val background = context.getColor(R.color.settings_bg)
    private val border = context.getColor(R.color.settings_border)
    private val ink = context.getColor(R.color.settings_ink)
    private val secondary = context.getColor(R.color.settings_secondary)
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
            pen.color = if (direction == active) activeSurface else if (i % 2 == 0) surface else background
            canvas.drawArc(cx-ring, cy-ring, cx+ring, cy+ring, (end-span).toFloat(), span.toFloat(), true, pen)
        }
        for ((i, direction) in angles.directions.withIndex()) {
            val end = angles.end(i)
            val middle = angles.center(i)
            pen.color = border
            pen.strokeWidth = density
            canvas.drawLine(cx, cy, x(end, ring), y(end, ring), pen)
            pen.color = if (i == handle) ink else accent
            canvas.drawCircle(x(end, ring), y(end, ring), 5.5f*density, pen)
            pen.color = ink
            pen.textSize = 14*density
            canvas.drawText(direction.label, x(middle, ring*.68f), y(middle, ring*.68f), pen)
            pen.color = secondary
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
