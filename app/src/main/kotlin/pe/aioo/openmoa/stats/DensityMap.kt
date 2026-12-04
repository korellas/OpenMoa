package pe.aioo.openmoa.stats

import java.util.Base64
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor

/** Coordinates are fractions of physical key widths/heights, before input correction. */
internal data class KeyCell(val column: Int, val row: Int)

internal class DensityMap private constructor(
    val cells: Map<String, KeyCell>,
    private val owners: ByteArray,
    private val tileLabels: List<String>? = null
) {
    private val width = (cells.values.maxOf { it.column } + 1) * SIDE
    val id = Integer.toHexString(owners.contentHashCode())

    private val tiles = tileLabels?.withIndex()?.associate { it.value to it.index }
    val includesFunctions get() = tiles != null

    fun keyAt(source: String, x: Float, y: Float): String? {
        if (x !in 0f..1f || y !in 0f..1f) return null
        if (tiles != null) {
            val tile = tiles[source] ?: return null
            val ix = (x * SIDE).toInt().coerceAtMost(SIDE - 1)
            val iy = (y * SIDE).toInt().coerceAtMost(SIDE - 1)
            return tileLabels!![owners[(tile * SIDE + iy) * SIDE + ix].toInt()]
        }
        val cell = cells[source] ?: return null
        val column = cell.column * SIDE + (x * SIDE).toInt().coerceAtMost(SIDE - 1)
        val row = cell.row * SIDE + (y * SIDE).toInt().coerceAtMost(SIDE - 1)
        return labels.getOrNull(owners[row * width + column].toInt())
    }

    fun encode(): String {
        val data = Base64.getEncoder().encodeToString(owners)
        return if (tileLabels == null) data else "all.${tileLabels.hashCode()}.$data"
    }

    data class Replay(val map: DensityMap, val onset: TrialCount, val coda: TrialCount, val functions: TrialCount = TrialCount())

    companion object {
        const val SIDE = 32
        const val LETTERS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
        private val labels = LETTERS.map(Char::toString)
        private const val SIGMA = .24
        private const val PRIOR_SIGMA = .32
        private const val PRIOR = 8.0

        fun decode(cells: Map<String, KeyCell>, encoded: String, keys: Set<String> = cells.keys): DensityMap? {
            if (cells.isEmpty()) return null
            if (encoded.startsWith("all.")) {
                val names = keys.sorted()
                val prefix = "all.${names.hashCode()}."
                val size = names.size * SIDE * SIDE
                if (!encoded.startsWith(prefix) || encoded.length - prefix.length != 4 * ((size + 2) / 3)) return null
                val data = try { Base64.getDecoder().decode(encoded.substring(prefix.length)) }
                    catch (_: IllegalArgumentException) { return null }
                if (data.size != size || data.any { it.toInt() !in names.indices }) return null
                return DensityMap(cells, data, names)
            }
            val size = (1 + cells.values.maxOf { it.column }) * (1 + cells.values.maxOf { it.row }) * SIDE * SIDE
            if (encoded.length != 4 * ((size + 2) / 3)) return null
            val bytes = try { Base64.getDecoder().decode(encoded) } catch (_: IllegalArgumentException) { return null }
            return if (bytes.size == size && bytes.all { it == (-1).toByte() || it.toInt() in labels.indices })
                DensityMap(cells, bytes) else null
        }

        /** Ordinary bins use the visible physical key at DOWN as a weak label. */
        fun fromOrdinary(cells: Map<String, KeyCell>, boxes: Map<String, KeyBox>,
                         bins: Map<String, LongArray>): DensityMap? {
            if (cells.isEmpty() || boxes.isEmpty()) return null
            val side = InputStatistics.TOUCH_GRID
            val samples = boxes.mapValues { (key, box) ->
                bins[key]?.takeIf { it.size == side * side }?.asIterable()?.mapIndexedNotNull { i, count ->
                    if (count <= 0L) null else TouchMass(
                        box.l + (i % side + .5f) * box.width / side,
                        box.t + (i / side + .5f) * box.height / side, count.toDouble())
                }.orEmpty()
            }
            if (samples.values.none { it.isNotEmpty() }) return null
            val names = boxes.keys.sorted()
            return DensityMap(cells, edgeTiles(names, boxes, emptySet(), samples, null, true), names)
        }

        /** Hold out the final passage, including all its repetitions, before fitting. */
        fun replay(cells: Map<String, KeyCell>, layout: String, contacts: List<KeyContact>,
                   appliedCodas: Map<Int, String> = emptyMap(),
                   boxes: Map<String, KeyBox> = emptyMap(), aliases: Map<String, String> = emptyMap(),
                   codaTarget: (PhysicalTouch) -> String? = { null }): Replay? {
            val keys = if (boxes.isEmpty()) cells.keys else boxes.keys
            fun actual(c: KeyContact) = aliases[c.key] ?: c.key
            val eligible = contacts.indices.filter { i ->
                val c = contacts[i]
                val p = c.physical
                p != null && p.layout == layout && (p.prompt.toIntOrNull()?.let { it >= 0 } == true || p.prompt.startsWith("keytap.")) &&
                    p.x in 0f..1f && p.y in 0f..1f && p.key in keys && c.intended in keys && actual(c) in keys &&
                    (c.intended !in cells || c.role == TouchRole.ONSET || c.role == TouchRole.SIMPLE_CODA && c.plainCodaTap)
            }
            val (guided, natural) = eligible.partition { contacts[it].physical!!.prompt.startsWith("keytap.") }
            val passage = natural.lastOrNull()?.let { contacts[it].physical!!.prompt }
            val split = natural.indexOfLast { contacts[it].physical!!.prompt != passage } + 1
            val train = (natural.take(split).filter { contacts[it].physical!!.prompt != passage } + guided).map { contacts[it] }
            if (train.isEmpty()) return null
            val letters = fit(cells, train.filter { it.intended in cells && it.physical!!.key in cells })
            val map = if (boxes.isEmpty()) letters ?: return null else {
                val names = boxes.keys.sorted()
                val owners = functionKeyTiles(names, boxes, cells.keys, train, letters)
                DensityMap(cells, owners, names)
            }
            val result = Replay(map, TrialCount(), TrialCount())
            for (i in natural.drop(split)) {
                val c = contacts[i]
                val p = c.physical!!
                val count = when {
                    c.intended !in cells -> result.functions
                    c.role == TouchRole.ONSET -> result.onset
                    else -> result.coda
                }
                val common = map.keyAt(p.key,p.x,p.y)!!
                val output = if (c.role == TouchRole.SIMPLE_CODA && c.plainCodaTap && common == p.key) codaTarget(p) ?: common else common
                count.record(appliedCodas[i] ?: actual(c)!!, output, c.intended!!)
            }
            return result
        }

        private fun fit(cells: Map<String, KeyCell>, contacts: List<KeyContact>): DensityMap? {
            if (contacts.isEmpty()) return null
            val width = (1 + cells.values.maxOf { it.column }) * SIDE
            val height = (1 + cells.values.maxOf { it.row }) * SIDE
            val bins = cells.mapValues { DoubleArray(width * height) }
            val counts = mutableMapOf<String, Int>()
            val rowCount = IntArray(height / SIDE)
            val rowX = DoubleArray(rowCount.size)
            val rowY = DoubleArray(rowCount.size)
            for (c in contacts) {
                val target = c.intended!!
                val p = c.physical!!
                val from = cells.getValue(p.key)
                val to = cells.getValue(target)
                if (abs(from.row-to.row) + abs(from.column-to.column) > 1) continue
                val x = from.column + p.x.toDouble()
                val y = from.row + p.y.toDouble()
                val gx = x*SIDE - .5
                val gy = y*SIDE - .5
                val ix = floor(gx).toInt()
                val iy = floor(gy).toInt()
                val bin = bins.getValue(target)
                for (dy in 0..1) for (dx in 0..1) {
                    val col = (ix+dx).coerceIn(0,width-1)
                    val row = (iy+dy).coerceIn(0,height-1)
                    bin[row*width+col] += (1-abs(gx-ix-dx)) * (1-abs(gy-iy-dy))
                }
                rowX[to.row] += x-to.column-.5
                rowY[to.row] += y-to.row-.5
                rowCount[to.row]++
                counts[target] = counts.getOrDefault(target,0)+1
            }
            if (counts.isEmpty()) return null
            val owners = ByteArray(width*height) { -1 }
            val best = DoubleArray(owners.size) { -1.0 }
            val radius = ceil(4*SIGMA*SIDE).toInt()
            val weights = DoubleArray(radius+1) { exp(-.5*it*it/(SIGMA*SIGMA*SIDE*SIDE)) }
            for ((key,cell) in cells) {
                val count = counts.getOrDefault(key,0)
                val mass = bins.getValue(key)
                val horizontal = DoubleArray(mass.size)
                if (count > 0) for (i in mass.indices) {
                    if (mass[i] == 0.0) continue
                    val x = i % width
                    for (d in maxOf(-x,-radius)..minOf(width-1-x,radius))
                        horizontal[i+d] += mass[i]*weights[abs(d)]
                }
                mass.fill(0.0)
                for (i in horizontal.indices) {
                    if (horizontal[i] == 0.0) continue
                    val y = i / width
                    for (d in maxOf(-y,-radius)..minOf(height-1-y,radius))
                        mass[i+d*width] += horizontal[i]*weights[abs(d)]
                }
                val cx = cell.column+.5+rowX[cell.row]/(rowCount[cell.row]+PRIOR)
                val cy = cell.row+.5+rowY[cell.row]/(rowCount[cell.row]+PRIOR)
                fun gaussian(i: Int, center: Double): Double {
                    val delta = ((i+.5)/SIDE-center)/PRIOR_SIGMA
                    return exp(-.5*delta*delta)
                }
                val px = DoubleArray(width) { gaussian(it,cx) }
                val py = DoubleArray(height) { gaussian(it,cy) }
                val id = labels.indexOf(key).toByte()
                for (i in owners.indices) {
                    val score = (mass[i]/(SIGMA*SIGMA) +
                        PRIOR*px[i%width]*py[i/width]/(PRIOR_SIGMA*PRIOR_SIGMA))/(count+PRIOR)
                    if (score > best[i]) { best[i] = score; owners[i] = id }
                }
            }
            return DensityMap(cells, owners)
        }
    }
}
