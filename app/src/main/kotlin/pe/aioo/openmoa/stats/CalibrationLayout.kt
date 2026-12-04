package pe.aioo.openmoa.stats

import android.content.Context
import pe.aioo.openmoa.config.keyboardPreferences

/** The two persisted layout hashes from either side of the resource renumbering in 1.35. */
internal data class CalibrationLayout(val id: String, val id135: String) {
    fun normalize(contact: KeyContact): KeyContact {
        val point = contact.physical ?: return contact
        return if (id != id135 && point.layout == id135) contact.copy(physical = point.copy(layout = id)) else contact
    }

    fun restore(context: Context, profileHand: String) {
        if (id == id135) return
        val prefs = context.keyboardPreferences
        val old = "$profileHand.$id135"
        val dest = "$profileHand.$id"
        val marker = "layout135Restored.$old"
        if (prefs.contains(marker)) return
        val settings = prefs.edit()
        for ((key, value) in prefs.all) {
            val prefix = listOf("densityMap.v1.", "ordinaryMap.v1.", "adaptiveRules.", "codaRules.")
                .firstOrNull { key == it + old || key.startsWith(it + old + ".") } ?: continue
            val target = prefix + dest + key.removePrefix(prefix + old)
            if (prefs.contains(target)) continue
            when (value) {
                is String -> settings.putString(target, value)
                is Set<*> -> settings.putStringSet(target, value.filterIsInstance<String>().toSet())
                is Long -> settings.putLong(target, value)
            }
        }
        // Move the counters in one edit so a retry cannot count a 1.35 tap twice.
        val stats = context.getSharedPreferences("gesture_counts", Context.MODE_PRIVATE)
        val counts = stats.edit()
        for ((key, value) in stats.all) {
            val kind = key.substringBefore('.')
            if (value !is Long || kind !in countKinds || !key.startsWith("$kind.$old.")) continue
            val target = "$kind.$dest." + key.removePrefix("$kind.$old.")
            counts.putLong(target, stats.getLong(target, 0L) + value).remove(key)
        }
        counts.apply()
        settings.putBoolean(marker, true).apply()
    }

    companion object {
        private val countKinds = setOf("touch", "edge", "coda", "gestureDist", "vowelRetry")

        fun from(prefix: List<Int>, keys: List<Pair<String, List<Int>>>): CalibrationLayout {
            var stable = prefix.hashCode()
            var shifted = stable
            for ((name, dimensions) in keys) {
                val legacy = legacyKey(name)
                val token = legacy ?: name.hashCode()
                stable = 31 * stable + token
                // In APK 1.35, clipboardOtpGroup occupied 0x7f09008b and shifted subsequent IDs by one.
                shifted = 31 * shifted + if (legacy != null && legacy >= 0x7f09008b) legacy + 1 else token
                for (dimension in dimensions) {
                    stable = 31 * stable + dimension
                    shifted = 31 * shifted + dimension
                }
            }
            return CalibrationLayout(stable.toUInt().toString(16), shifted.toUInt().toString(16))
        }

        // Storage tokens from the shipped 1.34 Korean layout. New keys use their stable resource names.
        private fun legacyKey(name: String): Int? = when (name) {
            "araeaKey" -> 0x7f090053
            "asteriskKey" -> 0x7f090058
            "backspaceKey" -> 0x7f090064
            "bieupKey" -> 0x7f09006c
            "caretKey" -> 0x7f090078
            "chieutKey" -> 0x7f090085
            "commaQuestionDotExclamationKey" -> 0x7f09008f
            "digeutKey" -> 0x7f0900b4
            "emojiKey" -> 0x7f0900d2
            "enterKey" -> 0x7f0900de
            "euKey" -> 0x7f0900e0
            "giyeokKey" -> 0x7f0900fb
            "hanjaNumberPunctuationKey" -> 0x7f090103
            "hieutKey" -> 0x7f090107
            "iKey" -> 0x7f09010e
            "ieungKey" -> 0x7f090111
            "jieutKey" -> 0x7f09011f
            "kieukKey" -> 0x7f090125
            "languageKey" -> 0x7f090128
            "mieumKey" -> 0x7f090151
            "nieunKey" -> 0x7f09017f
            "pieupKey" -> 0x7f0901ac
            "rieulKey" -> 0x7f0901bc
            "semicolonKey" -> 0x7f0901dd
            "siotKey" -> 0x7f0901e7
            "spaceKey" -> 0x7f0901f2
            "ssangbieupKey" -> 0x7f0901ff
            "ssangdigeutKey" -> 0x7f090200
            "ssanggiyeokKey" -> 0x7f090201
            "ssangjieutKey" -> 0x7f090202
            "ssangsiotKey" -> 0x7f090203
            "tieutKey" -> 0x7f090237
            "tildeKey" -> 0x7f090238
            else -> null
        }
    }
}
