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

    fun codaTarget(point: PhysicalTouch, rules: List<ContactBoundary>): String? =
        rules.asSequence().filter {
            it.donor == point.key && depth(it, point.x, point.y) < it.percent / 100f
        }.minByOrNull { depth(it, point.x, point.y) }?.target

    fun evaluate(contacts: List<KeyContact>, layout: String, coda: Boolean = false): List<Evidence> {
        val eligible = contacts.takeLast(1600).filter {
            if (coda) it.role == TouchRole.SIMPLE_CODA && it.plainCodaTap && it.key == it.physical?.key
            else it.role == null || it.role == TouchRole.ONSET
        }
        val recent = eligible.filter { it.physical?.layout == layout }
        val historic = eligible.filter { it.physical == null && !it.adjusted && it.x != null && it.y != null }.groupBy { it.key }
        val byKey = recent.groupBy { it.physical!!.key }
        return edges.filter { !coda || it.target in pe.aioo.openmoa.hangul.simpleCodas }.map { base ->
            val donor = byKey[base.donor].orEmpty()
            // Fit the coda strip on the first passage with a nearby labeled miss.
            // The later passage used for verification cannot increase this width.
            val edge = if (coda) {
                val nearby = donor.filter { it.intended == base.target && depth(base,it.physical!!.x,it.physical.y) < .15f }
                val firstPassage = nearby.firstOrNull()?.physical?.prompt
                val width = nearby.filter { it.physical!!.prompt == firstPassage }
                    .maxOfOrNull { depth(base,it.physical!!.x,it.physical.y) } ?: 0f
                base.copy(percent = (1 + (width * 100).toInt()).coerceIn(base.percent,15))
            } else base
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
            val checked = (!coda || losses == 0) && wins.size >= 3 && gain(training) > 0 && gain(validation) > 0 && wins.any { win ->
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

    fun challengeText(a: String, b: String, passages: List<String>, previous: String?, coda: Boolean = false): String? {
        fun letter(c: Char): Char {
            if (c !in '가'..'힣') return ' '
            val syllable = c - '가'
            return if (coda) " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"[syllable % 28]
                else consonants[syllable / 588]
        }
        val alternatives = passages.filterNot { previous != null && previous in it }
        val phrases = alternatives.flatMap { it.split(' ').windowed(5, partialWindows = true).map { words -> words.joinToString(" ") } }
        return phrases.filter { it != previous && it.any { c -> letter(c) == a.single() } && it.any { c -> letter(c) == b.single() } }
            .maxByOrNull { phrase ->
                val left = phrase.count { letter(it) == a.single() }
                val right = phrase.count { letter(it) == b.single() }
                minOf(left,right) * 10 - abs(left-right)
            }
    }
}
