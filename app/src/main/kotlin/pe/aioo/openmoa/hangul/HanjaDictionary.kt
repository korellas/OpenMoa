package pe.aioo.openmoa.hangul

internal data class HanjaReading(val text: String, val end: Int, val selected: Boolean) {
    companion object {
        // Longer than the longest reading in the bundled dictionary.
        const val WINDOW = 64

        fun from(text: CharSequence, start: Int, end: Int, offset: Int): HanjaReading? {
            if (offset < 0 || start !in 0..text.length || end !in 0..text.length) return null
            val left = minOf(start, end)
            val right = maxOf(start, end)
            val selected = left != right
            if (right - left > WINDOW) return null
            val word = if (selected) text.subSequence(left, right).toString()
                else text.subSequence(maxOf(0, left - WINDOW), left).toString().takeLastWhile { it in '가'..'힣' }
            if (word.isEmpty() || word.any { it !in '가'..'힣' }) return null
            return HanjaReading(word, offset + right, selected)
        }
    }
}

internal class HanjaDictionary(private val data: String) {
    data class Candidate(val word: String, val note: String, val readings: String)
    data class Match(val reading: String, val candidates: List<Candidate>)

    // hanja.txt is ordered by reading. Search the original lines without building a map of every word.
    private fun entries(key: String): List<Pair<String, String>> {
        var low = 0
        var high = data.length
        while (low < high) {
            val mid = (low + high) ushr 1
            val start = data.lastIndexOf('\n', mid - 1) + 1
            val end = data.indexOf('\n', mid).let { if (it < 0) data.length else it }
            val colon = data.indexOf(':', start)
            if (colon !in start until end || data.substring(start, colon) < key) low = minOf(end + 1, data.length)
            else high = start
        }
        val matches = mutableListOf<Pair<String, String>>()
        var start = low
        val prefix = "$key:"
        while (data.startsWith(prefix, start)) {
            val end = data.indexOf('\n', start).let { if (it < 0) data.length else it }
            val entry = data.substring(start + prefix.length, end)
            matches.add(entry.substringBefore(':') to entry.substringAfter(':', ""))
            start = end + 1
        }
        return matches
    }

    fun lookup(input: HanjaReading): Match? {
        val glosses = mutableMapOf<Char, Map<String, String>>()
        for (start in input.text.indices) {
            val key = input.text.substring(start)
            val entries = entries(key)
            if (entries.isNotEmpty()) {
                val candidates = entries.map { (word, note) ->
                    val characters = word.codePoints().toArray()
                    val details = if (key.length == 1 || characters.size != key.length) "" else
                        characters.mapIndexed { i, code ->
                            val glyph = String(Character.toChars(code))
                            val syllable = key[i]
                            val gloss = glosses.getOrPut(syllable) { entries(syllable.toString()).toMap() }[glyph]
                            if (gloss.isNullOrBlank()) "$glyph($syllable)" else "$glyph ${gloss.substringBefore(',')}"
                        }.joinToString(" · ")
                    Candidate(word, note, details)
                }
                return Match(key, candidates)
            }
            if (input.selected) break
        }
        return null
    }
}
