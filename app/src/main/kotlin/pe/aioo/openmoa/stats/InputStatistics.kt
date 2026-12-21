package pe.aioo.openmoa.stats

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import pe.aioo.openmoa.hangul.SwipeDirection
import pe.aioo.openmoa.view.RhythmScore
import kotlin.math.abs

internal fun EditorInfo.isPrivateInput(): Boolean =
    imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0 || isPasswordInput()

internal fun EditorInfo.isPasswordInput(): Boolean {
    val variation = inputType and InputType.TYPE_MASK_VARIATION
    return when (inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        else -> false
    }
}

// Only this single previous gesture survives until a correction, unrelated input or session change.
data class KeyStroke(
    val key: String, val profile: String, val edge: String?, val boundary: String?,
    val path: List<SwipeDirection>, val shortStroke: Boolean,
    val x: Int, val y: Int, val width: Int, val height: Int,
    val time: Long, val layoutScope: String? = null, val vowel: String? = null,
    val shadowScope: String? = null, val shadowChanged: Boolean = false,
    val distributionScope: String? = null, val firstAngle: Double? = null, val reachDp: Float? = null,
    val finalAngle: Double? = null, val finalThresholdRatio: Float? = null, val plainTap: Boolean = false,
    val tapCell: Pair<String, Int>? = null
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
            return if (adjacent && towardEdge && path == next.path && vowel == next.vowel) "$key $edge → ${next.key}" else null
        }
        if (path == next.path) return null
        if (vowel == next.vowel) return null
        if (path.size > next.path.size && next.path.isNotEmpty() && path.take(next.path.size) == next.path)
            return "$key 추가 획을 줄여 재입력"
        if (path.isEmpty() || next.path.isEmpty()) return "$key 탭 ↔ 긋기"
        if (path.size != next.path.size) return null
        val differences = path.zip(next.path).filter { (a, b) -> a != b }
        val (a, b) = differences.singleOrNull() ?: return null
        return if (abs(a.ordinal - b.ordinal) in listOf(1, 7)) "$key ${a.arrow} → ${b.arrow}" else null
    }
}

enum class ContextCorrection(val label: String) {
    CONSONANT("자음 경계"), FIRST_SWIPE("첫 긋기"), RETURN("되돌림")
}

