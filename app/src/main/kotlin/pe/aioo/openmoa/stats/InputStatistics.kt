package pe.aioo.openmoa.stats

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import pe.aioo.openmoa.hangul.MoeumGestureProcessor
import pe.aioo.openmoa.hangul.SwipeDirection
import kotlin.math.abs

// Only this single previous gesture survives until a correction, unrelated input or session change.
data class KeyStroke(
    val key: String, val profile: String, val edge: String?, val boundary: String?,
    val path: List<SwipeDirection>, val shortStroke: Boolean,
    val x: Int, val y: Int, val width: Int, val height: Int,
    val time: Long, val layoutScope: String? = null
) {
    fun correction(next: KeyStroke): String? {
        if (profile != next.profile || layoutScope != next.layoutScope) return null
        if (key != next.key) {
            val adjacent = abs(x - next.x) <= (width + next.width) * .62 &&
                abs(y - next.y) <= (height + next.height) * .62
            val towardEdge = when (edge) {
                "왼쪽" -> next.x < x
                "오른쪽" -> next.x > x
                "위" -> next.y < y
                "아래" -> next.y > y
                else -> false
            }
            return if (adjacent && towardEdge && path == next.path) "$key $edge → ${next.key}" else null
        }
        if (path == next.path) return null
        fun vowel(directions: List<SwipeDirection>) = MoeumGestureProcessor().apply {
            directions.forEach { appendMoeum(it.vowel) }
        }.previewMoeum()
        if (vowel(path) == vowel(next.path)) return null
        if (path.size > next.path.size && next.path.isNotEmpty() && path.take(next.path.size) == next.path)
            return "$key 추가 획을 줄여 재입력"
        if (path.isEmpty() || next.path.isEmpty()) return "$key 탭 ↔ 긋기"
        if (path.size != next.path.size) return null
        val differences = path.zip(next.path).filter { (a, b) -> a != b }
        val (a, b) = differences.singleOrNull() ?: return null
        return if (abs(a.ordinal - b.ordinal) in listOf(1, 7)) "$key ${a.arrow} → ${b.arrow}" else null
    }
}

class InputStatistics(context: Context) {
    private val counts = context.getSharedPreferences("gesture_counts", Context.MODE_PRIVATE)
    private var last: KeyStroke? = null
    private var deletionAt: Long? = null

    fun resetSession() { last = null; deletionAt = null }

    fun backspace(time: Long) {
        val stroke = last ?: return
        if (time - stroke.time !in 0..1500) resetSession() else deletionAt = time
    }

    fun stroke(next: KeyStroke) {
        val previous = last
        val deletion = deletionAt
        val prefix = if (next.profile == "wide") "펼친 화면" else "커버 · 일반 화면"
        val labels = mutableListOf("자음 입력")
        next.edge?.let { labels.add("키 경계 · ${next.key} $it") }
        next.boundary?.let { labels.add("방향 경계 · $it") }
        if (next.shortStroke) labels.add("최소 거리 직전")
        if (previous != null && deletion != null && next.time - deletion in 0..1500) {
            previous.correction(next)?.let {
                labels.add("수정 후보 · $it")
                if (previous.key != next.key && next.layoutScope != null)
                    increment(signalKey(next.layoutScope, previous.key, next.key, "retry"))
            }
        }
        val edit = counts.edit()
        for (label in labels) {
            val key = "$prefix / $label"
            edit.putLong(key, counts.getLong(key, 0L) + 1)
        }
        edit.apply()
        last = next
        deletionAt = null
    }

    private fun signalKey(scope: String, donor: String, target: String, kind: String) = "edge.$scope.$donor.$target.$kind"
    private fun increment(key: String) = counts.edit().putLong(key, counts.getLong(key, 0L) + 1).apply()
    internal fun near(scope: String, rule: ContactBoundary) = increment(signalKey(scope, rule.donor, rule.target, "near"))
    internal fun signal(scope: String, rule: ContactBoundary, kind: String) =
        counts.getLong(signalKey(scope,rule.donor,rule.target,kind),0)

    fun totals() = counts.all.entries.filterNot { it.key.startsWith("edge.") }.sortedByDescending { it.value as Long }
    fun clear() { counts.edit().clear().apply(); resetSession() }

    companion object {
        fun allowed(info: EditorInfo?): Boolean {
            if (info == null || info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return false
            val variation = info.inputType and InputType.TYPE_MASK_VARIATION
            return when (info.inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_TEXT -> variation !in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
                    InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
                InputType.TYPE_CLASS_NUMBER -> variation != InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }
        }
    }
}
