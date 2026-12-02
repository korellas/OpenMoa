package pe.aioo.openmoa.stats

import kotlin.math.abs
import kotlin.math.hypot

/** Interior grid edges move together in units of a typical key; outer edges stay fixed. */
internal data class GridShift(val x: Int, val y: Int) {
    fun edge(value: Int, low: Int, high: Int, step: Int, percent: Int): Int =
        if (value == low || value == high) value else value + Math.round(step * percent / 100f)

    companion object {
        fun decode(value: String?): GridShift? {
            val parts = value?.split(',')?.mapNotNull(String::toIntOrNull) ?: return null
            return if (parts.size == 2 && parts.all { it in -12..12 }) GridShift(parts[0], parts[1]) else null
        }
    }
}

internal data class KeyBox(val l: Int, val t: Int, val r: Int, val b: Int) {
    val width get() = r-l
    val height get() = b-t
}

internal class GridCalibration(val boxes: Map<String, KeyBox>) {
    private val left = boxes.values.minOf { it.l }
    private val right = boxes.values.maxOf { it.r }
    private val top = boxes.values.minOf { it.t }
    private val bottom = boxes.values.maxOf { it.b }
    private val stepX = boxes.values.map { it.width }.sorted()[boxes.size/2]
    private val stepY = boxes.values.map { it.height }.sorted()[boxes.size/2]

    fun moved(box: KeyBox, shift: GridShift): KeyBox {
        fun x(v: Int) = shift.edge(v, left, right, stepX, shift.x)
        fun y(v: Int) = shift.edge(v, top, bottom, stepY, shift.y)
        return KeyBox(x(box.l), y(box.t), x(box.r), y(box.b))
    }

    private fun median(values: List<Float>): Float {
        val sorted = values.sorted()
        return (sorted[(sorted.size-1)/2] + sorted[sorted.size/2])/2
    }

    data class Assessment(val shift: GridShift?, val reason: String)
    fun recommend(points: List<KeyContact>): GridShift? = assess(points).shift

    fun assess(points: List<KeyContact>): Assessment {
        val usable = points.filter { !it.adjusted && it.key in boxes && it.x != null && it.y != null }
        val consonants = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ".toSet()
        val groups = usable.filter { it.key?.singleOrNull() in consonants &&
            (it.key == it.intended || (it.intended == null && it.retained)) }.groupBy { it.key!! }.filterValues { it.size >= 6 }
        val keys = groups.keys.map(boxes::getValue)
        if (keys.size < 4 || keys.distinctBy { it.t }.size < 2 || keys.distinctBy { it.l }.size < 2)
            return Assessment(null, "격자 판단에는 두 행·두 열에 걸쳐 키당 6회 이상인 자음이 4개 필요합니다. 현재 ${keys.size}개입니다.")
        fun fit(horizontal: Boolean): Int {
            val offsets = groups.map { (key, points) ->
                val box = boxes.getValue(key)
                median(points.filterIndexed { i, _ -> i % 3 != 2 }.map {
                    if (horizontal) (it.x!!-.5f) * box.width / stepX else (it.y!!-.5f) * box.height / stepY
                })
            }
            val center = median(offsets)
            if (abs(center) < .05f || offsets.count { it * center > 0 } < groups.size * .75) return 0
            return Math.round(100 * center).coerceIn(-12, 12)
        }
        val full = GridShift(fit(true), fit(false))
        if (full == GridShift(0,0)) return Assessment(null, "반복 입력한 자음 ${keys.size}개의 치우침이 작거나 방향이 서로 다릅니다.")
        fun distance(p: KeyContact, before: KeyBox, after: KeyBox): Float {
            val x = before.l + before.width * p.x!!
            val y = before.t + before.height * p.y!!
            return hypot((x-(after.l+after.r)/2f)/stepX, (y-(after.t+after.b)/2f)/stepY)
        }
        val protected = usable.filter { it.key == it.intended || it.retained }
        fun safe(shift: GridShift): Boolean {
            val next = boxes.mapValues { moved(it.value, shift) }
            if (next.values.any { it.width <= 0 || it.height <= 0 }) return false
            return protected.all { p ->
                val box = boxes.getValue(p.key!!)
                val target = next.getValue(p.key)
                val x = box.l + box.width * p.x!!
                val y = box.t + box.height * p.y!!
                x >= target.l && x < target.r && y >= target.t && y < target.b
            }
        }
        // Constrain the fitted motion to the observed safe strip before checking centering gain.
        fun shrink(candidate: GridShift): GridShift? {
            val extent = maxOf(abs(candidate.x), abs(candidate.y))
            return (extent downTo 1).map {
                GridShift(Math.round(candidate.x * it.toFloat()/extent), Math.round(candidate.y * it.toFloat()/extent))
            }.firstOrNull(::safe)
        }
        fun gains(candidate: GridShift, heldOut: Boolean) = groups.map { (key, points) ->
            val box = boxes.getValue(key)
            val next = moved(box, candidate)
            median(points.filterIndexed { i, _ -> (i % 3 == 2) == heldOut }.map {
                distance(it, box, box) - distance(it, box, next)
            })
        }
        val shift = listOf(full, GridShift(full.x,0), GridShift(0,full.y)).distinct()
            .mapNotNull(::shrink).distinct().maxByOrNull { median(gains(it, false)) }
            ?: return Assessment(null, "가로 ${full.x}% · 세로 ${full.y}% 치우침 후보를 줄여도 기존 정상 입력이 키 밖으로 나갑니다.")
        val improvements = gains(shift, true)
        if (median(improvements) < .025f || improvements.count { it > 0 } < groups.size * .75)
            return Assessment(null, "가로 ${full.x}% · 세로 ${full.y}% 이동 후보를 재검증했지만 키 중심까지의 거리가 충분히 줄지 않았습니다.")
        return Assessment(shift, "여러 키에서 같은 방향의 치우침이 반복됐습니다.")
    }

