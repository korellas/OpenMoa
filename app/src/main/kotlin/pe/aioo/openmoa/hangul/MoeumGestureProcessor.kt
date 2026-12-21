package pe.aioo.openmoa.hangul

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

internal class MoeumGestureProcessor(
    startX: Float, startY: Float,
    private val angles: SwipeAngles,
    private val threshold: Float,
    private val returnThreshold: Float = threshold,
    private val measurementTarget: String? = null,
    private val measureEntry: Boolean = false,
    private val checkAngles: Boolean = false,
) {
    private val originX = startX.toInt()
    private val originY = startY.toInt()
    private var baseX = originX
    private var baseY = originY
    private var lastSector = -1
    private var state: VowelNode? = null
    val vowel get() = state?.vowel
    class Alternative(val vowel: String, val degrees: Double)
    var alternative: Alternative? = null
        private set
    var steps = 0
        private set
    var lastAcceptedAngle = 0.0
        private set
    var lastDistanceOverThreshold = 0f
        private set
    var longest = 0f
        private set
    private var longestReturn = 0f

    private fun isReturn(sector: Int): Boolean {
        val gap = abs(sector - lastSector)
        return steps > 0 && minOf(gap, 16 - gap) >= 6
    }

    private fun continuation(sector: Int): VowelNode? {
        val bit = 1 shl sector
        val current = state
        return if (current == null || current.restart and bit != 0) firstVowels[sector]
            else current.next.firstOrNull { (mask, _) -> mask and bit != 0 }?.second
    }

    private fun adjacentVowel(angle: Double, sector: Int, next: VowelNode): Alternative? {
        val left = SwipeAngles.wrap(angle - angles.sectorStart(sector))
        val right = SwipeAngles.wrap(angles.sectorStart(sector + 1) - angle)
        val degrees = minOf(left, right)
        if (degrees >= ContextBoundary.MAX_ANGLE) return null
        val other = (sector + if (left < right) 15 else 1) % 16
        if (steps > 0 && (!isReturn(sector) || !isReturn(other))) return null
        val candidate = continuation(other) ?: return null
        if (candidate.vowel == next.vowel) return null
        return Alternative(candidate.vowel, degrees)
    }

    fun returnSample(density: Float): ReturnSample? {
        val target = measurementTarget ?: return null
        if (measureEntry) return if (longestReturn > 0f) ReturnSample(true, longestReturn / density) else null
        if (vowel != target) return null
        val canLeave = firstVowels.indices.any { isReturn(it) && continuation(it)?.let { next -> next.vowel != vowel } == true }
        return if (canLeave) ReturnSample(false, longestReturn / density) else null
    }

    /** Returns the accepted leg's angle in screen coordinates (right = zero). */
    fun update(x: Float, y: Float): Double? {
        val px = x.toInt()
        val py = y.toInt()
        val dx = px - baseX
        val dy = py - baseY
        if (dx == 0 && dy == 0) return null
        val distance = hypot(dx.toDouble(), dy.toDouble())
        longest = maxOf(longest, distance.toFloat())
        var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble()))
        var sector = angles.sector(angle)
        if (sector == lastSector) {
            baseX = px
            baseY = py
            return null
        }
        val gap = abs(sector - lastSector)
        val turn = minOf(gap, 16 - gap)
        val returning = isReturn(sector)
        if (returning && measurementTarget != null) {
            val next = continuation(sector)
            if (next != null && next.vowel != vowel && (if (measureEntry) next.vowel else vowel) == measurementTarget) {
                longestReturn = maxOf(longestReturn, distance.toFloat())
                return null
            }
        }
        val required = if (returning) returnThreshold else threshold
        if (distance <= required) return null
        baseX = px
        baseY = py
        if (steps == 1 && turn < 3) {
            angle = Math.toDegrees(atan2((py - originY).toDouble(), (px - originX).toDouble()))
            sector = angles.sector(angle)
            state = null
            steps = 0
        }
        val next = continuation(sector) ?: return null
        // Keep the physical path intact so a later leg can still form a compound vowel.
        if (checkAngles) alternative = adjacentVowel(angle, sector, next)
        lastAcceptedAngle = angle
        longestReturn = 0f
        lastDistanceOverThreshold = distance.toFloat() / required
        state = next
        lastSector = sector
        steps++
        return angle
    }
}

