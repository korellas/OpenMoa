package pe.aioo.openmoa.stats

import kotlin.math.abs
import kotlin.math.exp

/** Samples refer to the layout before either adaptive layer, including any manual edits. */
internal data class PhysicalTouch(val key: String, val x: Float, val y: Float, val layout: String, val prompt: String,
    val boardX: Float? = null, val boardY: Float? = null, val box: KeyBox? = null)

internal class AdaptiveTouch(val boxes: Map<String, KeyBox>) {
    private val consonants = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private val letters = boxes.filterKeys { it.length == 1 && it[0] in consonants }
    val edges = buildList {
        for ((from, a) in letters) for ((to, b) in letters) {
            val side = when {
                a.t == b.t && a.b == b.b && a.l == b.r -> ContactBoundary.Side.LEFT
                a.t == b.t && a.b == b.b && a.r == b.l -> ContactBoundary.Side.RIGHT
                a.l == b.l && a.r == b.r && a.t == b.b -> ContactBoundary.Side.TOP
                a.l == b.l && a.r == b.r && a.b == b.t -> ContactBoundary.Side.BOTTOM
                else -> continue
            }
            add(ContactBoundary(from, to, side, 5))
        }
    }

    fun hit(x: Float, y: Float) = boxes.entries.firstOrNull { (_, b) -> x >= b.l && x < b.r && y >= b.t && y < b.b }?.key

    fun depth(edge: ContactBoundary, x: Float, y: Float) = when (edge.side) {
        ContactBoundary.Side.TOP -> y
        ContactBoundary.Side.BOTTOM -> 1 - y
        ContactBoundary.Side.LEFT -> x
        ContactBoundary.Side.RIGHT -> 1 - x
    }

    data class Evidence(val rule: ContactBoundary, val recovered: Int, val lost: Int, val checked: Boolean, val neighbourShare: Double?, val unlabeled: Int, val historicMisses: Int, val historicEstimate: Boolean)

    fun evaluate(contacts: List<KeyContact>, layout: String): List<Evidence> {
        val recent = contacts.takeLast(1600).filter { it.physical?.layout == layout }
        val historic = contacts.takeLast(1600).filter { it.physical == null && !it.adjusted && it.x != null && it.y != null }.groupBy { it.key }
        val byKey = recent.groupBy { it.physical!!.key }
        return edges.map { edge ->
            val donor = byKey[edge.donor].orEmpty()
            fun distance(c: KeyContact) = depth(edge, c.physical!!.x, c.physical.y)
            val strip = donor.filter { distance(it) < edge.percent / 100f }
            val wins = strip.filter { it.intended == edge.target }
            val losses = strip.count { it.intended == edge.donor }
            val first = wins.firstOrNull()?.physical?.prompt
            // Freeze the strip width before measuring. A different passage must reproduce the gain
            // and contain nearby correct input on both sides of this shared edge.
            val (training,validation) = strip.partition { it.physical!!.prompt == first }
            fun gain(samples: List<KeyContact>) = samples.count { it.intended == edge.target } -
                5 * samples.count { it.intended == edge.donor }
            val checked = wins.size >= 3 && gain(training) > 0 && gain(validation) > 0 && wins.any { win ->
                val prompt = win.physical!!.prompt
                prompt != first && donor.any { it.intended == edge.donor && it.physical!!.prompt == prompt && distance(it) <= .18f } &&
                    byKey[edge.target].orEmpty().any { it.intended == edge.target && it.physical!!.prompt == prompt && distance(it) >= .82f }
            }
            val neighbour = byKey[edge.target].orEmpty()
            val horizontal = edge.side == ContactBoundary.Side.LEFT || edge.side == ContactBoundary.Side.RIGHT
            fun size(key: String) = boxes.getValue(key).let { if (horizontal) it.width else it.height }
            val ratio = size(edge.target).toDouble() / size(edge.donor)
            fun estimate(from: List<KeyContact>, to: List<KeyContact>): Double? {
                val mass = mutableMapOf<String, Double>()
                fun add(c: KeyContact, fromDonor: Boolean) {
                    val intended = c.intended ?: return
                    if (intended != edge.donor && intended != edge.target) return
                    val x = c.physical?.x ?: c.x ?: return
                    val y = c.physical?.y ?: c.y ?: return
                    val distance = depth(edge,x,y)
                    val signed = if (fromDonor) distance.toDouble() else (distance-1)*ratio
                    val z = (signed - .09) / .08
                    mass[intended] = (mass[intended] ?: 0.0) + exp(-.5*z*z)
                }
                from.forEach { add(it,true) }
                to.forEach { add(it,false) }
                val support = mass.values.sum()
                return if (support >= 4 && mass.size == 2 && mass.values.min() >= .5)
                    (mass.getValue(edge.target)+1)/(support+2) else null
            }
            val oldDonor = historic[edge.donor].orEmpty()
            val currentShare = estimate(donor,neighbour)
            val share = currentShare ?: estimate(oldDonor,historic[edge.target].orEmpty())
            val oldNear = oldDonor.filter { depth(edge,it.x!!,it.y!!) <= .18f }
            Evidence(edge, wins.size, losses, checked, share,
                donor.count { it.intended == null && distance(it) <= .18f } + oldNear.count { it.intended == null },
                oldNear.count { it.intended == edge.target }, currentShare == null && share != null)
        }
    }

    data class Layers(val visible: List<ContactBoundary>, val virtual: List<ContactBoundary>)

    fun layers(selected: Set<String>): Layers {
        val candidates = edges.filter { it.encode() in selected }
        val rules = candidates.filter { a -> candidates.none { it.donor == a.target && it.target == a.donor } }
        // Adjust an actual row seam only where adjacent columns corroborate it.
        fun neighbour(a: ContactBoundary, b: ContactBoundary): Boolean {
            if (a.side != b.side) return false
            val x = boxes.getValue(a.donor)
            val y = boxes.getValue(b.donor)
            return when (a.side) {
                ContactBoundary.Side.TOP, ContactBoundary.Side.BOTTOM -> x.t == y.t && x.b == y.b && (x.r == y.l || y.r == x.l)
                else -> x.l == y.l && x.r == y.r && (x.t == y.b || y.t == x.b)
            }
        }
        val coherent = rules.filter { a -> rules.any { b -> neighbour(a,b) } }
        // Crossing partial seams cannot both stay rectangular at a T-junction.
        val (rows,columns) = coherent.partition { it.side == ContactBoundary.Side.TOP || it.side == ContactBoundary.Side.BOTTOM }
        val visible = if (rows.size >= columns.size) rows else columns
        return Layers(visible, rules - visible.toSet())
    }

    fun challengeText(a: String, b: String, passages: List<String>, previous: String?): String? {
        fun initial(c: Char) = if (c in '가'..'힣') consonants[(c - '가') / 588] else ' '
        val alternatives = passages.filterNot { previous != null && previous in it }
        val phrases = alternatives.flatMap { it.split(' ').windowed(5, partialWindows = true).map { words -> words.joinToString(" ") } }
        return phrases.filter { it != previous && it.any { c -> initial(c) == a.single() } && it.any { c -> initial(c) == b.single() } }
            .maxByOrNull { phrase ->
                val left = phrase.count { initial(it) == a.single() }
                val right = phrase.count { initial(it) == b.single() }
                minOf(left,right) * 10 - abs(left-right)
            }
    }
}
