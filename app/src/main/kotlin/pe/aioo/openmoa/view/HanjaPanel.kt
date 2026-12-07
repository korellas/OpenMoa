package pe.aioo.openmoa.view

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.R
import pe.aioo.openmoa.hangul.HanjaDictionary
import kotlin.math.roundToInt

internal class HanjaPanel(context: Context, close: () -> Unit) : LinearLayout(context) {
    private val ink = MaterialColors.getColor(context, R.attr.keyForeground, android.graphics.Color.WHITE)
    private val muted = MaterialColors.getColor(context, R.attr.keyForegroundMuted, ink)
    private val heading = TextView(context)
    private val list = ListView(context)
    private fun dp(size: Int) = (size * resources.displayMetrics.density).roundToInt()

    init {
        orientation = VERTICAL
        setBackgroundColor(MaterialColors.getColor(context, R.attr.keyboardBackground, 0))
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.apply {
            text = "한자 찾는 중"
            textSize = 17f
            setTextColor(ink)
            setPadding(dp(12), 0, 0, 0)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        header.addView(heading, LayoutParams(0, -2, 1f))
        header.addView(Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            text = "닫기"
            setTextColor(ink)
            setOnClickListener { close() }
        })
        addView(header, -1, -2)
        addView(list, LayoutParams(-1, 0, 1f))
    }

    fun message(text: String) { heading.text = text }

    fun show(match: HanjaDictionary.Match, choose: (String) -> Unit) {
        heading.text = "‘${match.reading}’ 한자로 바꾸기"
        list.adapter = object : BaseAdapter() {
            override fun getCount() = match.candidates.size
            override fun getItem(position: Int) = match.candidates[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
                val row = recycled as? LinearLayout ?: LinearLayout(context).apply {
                    orientation = VERTICAL
                    setPadding(dp(14), dp(6), dp(14), dp(6))
                    minimumHeight = dp(48)
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(context).apply { textSize = 28f; setTextColor(ink) })
                    addView(TextView(context).apply { textSize = 14f; setTextColor(muted) })
                }
                val candidate = getItem(position)
                (row.getChildAt(0) as TextView).text = candidate.word
                (row.getChildAt(1) as TextView).text =
                    listOf(candidate.note, candidate.readings).filter(String::isNotEmpty)
                        .joinToString("\n").ifEmpty { "음 · ${match.reading}" }
                return row
            }
        }
        list.setOnItemClickListener { _, _, position, _ -> choose(match.candidates[position].word) }
    }
}