// Each bit is a clockwise sector starting just clockwise of up (bit 0).
// A restart selects a first vowel again. Shared suffixes need only one node.
private class VowelNode(val vowel: String, val restart: Int = 0, vararg val next: Pair<Int, VowelNode>)
private val yae = VowelNode("ㅒ")
private val ya = VowelNode("ㅑ", 0, 0x7e00 to yae)
private val ae = VowelNode("ㅐ", 0, 0x007e to ya)
private val aClockwise = VowelNode("ㅏ", 0x0020, 0xff81 to ae)
private val aCounterclockwise = VowelNode("ㅏ", 0x0004, 0xff81 to ae)
private val ye = VowelNode("ㅖ")
private val yeo = VowelNode("ㅕ", 0, 0x007e to ye)
private val e = VowelNode("ㅔ", 0, 0x7e00 to yeo)
private val eoClockwise = VowelNode("ㅓ", 0x2000, 0x81ff to e)
private val eoCounterclockwise = VowelNode("ㅓ", 0x0200, 0x81ff to e)
private val yo = VowelNode("ㅛ")
private val wae = VowelNode("ㅙ", 0, 0x8007 to yo)
private val wa = VowelNode("ㅘ", 0, 0x1f00 to wae, 0x8005 to yo)
private val oe = VowelNode("ㅚ", 0, 0x0018 to wa, 0x3800 to yeo, 0xc007 to yo)
private val oClockwise = VowelNode("ㅗ", 0x0006, 0x0018 to wa, 0x05e0 to oe)
private val oCounterclockwise = VowelNode("ㅗ", 0x4000, 0x0018 to wa, 0x07e0 to oe)
private val we = VowelNode("ㅞ")
private val wo = VowelNode("ㅝ", 0, 0x007f to we)
private val yu = VowelNode("ㅠ")
private val wi = VowelNode("ㅟ", 0, 0x1800 to wo, 0x07e0 to yu)
private val uClockwise = VowelNode("ㅜ", 0x0200, 0x1800 to wo, 0xe007 to wi)
private val uCounterclockwise = VowelNode("ㅜ", 0x0040, 0x1800 to wo, 0xe007 to wi)
private val iNorthEastClockwise = VowelNode("ㅣ", 0x0008, 0x1f00 to ae, 0x0080 to oe)
private val iNorthEastCounterclockwise = VowelNode("ㅣ", 0, 0x1c00 to ae, 0x0380 to oe, 0x0020 to wa)
private val iNorthWestClockwise = VowelNode("ㅣ", 0x8000, 0x0018 to wa, 0x01e0 to oe)
private val iNorthWestCounterclockwise = VowelNode("ㅣ", 0x1000, 0x0078 to e)
private val uiFromRight = VowelNode("ㅢ", 0, 0x0038 to ya, 0x01c0 to yu)
private val euSouthEastClockwise = VowelNode("ㅡ", 0x0080, 0x1800 to wo, 0x0001 to wi, 0xe000 to uiFromRight)
private val euSouthEastCounterclockwise = VowelNode("ㅡ", 0x0010, 0xf000 to uiFromRight, 0x0800 to ae)
private val uiFromLeft = VowelNode("ㅢ", 0, 0x1c00 to yeo, 0x0380 to yu)
private val euSouthWestClockwise = VowelNode("ㅡ", 0x0900, 0x0010 to e, 0x000f to uiFromLeft)
private val euSouthWestCounterclockwise = VowelNode("ㅡ", 0x0180, 0x000f to uiFromLeft, 0x3000 to wo, 0x8000 to wi)

private val firstVowels = arrayOf(
    oClockwise, iNorthEastCounterclockwise, iNorthEastClockwise, aCounterclockwise,
    aClockwise, euSouthEastCounterclockwise, euSouthEastClockwise, uCounterclockwise,
    uClockwise, euSouthWestCounterclockwise, euSouthWestClockwise, eoCounterclockwise,
    eoClockwise, iNorthWestCounterclockwise, iNorthWestClockwise, oCounterclockwise
)