    data class PairFit(val rule: ContactBoundary, val checked: Int, val marginGain: Int)

    fun localFit(points: List<KeyContact>, adjacent: (ContactBoundary) -> Boolean): PairFit? {
        val usable = points.filter { !it.adjusted && it.x != null && it.y != null && it.key in boxes }
        val groups = usable.filter { (it.key == it.intended || (it.intended == null && it.retained)) &&
            it.key?.singleOrNull()?.let { key -> key in "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ" } == true
        }.groupBy { it.key!! }.filterValues { it.size >= 8 }
        var best: PairFit? = null
        for ((donor, donorHits) in groups) for ((target, targetHits) in groups) {
            if (donor == target) continue
            for (side in ContactBoundary.Side.entries) {
                val edge = ContactBoundary(donor, target, side, 1)
                if (!adjacent(edge)) continue
                val horizontal = side == ContactBoundary.Side.LEFT || side == ContactBoundary.Side.RIGHT
                val a = boxes.getValue(donor)
                val b = boxes.getValue(target)
                val ratio = if (horizontal) b.width.toFloat()/a.width else b.height.toFloat()/a.height
                // Positive is inside the donor. Express both clouds in donor-key units.
                val d = donorHits.map { edge.depth(it)!! }
                val t = targetHits.map { (edge.depth(it)!! - 1) * ratio }
                val splitD = d.size * 3 / 4
                val splitT = t.size * 3 / 4
                val donorOffset = median(d.take(splitD)) - .5f
                val targetOffset = median(t.take(splitT)) + ratio * .5f
                val n = minOf(splitD, splitT)
                val percent = Math.round(100 * (donorOffset + targetOffset) / 2 * n / (n+4)).coerceAtMost(15)
                val rule = (percent downTo 1).map { edge.copy(percent = it) }.firstOrNull { candidate ->
                    usable.none { (it.retained || it.key == it.intended) && candidate.covers(it) }
                } ?: continue
                val heldD = d.drop(splitD).sorted()
                val heldT = t.drop(splitT).map { -it }.sorted()
                val donorMargin = heldD[(heldD.size-1)/4]
                val targetMargin = heldT[(heldT.size-1)/4]
                val amount = rule.percent / 100f
                val gain = minOf(donorMargin-amount, targetMargin+amount) - minOf(donorMargin,targetMargin)
                if (gain < .025f) continue
                val evidence = PairFit(rule, heldD.size + heldT.size, Math.round(100 * gain))
                if (best == null || evidence.marginGain > best.marginGain) best = evidence
            }
        }
        return best
    }
}
