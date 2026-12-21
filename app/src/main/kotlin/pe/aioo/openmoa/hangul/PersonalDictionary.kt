package pe.aioo.openmoa.hangul

import android.content.Context
import android.content.SharedPreferences
import pe.aioo.openmoa.stats.DensityMap
import java.security.MessageDigest
import java.util.Base64

internal class PersonalDictionary(private val store: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("personal_dictionary", Context.MODE_PRIVATE))

    var enabled: Boolean
        get() = store.getBoolean("enabled", false)
        set(value) { store.edit().putBoolean("enabled", value).apply() }

    fun clear() = store.edit().clear().putBoolean("enabled", enabled).apply()

    // A short context can still be guessed. Keep the counts private and out of backups.
    private fun prefix(context: String, action: Char): String =
        Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256")
            .digest((context + action).toByteArray()))

    fun learn(word: String) {
        if (!enabled || word.length !in 2..32 || word.any { it !in '가'..'힣' }) return
        val strokes = hangulStrokes(word)
        val updates = mutableSetOf<String>()
        for (i in 2 until strokes.length step 2) {
            val history = strokes.substring(maxOf(0, i - CONTEXT_CHARS), i)
            updates += prefix(history, strokes[i + 1]) + DensityMap.LETTERS.indexOf(strokes[i])
        }
        val edit = store.edit()
        if (updates.any { !store.contains(it) }) {
            val rows = store.all
            if (rows.size + updates.size > MAX_ENTRIES) {
                rows.entries.filter { it.value is Int && it.key !in updates }
                    .sortedBy { it.value as Int }.take(MAX_ENTRIES / 4).forEach { edit.remove(it.key) }
            }
        }
        for (key in updates) edit.putInt(key, (store.getInt(key, 0) + 1).coerceAtMost(64))
        edit.apply()
    }

    fun count(history: String, action: Char, index: Int): Int =
        if (enabled) store.getInt(prefix(history, action) + index, 0) else 0

    fun frequencies(history: String, action: Char): IntArray? {
        if (!enabled || history.isEmpty()) return null
        val key = prefix(history.takeLast(CONTEXT_CHARS), action)
        return IntArray(DensityMap.LETTERS.length) { store.getInt(key + it, 0) }.takeIf { it.sum() >= MIN_OBSERVATIONS }
    }

    private companion object {
        const val MAX_ENTRIES = 2048
    }
}
