package pe.aioo.openmoa.stats

import android.content.SharedPreferences
import org.json.JSONArray
import pe.aioo.openmoa.hangul.SentenceStroke
import pe.aioo.openmoa.hangul.ReturnSample

internal enum class TouchRole { ONSET, SIMPLE_CODA, COMPOUND_CODA }

internal data class KeyContact(
    val key: String?, val x: Float?, val y: Float?,
    val intended: String?, val targetX: Float?, val targetY: Float?, val adjusted: Boolean = false,
    val retained: Boolean = false, val physical: PhysicalTouch? = null,
    val role: TouchRole? = null, val plainCodaTap: Boolean = false, val densityMapId: String? = null
) {
    val editKey get() = key == "지우기"
    val spaceKey get() = key == "␣" || key == "띄어쓰기"
}

/** Append to small batches so a new stroke does not need to decode the previous measurements. */
internal class SentenceMeasurements(private val prefs: SharedPreferences, scope: String) {
    private val prefix = "sentence.$scope."
    val count get() = prefs.getInt(prefix + "count", 0)
    val contactCount get() = prefs.getInt(prefix + "touch.count", 0)
    private val batchSize = 32

    val shadowEnds get() = prefs.getString(prefix + "shadowAngles", null)
    val shadowBaseline get() = prefs.getString(prefix + "shadowBaseline", null)
    val trainingCount get() = prefs.getInt(prefix + "angleTrainingCount", -1)
    val excludedAngleKeys get() = prefs.getStringSet(prefix + "excludedAngleKeys", emptySet()).orEmpty()

    fun setAngleTrial(baseline: String?, candidate: String?, trainedOn: Int, excluded: Set<String>) {
        prefs.edit().putString(prefix + "shadowBaseline", baseline).putString(prefix + "shadowAngles", candidate)
            .putInt(prefix + "angleTrainingCount", trainedOn).putStringSet(prefix + "excludedAngleKeys", excluded).apply()
    }

    val deletes get() = prefs.getInt(prefix + "deletes", 0)
    fun recordBackspace() = prefs.edit().putInt(prefix + "deletes", deletes + 1).apply()

    fun add(contact: KeyContact): Int {
        return append("touch.", JSONArray().put(contact.key).put(contact.x).put(contact.y)
            .put(contact.intended).put(contact.targetX).put(contact.targetY).put(contact.adjusted).put(false)
            .put(contact.physical?.let { JSONArray(listOf(it.key, it.x, it.y, it.layout, it.prompt, it.boardX, it.boardY, it.box?.let { b -> JSONArray(listOf(b.l,b.t,b.r,b.b)) })) }).put(contact.role?.name).put(contact.plainCodaTap).put(contact.densityMapId))
    }

    fun confirmCodaTap(id: Int, intended: String) {
        val key = prefix + "touch." + id / batchSize
        val rows = prefs.getString(key, null)?.lines()?.toMutableList() ?: return
        val index = id % batchSize
        val row = JSONArray(rows[index])
        if (row.optString(3) != intended || row.optString(9) != TouchRole.SIMPLE_CODA.name) return
        rows[index] = row.put(10, true).toString()
        prefs.edit().putString(key, rows.joinToString("\n")).apply()
    }

    fun markRetained(indices: List<Int>) {
        val edit = prefs.edit()
        for ((batch, ids) in indices.distinct().groupBy { it / batchSize }) {
            val key = prefix + "touch." + batch
            val rows = prefs.getString(key, null)?.lines()?.toMutableList() ?: continue
            for (id in ids) {
                val i = id % batchSize
                rows[i] = JSONArray(rows[i]).put(7, true).toString()
            }
            edit.putString(key, rows.joinToString("\n"))
        }
        edit.apply()
    }

    fun contacts(limit: Int = Int.MAX_VALUE): List<KeyContact> = rows("touch.",limit).map { row ->
        fun string(i: Int) = if (row.isNull(i)) null else row.getString(i)
        fun number(i: Int) = if (row.isNull(i)) null else row.getDouble(i).toFloat()
        // Older measurements stored the accessibility caption for a space hit.
        val hit = string(0).let { if (it == "띄어쓰기") "␣" else it }
        KeyContact(hit, number(1), number(2), string(3), number(4), number(5), row.optBoolean(6), row.optBoolean(7),
            row.optJSONArray(8)?.let { PhysicalTouch(it.getString(0), it.getDouble(1).toFloat(), it.getDouble(2).toFloat(), it.getString(3), it.getString(4),
                if (it.isNull(5)) null else it.getDouble(5).toFloat(), if (it.isNull(6)) null else it.getDouble(6).toFloat(),
                it.optJSONArray(7)?.let { a -> KeyBox(a.getInt(0),a.getInt(1),a.getInt(2),a.getInt(3)) }) },
            TouchRole.entries.find { it.name == string(9) }, row.optBoolean(10), string(11))
    }

    fun add(stroke: SentenceStroke) {
        val record = JSONArray().put(stroke.target?.toString().orEmpty()).put(stroke.key)
            .put(stroke.vowel.orEmpty()).put(JSONArray(stroke.angles)).put(stroke.distance.toDouble()).put(stroke.retried).put(stroke.expectedTap).put(stroke.contactIndex).put(stroke.expectedCoda).put(stroke.appliedCoda).put(stroke.promptedDirection?.name).put(stroke.shadowVowel)
        stroke.returnSample?.let { record.put(JSONArray().put(it.intended).put(it.distanceDp.toDouble())) }
        append("", record)
    }

    private fun append(kind: String, record: JSONArray): Int {
        val index = prefs.getInt(prefix + kind + "count", 0)
        val batch = prefix + kind + index / batchSize
        val previous = prefs.getString(batch, "").orEmpty()
        prefs.edit().putString(batch, if (previous.isEmpty()) record.toString() else "$previous\n$record")
            .putInt(prefix + kind + "count", index + 1).apply()
        return index
    }

    private fun rows(kind: String, limit: Int = Int.MAX_VALUE): List<JSONArray> = buildList {
        val size = prefs.getInt(prefix + kind + "count", 0)
        val start = (size - limit).coerceAtLeast(0)
        for (batch in start / batchSize until (size + batchSize - 1) / batchSize) {
            prefs.getString(prefix + kind + batch, "").orEmpty().lineSequence().drop(if (batch == start / batchSize) start % batchSize else 0)
                .filter { it.isNotEmpty() }.forEach { add(JSONArray(it)) }
        }
    }

    fun read(): List<SentenceStroke> = rows("").map { row ->
        val angles = row.getJSONArray(3)
        SentenceStroke(row.getString(0).singleOrNull(), row.getString(1), row.getString(2).ifEmpty { null },
            List(angles.length()) { angles.getDouble(it) }, row.getDouble(4).toFloat(), row.optBoolean(5),
            if (row.isNull(6)) null else row.getBoolean(6), if (row.isNull(7)) null else row.getInt(7),
            if (row.isNull(8)) null else row.getString(8), if (row.isNull(9)) null else row.getString(9),
            pe.aioo.openmoa.hangul.SwipeDirection.entries.find { it.name == row.optString(10) }, if (row.isNull(11)) null else row.getString(11),
            row.optJSONArray(12)?.let { ReturnSample(it.getBoolean(0), it.getDouble(1).toFloat()) })
    }

    fun clear() {
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith(prefix) }.forEach { edit.remove(it) }
        edit.apply()
    }
}
