package pe.aioo.openmoa.view

import pe.aioo.openmoa.config.*
import pe.aioo.openmoa.hangul.ContextBoundary
import pe.aioo.openmoa.hangul.simpleCodas
import pe.aioo.openmoa.stats.ContactBoundary
import pe.aioo.openmoa.stats.DensityMap
import kotlin.math.ceil

internal fun KeyLayout.contextHit(source: EditableKey, x: Float, y: Float, vowel: String?): String? {
    val weights = contextWeights ?: return null
    if (overlapping || x < source.left || x >= source.right || y < source.top || y >= source.bottom) return null
    val edge = minOf(minOf(x-source.left, source.right-x)/source.width,
        minOf(y-source.top, source.bottom-y)/source.height)
    if (edge >= .2f || (vowel == null && !acceptsSimpleCoda())) return null
    val key = source.defaultLabel
    val letters = DensityMap.LETTERS
    val owner = letters.indexOf(key)
    if (owner < 0 || key !in densityCells || adaptive.hit(x,y) != key || resolvedKey(x,y) !== source) return null
    val evidence = weights(vowel) ?: return null

    // Walk the existing hit map in four connected directions, stopping at gaps and functions.
    val side = DensityMap.SIDE
    val radius = ceil(ContextBoundary.RADIUS * side).toInt()
    val stride = radius * 2 + 1
    val visited = BooleanArray(stride * stride)
    val distances = DoubleArray(letters.length) { Double.POSITIVE_INFINITY }
    val targets = arrayOfNulls<EditableKey>(letters.length)
    var adjusted = false
    fun visit(dx: Int, dy: Int) {
        val steps = kotlin.math.abs(dx) + kotlin.math.abs(dy)
        if (adjusted || steps > radius) return
        val cell = (dy + radius) * stride + dx + radius
        if (visited[cell]) return
        visited[cell] = true
        val px = x + dx * source.width.toFloat() / side
        val py = y + dy * source.height.toFloat() / side
        val hit = resolvedKey(px, py) ?: return
        val label = hit.defaultLabel
        if (label !in densityCells) return
        if (hit.isRedirectedAt(px, py) || (vowel == null && codaCandidate(label, px, py) != null)) {
            adjusted = true
            return
        }
        val id = letters.indexOf(label)
        val d = (steps - .5).coerceAtLeast(0.0) / side
        if (d < distances[id]) {
            distances[id] = d
            targets[id] = hit
        }
        visit(dx-1,dy)
        visit(dx+1,dy)
        visit(dx,dy-1)
        visit(dx,dy+1)
    }
    visit(0, 0)
    if (adjusted) return null
    val winner = evidence.choose(owner, distances)
    if (winner == owner) return null
    val target = targets[winner] ?: return null
    val candidate = target.defaultLabel
    // A manual boundary can be narrower than the sampling step.
    fun samePair(rule: ContactBoundary) = (rule.donor == key && rule.target == candidate) ||
        (rule.donor == candidate && rule.target == key)
    if (layers.visible.any(::samePair) || virtualBoundaries.any(::samePair) ||
        (vowel == null && codaBoundaries.any(::samePair))) return null
    if (vowel == null) {
        if (key !in simpleCodas || candidate !in simpleCodas) return null
    } else {
        val hand = inputHand
        val length = context.keyDistancePx(profile,key,hand)
        if (length != context.keyDistancePx(profile,candidate,hand) ||
            context.keyReturnDistancePx(profile,key,hand,length) != context.keyReturnDistancePx(profile,candidate,hand,length)) return null
        val prefs = context.keyboardPreferences
        if (!prefs.keyAngles(profile,key,hand).sectorEdges().contentEquals(
                prefs.keyAngles(profile,candidate,hand).sectorEdges())) return null
    }
    showBoundaryFeedback(target,x,y)
    return candidate
}
