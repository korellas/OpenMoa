package pe.aioo.openmoa.stats

/** A bit identifies one measured cell immediately below the backspace key. */
internal object DeleteEdgeTrial {
    const val DELETE = "⌫"
    const val VOWEL = "ㅣ"
    const val TRAIN = 8
    const val TOTAL = 14
    private const val SIDE = InputStatistics.TOUCH_GRID
    private const val ROWS = 2

    data class Tap(val delete: Boolean, val cell: Int, val output: String)
    data class Score(val gains: Int, val losses: Int, val deleteCount: Int, val vowelCount: Int,
                     val deleteErrors: Int, val vowelErrors: Int, val allCellsChecked: Boolean) {
        val accepted get() = allCellsChecked && gains > 0 && losses == 0 && vowelCount > vowelErrors
    }

    fun cell(x: Float, y: Float): Int {
        if (!(x >= 0 && x < 1 && y >= 0 && y < ROWS.toFloat() / SIDE)) return -1
        return (y * SIDE).toInt() * SIDE + (x * SIDE).toInt()
    }

    fun contains(mask: Int, cell: Int) = cell in 0 until ROWS * SIDE && (mask and (1 shl cell)) != 0

    private fun stripTo(cell: Int): Int {
        var strip = 0
        for (rowCell in cell % SIDE..cell step SIDE) strip = strip or (1 shl rowCell)
        return strip
    }

    fun fit(taps: List<Tap>): Int {
        if (taps.none { !it.delete && it.output == VOWEL }) return 0
        var mask = 0
        for (cell in 0 until ROWS * SIDE) {
            val strip = stripTo(cell)
            val misses = taps.count { it.cell == cell && it.delete && it.output == VOWEL }
            if (misses >= 2 && taps.none { !it.delete && contains(strip, it.cell) })
                mask = mask or strip
        }
        return mask
    }

    fun verify(mask: Int, taps: List<Tap>): Score {
        val changed = taps.filter { it.output == VOWEL && contains(mask, it.cell) }
        val checked = changed.filter { it.delete }.fold(0) { cells, tap -> cells or stripTo(tap.cell) }
        val deleteCount = taps.count { it.delete }
        return Score(changed.count { it.delete }, changed.count { !it.delete },
            deleteCount, taps.size - deleteCount, taps.count { it.delete && it.output != DELETE },
            taps.count { !it.delete && it.output != VOWEL }, checked == mask)
    }
}