class InputStatistics internal constructor(private val counts: android.content.SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("gesture_counts", Context.MODE_PRIVATE))
    private var last: KeyStroke? = null
    private var deletionAt: Long? = null

    private var vowelDeleteCount = 0

    internal fun recordTouch(scope: String, key: String, x: Float, y: Float) {
        val bin = touchBin(x, y) ?: return
        increment("touch.$scope.$key.$bin")
    }

    internal fun touchBins(scope: String, key: String) = LongArray(TOUCH_GRID * TOUCH_GRID) {
        counts.getLong("touch.$scope.$key.$it", 0)
    }

    private data class Coda(val scope: String, val base: String, val syllable: String, val cell: String?)
    private var pendingCoda: Coda? = null
    private var deletedCoda: Coda? = null

    internal fun codaInput(resolved: String?, tapBase: String?, result: String?, scope: String?,
                           stroke: KeyStroke? = null, outputKey: String? = null) {
        val previous = deletedCoda
        finishCoda(resolved)
        val base = tapBase?.singleOrNull() ?: return
        val formed = result?.singleOrNull() ?: return
        if (scope == null || base !in '가'..'힣' || (base - '가') % 28 != 0 || formed - base !in 1..27) return
        val cell = stroke?.tapCell?.let { (key, bin) -> "$key/$bin/${stroke.key}/$outputKey" }
        pendingCoda = Coda(scope, tapBase, result, cell)
        if (cell != null) increment("coda.$scope.tapCells.$cell")
        increment("coda.$scope.formed.$result")
        if (previous?.scope == scope && previous.base == tapBase) {
            increment("coda.$scope.retyped.${previous.syllable}→$result")
            if (previous.cell != null && outputKey != null)
                increment("coda.$scope.retypedCells.${previous.cell}/$outputKey")
        }
    }

    internal fun codaDeleted(before: String?, after: String?) {
        deletedCoda = pendingCoda?.takeIf { it.syllable == before && it.base == after }
        pendingCoda = null
    }

    internal fun finishCoda(resolved: String?) {
        pendingCoda?.takeIf { it.syllable == resolved }?.let { increment("coda.${it.scope}.resolved.${it.syllable}") }
        pendingCoda = null
        deletedCoda = null
    }

    internal fun codaCounts(scope: String): Map<String, Map<String, Long>> {
        val prefix = "coda.$scope."
        return counts.all.entries.filter { it.key.startsWith(prefix) }
            .groupBy { it.key.removePrefix(prefix).substringBefore('.') }
            .mapValues { (_, entries) -> entries.associate { it.key.removePrefix(prefix).substringAfter('.') to it.value as Long } }
    }

    private var lastCorrection: ContextCorrection? = null
    private var correctedAt = 0L

    internal fun correctionApplied(kind: ContextCorrection, time: Long) {
        increment("context.${kind.name}.applied")
        lastCorrection = kind
        correctedAt = time
    }

    internal fun applied(kind: ContextCorrection) = counts.getLong("context.${kind.name}.applied", 0)
    internal fun deleted(kind: ContextCorrection) = counts.getLong("context.${kind.name}.deleted", 0)

    internal fun resetGesture() { last = null; deletionAt = null; vowelDeleteCount = 0; lastCorrection = null }
    fun resetSession() { resetGesture(); finishCoda(null) }

    fun backspace(time: Long, composingBeforeDelete: String?) {
        lastCorrection?.let { kind ->
            lastCorrection = null
            if (time - correctedAt in 0..RETRY_MS && deleted(kind) < applied(kind)) {
                increment("context.${kind.name}.deleted")
            }
        }
        val stroke = last ?: return
        if (time - stroke.time !in 0..RETRY_MS) { resetGesture(); return }
        if (stroke.vowel in retryPairs) {
            vowelDeleteCount = when {
                deletionAt == null && composingBeforeDelete == pe.aioo.openmoa.hangul.syllable(stroke.key, stroke.vowel) -> 1
                vowelDeleteCount == 1 && composingBeforeDelete == stroke.key -> 2
                else -> 0
            }
        }
        deletionAt = time
    }

    fun stroke(next: KeyStroke) {
        lastCorrection = null
        val previous = last
        val deletion = deletionAt
        val prefix = storedScreen(next.profile)
        val labels = mutableListOf("자음 입력")
        next.edge?.let { labels.add("키 경계 · ${next.key} $it") }
        next.boundary?.let { labels.add("방향 경계 · $it") }
        if (next.shortStroke) labels.add("최소 거리 직전")
        if (previous != null && deletion != null && next.time - deletion in 0..RETRY_MS) {
            previous.correction(next)?.let {
                labels.add(CORRECTION + it)
                if (previous.key != next.key && next.layoutScope != null)
                    increment(signalKey(next.layoutScope, previous.key, next.key, "retry"))
            }
        }
        val edit = counts.edit()
        next.distributionScope?.let { scope ->
            fun countVowel(s: KeyStroke, kind: String) {
                val prefix = "vowelRetry.$scope.${s.key}.${s.vowel}.$kind."
                fun add(field: String, value: Long) {
                    val name = prefix + field
                    edit.putLong(name, counts.getLong(name, 0L) + value)
                }
                add("count", 1)
                val angle = s.finalAngle ?: return
                val ratio = s.finalThresholdRatio ?: return
                if (!angle.isFinite() || !ratio.isFinite() || ratio <= 0) return
                add("finalDirection.${(pe.aioo.openmoa.hangul.SwipeAngles.wrap(angle + 22.5) / 45).toInt()}", 1)
                add("thresholdPermilleSum", kotlin.math.round(ratio * 1000.0).toLong())
            }
            if (next.vowel in retryPairs) {
                countVowel(next, "recognized")
                if (previous != null && previous.key == next.key && previous.distributionScope == scope &&
                    retryPairs[previous.vowel] == next.vowel && vowelDeleteCount > 0 &&
                    deletion != null && next.time - deletion in 0..RETRY_MS) countVowel(previous, "retyped")
            }
            fun record(kind: String, bin: Int) {
                val name = "gestureDist.$scope.${next.key}.$kind.$bin"
                edit.putLong(name, counts.getLong(name, 0L) + 1)
            }
            next.firstAngle?.takeIf(Double::isFinite)?.let { record("angle", angleBin(it)) }
            next.reachDp?.takeIf { it.isFinite() && it >= 0 }?.let { record("length", lengthBin(it)) }
        }
        next.shadowScope?.let { scope ->
            val key = "angleShadow.$scope." + if (next.shadowChanged) "different" else "same"
            edit.putLong(key, counts.getLong(key, 0L) + 1)
        }
        for (label in labels) {
            val key = "$prefix / $label"
            edit.putLong(key, counts.getLong(key, 0L) + 1)
        }
        edit.apply()
        vowelDeleteCount = 0
        last = next
        deletionAt = null
    }

    private fun signalKey(scope: String, donor: String, target: String, kind: String) = "edge.$scope.$donor.$target.$kind"
    private fun increment(key: String) = counts.edit().putLong(key, counts.getLong(key, 0L) + 1).apply()
    internal fun near(scope: String, rule: ContactBoundary) = increment(signalKey(scope, rule.donor, rule.target, "near"))
    internal fun signal(scope: String, rule: ContactBoundary, kind: String) =
        counts.getLong(signalKey(scope,rule.donor,rule.target,kind),0)

    internal fun resetAngleComparison(scope: String) {
        counts.edit().remove("angleShadow.$scope.different").remove("angleShadow.$scope.same").apply()
    }

    internal fun angleComparison(scope: String): Pair<Long, Long> {
        val different = counts.getLong("angleShadow.$scope.different", 0)
        return (different + counts.getLong("angleShadow.$scope.same", 0)) to different
    }

    internal fun gestureBins(scope: String, key: String, angle: Boolean): LongArray {
        val kind = if (angle) "angle" else "length"
        return LongArray(if (angle) ANGLE_BINS else LENGTH_BINS) { counts.getLong("gestureDist.$scope.$key.$kind.$it", 0) }
    }

    internal fun vowelEvidence(scope: String, key: String, vowel: String, kind: String, field: String = "count") =
        counts.getLong("vowelRetry.$scope.$key.$vowel.$kind.$field", 0L)

    fun recordedTouches() = counts.all.entries.sumOf { (key, value) ->
        if (key.startsWith("touch.")) value as Long else 0L
    }

    internal val rhythmBest get() = counts.getLong("rhythm.best", 0)
    internal val rhythmMax get() = counts.getLong("rhythm.max", 0)
    internal val rhythmPoints get() = counts.getLong("rhythm.points", 0)
    internal val rhythmStrokes get() = counts.getLong("rhythm.strokes", 0)
    internal val rhythmMs get() = counts.getLong("rhythm.ms", 0)
    internal fun recent(grade: RhythmScore.Grade) = counts.getLong("rhythm.last.${grade.name}", 0)
    internal fun lifetime(grade: RhythmScore.Grade) = counts.getLong("rhythm.all.${grade.name}", 0)

    internal fun observeRhythm(refresh: () -> Unit): () -> Unit {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key?.startsWith("rhythm.all.") == true) refresh()
        }
        counts.registerOnSharedPreferenceChangeListener(listener)
        return { counts.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    internal fun recordRhythm(score: RhythmScore) {
        if (RhythmScore.Grade.entries.none { score.count(it) > 0 }) return
        val edit = counts.edit()
            .putLong("rhythm.best", maxOf(rhythmBest, score.maxCombo.toLong()))
            .putLong("rhythm.max", score.maxCombo.toLong())
            .putLong("rhythm.points", score.total)
            .putLong("rhythm.strokes", score.strokes)
            .putLong("rhythm.ms", score.typingMs)
        for (grade in RhythmScore.Grade.entries) {
            val n = score.count(grade).toLong()
            edit.putLong("rhythm.last.${grade.name}", n)
            edit.putLong("rhythm.all.${grade.name}", lifetime(grade) + n)
        }
        edit.apply()
    }

    fun totals() = counts.all.entries.filterNot {
        it.key.startsWith("context.") || it.key.startsWith("rhythm.") || it.key.startsWith("coda.") ||
            it.key.startsWith("vowelRetry.") || it.key.startsWith("gestureDist.") || it.key.startsWith("edge.") ||
            it.key.startsWith("angleShadow.") || it.key.startsWith("touch.")
    }.sortedByDescending { it.value as Long }
    fun clear() { counts.edit().clear().apply(); resetSession() }

    companion object {
        internal const val RETRY_MS = 1500L
        private fun storedScreen(profile: String) = if (profile == "wide") "펼친 화면" else "커버 · 일반 화면"
        private const val CORRECTION = "수정 후보 · "
        internal fun correctionPrefix(profile: String) = "${storedScreen(profile)} / $CORRECTION"

        // Existing retry counters identify the source vowel only, with one destination per source.
        internal val retryPairs = mapOf("ㅙ" to "ㅕ", "ㅕ" to "ㅙ")
        internal const val ANGLE_BINS = 72
        internal const val LENGTH_BINS = 65
        internal fun angleBin(v: Double) = pe.aioo.openmoa.view.AngleHistogram.index(v)
        internal fun lengthBin(v: Float) = (v / 2).toInt().coerceIn(0, LENGTH_BINS-1)
        internal const val TOUCH_GRID = 8
        internal fun touchBin(x: Float, y: Float): Int? {
            if (!(x >= 0 && x < 1 && y >= 0 && y < 1)) return null
            return (y * TOUCH_GRID).toInt() * TOUCH_GRID + (x * TOUCH_GRID).toInt()
        }
        fun allowed(info: EditorInfo?): Boolean {
            if (info == null || info.isPrivateInput()) return false
            return when (info.inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_TEXT, InputType.TYPE_CLASS_NUMBER -> true
                else -> false
            }
        }
    }
}
