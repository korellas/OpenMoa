package pe.aioo.openmoa.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.children
import pe.aioo.openmoa.config.*
import pe.aioo.openmoa.hangul.ContextBoundary
import pe.aioo.openmoa.stats.*
import pe.aioo.openmoa.R
import kotlin.math.roundToInt

class KeyLayout(context: Context, attrs: AttributeSet) : ConstraintLayout(context, attrs) {
    var practiceStroke: (String, Double?, String?, Float) -> Boolean = { _, _, _, _ -> false }
    internal var sentenceReceiver: () -> pe.aioo.openmoa.hangul.SentenceStrokeReceiver? = { null }
    internal var onSentenceDown: ((KeyLayout, Float, Float) -> Unit)? = null

    internal var targetTap: ((KeyLayout, Float, Float) -> Boolean)? = null
    internal var ordinaryStatistics: (() -> InputStatistics?)? = null
    internal var calibrationLayout = CalibrationLayout("", "")
        private set
    internal val layoutId get() = calibrationLayout.id
    internal var adaptive = AdaptiveTouch(emptyMap())
        private set
    internal var layers = AdaptiveTouch.Layers(emptyList(), emptyList())
        private set
    internal var virtualBoundaries = emptyList<ContactBoundary>()
        private set
    internal var acceptsSimpleCoda: () -> Boolean = { false }
    internal var contextWeights: ((String?) -> ContextBoundary.Weights?)? = null
    internal var contextAngle: ((String, String, String) -> Double)? = null
    internal var overlapping = false
        private set
    internal var codaBoundaries = emptyList<ContactBoundary>()
        private set

    internal var densityCells: Map<String, KeyCell> = emptyMap()
        private set
    internal var densityMap: DensityMap? = null
        private set
    internal val densityPref get() = "densityMap.v1.$adaptiveScope"
    private var encodedDensity: String? = null
    internal var canPreviewDensity = false
    internal var previewDensity: DensityMap? = null
    internal val ordinaryPref get() = "ordinaryMap.v1.$touchMapScope"
    internal var ordinaryMap: DensityMap? = null
        private set
    private var ordinaryEncoding: String? = null
    internal var previewOrdinary = false
    private val visibleCoordinates get() = if (previewDensity != null) previewOrdinary else ordinaryMap != null
    internal val activeDensity get() = previewDensity ?: ordinaryMap ?: densityMap
    internal val usingDensity get() = activeDensity != null
    private var densityKeys: Map<String, EditableKey> = emptyMap()
    private var physicalIndex: HitIndex? = null

    /** Pixel-to-band arrays preserve exact half-open key rectangles, including gaps. */
    private class HitIndex(keys: List<EditableKey>, width: Int, height: Int) {
        private fun bands(length: Int, ends: List<Int>): IntArray {
            val cuts = ends.map { it.coerceIn(0,length) }.distinct().sorted()
            val bands = IntArray(length)
            var start = 0
            for ((i, end) in cuts.withIndex()) {
                bands.fill(i,start,end)
                start = end
            }
            bands.fill(cuts.size,start,length)
            return bands
        }
        private val xs = bands(width, keys.flatMap { listOf(it.left,it.right) })
        private val ys = bands(height, keys.flatMap { listOf(it.top,it.bottom) })
        private val stride = xs.last()+1
        private val slots = arrayOfNulls<EditableKey>(stride*(ys.last()+1))
        init {
            for (key in keys.asReversed()) {
                val l = key.left.coerceAtLeast(0)
                val t = key.top.coerceAtLeast(0)
                val r = key.right.coerceAtMost(width)
                val b = key.bottom.coerceAtMost(height)
                if (l >= r || t >= b) continue
                for (row in ys[t]..ys[b-1]) slots.fill(key,row*stride+xs[l], row*stride+xs[r-1]+1)
            }
        }
        fun at(x: Float,y: Float): EditableKey? {
            if (!(x >= 0 && y >= 0 && x < xs.size && y < ys.size)) return null
            return slots[ys[y.toInt()]*stride+xs[x.toInt()]]
        }
    }

    internal fun codaCandidate(key: String, x: Float, y: Float): String? {
        if (codaBoundaries.isEmpty() || !acceptsSimpleCoda()) return null
        val point = physical(x, y, "") ?: return null
        if (point.key != key) return null
        return adaptive.codaTarget(point, codaBoundaries)
    }

    internal val adaptiveScope get() = "$profile.$inputHand.$layoutId"
    internal val touchMapScope get() = "$adaptiveScope.$visibleLayout"
    private var visibleLayout = 0
    private var virtualStream = false
    private val owners = mutableMapOf<Int, EditableKey>()
    private val pressedAt = mutableMapOf<Int, Long>()
    private var correctionFlashUntil = 0L
    private var correctionKey: EditableKey? = null
    private val correctionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xffed3434.toInt() }

    internal fun showBoundaryFeedback(target: EditableKey, x: Float, y: Float) {
        if (!context.keyboardPreferences.getBoolean(DEBUG_BOUNDARY_FEEDBACK, false)) return
        val visible = keys.firstOrNull { it.visibility == VISIBLE &&
            x >= it.left && x < it.right && y >= it.top && y < it.bottom }
        if (visible != null && visible !== target) {
            correctionKey = target
            correctionFlashUntil = SystemClock.uptimeMillis() + 320L
            invalidate()
        } else if (correctionKey != null) {
            correctionKey = null
            invalidate()
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val key = correctionKey ?: return
        val remaining = correctionFlashUntil - SystemClock.uptimeMillis()
        if (remaining > 0L) {
            val inset = key.width * .12f
            val radius = key.height * .06f
            canvas.drawRoundRect(key.left + inset, key.bottom - key.height * .22f,
                key.right - inset, key.bottom - key.height * .08f, radius, radius, correctionPaint)
            postInvalidateDelayed(remaining)
        } else correctionKey = null
    }

    internal fun physical(x: Float, y: Float, prompt: String): PhysicalTouch? {
        val label = adaptive.hit(x,y) ?: return null
        val box = adaptive.boxes.getValue(label)
        return PhysicalTouch(label, (x-box.l)/box.width, (y-box.t)/box.height, layoutId, prompt, x, y, box)
    }

    private var deleteKey: EditableKey? = null
    private var vowelKey: EditableKey? = null
    internal val supportsDeleteCheck get() = deleteKey != null && vowelKey != null
    internal val deleteEdgePref get() = "deleteEdge.v1.$touchMapScope.${(ordinaryMap ?: densityMap)?.id ?: "base"}"
    private var deleteMask = 0
    internal val usingDeleteEdge get() = deleteMask != 0 && previewDensity == null && supportsDeleteCheck

    internal fun deleteEdgeCell(x: Float, y: Float): Int {
        val key = vowelKey ?: return -1
        return DeleteEdgeTrial.cell((x-key.left)/key.width, (y-key.top)/key.height)
    }

    internal fun resolvedKey(x: Float, y: Float): EditableKey? {
        val original = baseKey(x,y)
        if (usingDeleteEdge && original === vowelKey && DeleteEdgeTrial.contains(deleteMask, deleteEdgeCell(x,y)))
            return deleteKey
        return original
    }

    private fun baseKey(x: Float, y: Float): EditableKey? {
        if (usingDensity) {
            val hit = physicalIndex?.at(x,y) ?: return null
            if (visibleCoordinates) {
                val target = activeDensity?.keyAt(hit.defaultLabel, (x-hit.left)/hit.width, (y-hit.top)/hit.height)
                return densityKeys[target] ?: hit
            }
            val rect = adaptive.boxes[hit.defaultLabel] ?: return hit
            val target = activeDensity?.keyAt(hit.defaultLabel,(x-rect.l)/rect.width,(y-rect.t)/rect.height)
            return densityKeys[target] ?: hit
        }
        val visible = keys.firstOrNull { it.visibility == VISIBLE && x >= it.left && x < it.right && y >= it.top && y < it.bottom } ?: return null
        if (virtualBoundaries.isEmpty()) return visible
        val p = physical(x,y,"") ?: return visible
        if (visible.defaultLabel != p.key) return visible
        val rule = virtualBoundaries.asSequence()
            .filter { it.donor == p.key && adaptive.depth(it,p.x,p.y) < it.percent / 100f }
            .minByOrNull { adaptive.depth(it,p.x,p.y) } ?: return visible
        return keys.first { it.defaultLabel == rule.target }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) overlapping = false
        if (action == MotionEvent.ACTION_POINTER_DOWN) overlapping = true
        val i = event.actionIndex
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            keyboardFrame?.rhythmBar?.fight?.release(event.getPointerId(i))
        }
        if (action == MotionEvent.ACTION_DOWN) {
            virtualStream = onSentenceDown != null && (usingDensity || usingDeleteEdge || virtualBoundaries.isNotEmpty())
            owners.clear()
            pressedAt.clear()
        }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            val x = event.getX(i)
            val y = event.getY(i)
            if (virtualStream && resolvedKey(x,y) in owners.values) return true
            if (sentenceReceiver() != null) onSentenceDown?.invoke(this, x, y)
            else ordinaryStatistics?.invoke()?.let { stats ->
                physical(x,y,"")?.let { p ->
                    val near = adaptive.edges.asSequence().filter { it.donor == p.key }.minByOrNull { adaptive.depth(it,p.x,p.y) }
                    if (near != null && adaptive.depth(near,p.x,p.y) <= .18f) stats.near(adaptiveScope,near)
                }
            }
        }
        if (!virtualStream) return super.dispatchTouchEvent(event)
        // Keep the actual DOWN coordinate, including its offset beyond the receiving key.
        // Each pointer owns its key until release, even if its swipe crosses other keys.
        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val target = resolvedKey(event.getX(i),event.getY(i))
                if (target != null && target !in owners.values) {
                    showBoundaryFeedback(target, event.getX(i), event.getY(i))
                    val id = event.getPointerId(i)
                    owners[id] = target
                    pressedAt[id] = event.eventTime
                    forward(event, i, MotionEvent.ACTION_DOWN)
                }
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL -> for (j in 0 until event.pointerCount) forward(event,j,action)
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                forward(event,i,MotionEvent.ACTION_UP)
                owners.remove(event.getPointerId(i))
                pressedAt.remove(event.getPointerId(i))
            }
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            owners.clear()
            pressedAt.clear()
            virtualStream = false
        }
        return true
    }

    private fun forward(event: MotionEvent, i: Int, action: Int) {
        val id = event.getPointerId(i)
        val target = owners[id] ?: return
        val properties = MotionEvent.PointerProperties().also { event.getPointerProperties(i,it) }
        val coords = MotionEvent.PointerCoords()
        val offsetX = event.getRawX(i) - event.getX(i)
        val offsetY = event.getRawY(i) - event.getY(i)
        fun sample(h: Int) {
            if (h < event.historySize) event.getHistoricalPointerCoords(i,h,coords) else event.getPointerCoords(i,coords)
            coords.x += offsetX
            coords.y += offsetY
        }
        val first = if (action == MotionEvent.ACTION_MOVE) 0 else event.historySize
        fun time(h: Int) = if (h < event.historySize) event.getHistoricalEventTime(h) else event.eventTime
        sample(first)
        val one = MotionEvent.obtain(pressedAt.getValue(id), time(first), action, 1, arrayOf(properties), arrayOf(coords),
            event.metaState, event.buttonState, event.xPrecision, event.yPrecision, event.deviceId, event.edgeFlags, event.source, event.flags)
        try {
            for (h in first+1..event.historySize) {
                sample(h)
                one.addBatch(time(h), arrayOf(coords), event.metaState)
            }
            one.offsetLocation(-offsetX-target.left, -offsetY-target.top)
            target.dispatchTouchEvent(one)
        } finally { one.recycle() }
    }

    internal var measurementHand: () -> AnglePreset? = { null }
    internal val inputHand get() = measurementHand() ?: context.keyboardPreferences.calibrationHand()
    internal var boundaryAdjusted = false
        private set

    private fun pair(rule: ContactBoundary): Pair<EditableKey, EditableKey>? {
        if (tag != "ko") return null
        val a = keys.firstOrNull { it.defaultLabel == rule.donor } ?: return null
        val b = keys.firstOrNull { it.defaultLabel == rule.target } ?: return null
        if (a.width <= 0 || a.height <= 0 || b.width <= 0 || b.height <= 0) return null
        val shared = when (rule.side) {
            ContactBoundary.Side.LEFT -> a.left == b.right && a.top == b.top && a.bottom == b.bottom
            ContactBoundary.Side.RIGHT -> a.right == b.left && a.top == b.top && a.bottom == b.bottom
            ContactBoundary.Side.TOP -> a.top == b.bottom && a.left == b.left && a.right == b.right
            ContactBoundary.Side.BOTTOM -> a.bottom == b.top && a.left == b.left && a.right == b.right
        }
        return if (shared) a to b else null
    }

    internal fun supports(rule: ContactBoundary) = pair(rule) != null

    private fun box(key: EditableKey) = KeyBox(key.left, key.top, key.right, key.bottom)
    private fun gridKeys() = keys.filter { it.visibility == VISIBLE && it.width > 0 && it.height > 0 }.toList()
    private fun grid(group: List<EditableKey>) = GridCalibration(group.associate {
        (it.contentDescription?.toString() ?: it.defaultLabel) to box(it)
    } + group.associate { it.defaultLabel to box(it) })

    internal fun gridGeometry() = grid(gridKeys())

    private fun applyGrid(shift: GridShift): Boolean {
        val group = gridKeys()
        val geometry = grid(group)
        val next = group.map { geometry.moved(box(it), shift) }
        if (next.any { it.width <= 0 || it.height <= 0 }) return false
        for ((key, rect) in group.zip(next)) {
            key.measure(MeasureSpec.makeMeasureSpec(rect.width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(rect.height, MeasureSpec.EXACTLY))
            key.layout(rect.l, rect.t, rect.r, rect.b)
        }
        return true
    }

    internal val isSymbolBoard get() = tag == "symbols"
    internal val geometryLanguage get() = if (isSymbolBoard) "en" else tag.toString()
    internal var referenceWidth: Int? = null
    var profile = context.keyboardProfile
    val keys get() = children.filterIsInstance<EditableKey>()

    override fun onFinishInflate() {
        super.onFinishInflate()
        keys.forEach { it.configure(this) }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (width == 0 || height == 0) return
        val prefs = context.keyboardPreferences
        val language = geometryLanguage
        val position = prefs.boardPosition(profile, language)
        val density = resources.displayMetrics.density
        val span = context.boardSpanPx(width, profile, language, position, height = height)
        val margin = prefs.boardMarginPx(width, span, profile, language)
        val origin = when (position) {
            BoardPosition.LEFT -> margin
            BoardPosition.RIGHT -> width - span - margin
            else -> (width - span) / 2
        }
        // On rotation, the extra distance between the two hands belongs in the gap.
        val reference = if (profile == "wide" && position == BoardPosition.SPLIT)
            minOf(width, referenceWidth ?: width) else width
        val baseSpan = if (reference == width) span else context.boardSpanPx(reference, profile, language, position, height = height)
        val baseGap = baseSpan * prefs.splitGap(profile, language, position) / 100
        val wideSplit = profile == "wide" && position == BoardPosition.SPLIT
        val splitKorean = wideSplit && language == "ko"
        val gap = if (wideSplit) {
            // Reserve the English split handle on the short side so rotation keeps key widths stable.
            val gapReference = if (splitKorean) span else baseSpan
            val minGap = minOf(gapReference / 3, (48 * density).roundToInt())
            val maxKeysWidth = if (splitKorean) (height * 1.62f).roundToInt()
                else (height * 2.25f * prefs.splitEnglishWidth / 100).roundToInt()
            span - minOf(baseSpan - baseGap, maxKeysWidth, gapReference - minGap)
        } else span - baseSpan + baseGap
        val half = (span - gap) / 2
        val extraSpace = findViewById<EditableKey>(R.id.splitSpaceKey)
        val splitEnglish = language == "en" && position == BoardPosition.SPLIT
        extraSpace?.visibility = if (splitEnglish) VISIBLE else INVISIBLE
        val original = context.originalBoardProportions
        val quarterGrid = splitEnglish && (wideSplit || !original)
        val slash = findViewById<EditableKey>(R.id.slashKey)
        slash?.visibility = if (quarterGrid && !original && !slash.hasAssignment) INVISIBLE else VISIBLE
        val rows = keys.filter { it != extraSpace && it.visibility == VISIBLE }.groupBy { it.top }.toSortedMap().values
        // Redistribute row heights when a key needs extra room. Shorter keys may move inside their row.
        fun rowWeight(key: EditableKey) = if (original && !wideSplit) key.height.toFloat() else 1f
        val heights = rows.map { row -> row.maxOf { rowWeight(it) * it.dimension(KeyDimension.HEIGHT) / 100f } }
        val total = heights.sum().coerceAtLeast(1f)
        val rowOffsets = rows.map { row ->
            val offsets = row.map { it.dimension(KeyDimension.Y) }
            (offsets.max().coerceAtLeast(0) + offsets.min().coerceAtMost(0)) * density
        }
        var top = 0
        var used = 0f
        for ((index, members) in rows.withIndex()) {
            used += heights[index]
            val nominal = height * used / total
            val bottom = if (index == heights.lastIndex) height else {
                val limit = minOf(heights[index], heights[index + 1]) * height / total * .25f
                (nominal + ((rowOffsets[index] + rowOffsets[index + 1]) / 2).coerceIn(-limit, limit)).roundToInt()
            }
            val row = members.sortedBy { it.left }
            val splitSpaceRow = splitEnglish && row.any { it.id == R.id.spaceKey } && extraSpace != null
            val halves = if (splitSpaceRow) {
                val spaceIndex = row.indexOfFirst { it.id == R.id.spaceKey }
                listOf(row.take(spaceIndex + 1), listOf(extraSpace!!) + row.drop(spaceIndex + 1))
            } else if (quarterGrid) {
                val firstRight = listOf(R.id.sixKey, R.id.yKey, R.id.hKey, R.id.bKey)[index]
                val cut = row.indexOfFirst { it.id == firstRight }
                listOf(row.take(cut), row.drop(cut))
            } else if (splitKorean) {
                val cut = (row.size + 1) / 2
                listOf(row.take(cut), row.drop(cut))
            } else if (position == BoardPosition.SPLIT)
                row.partition { it.left + it.width / 2 <= width / 2 }.toList().filter { it.isNotEmpty() }
            else listOf(row)
            // The staggered QWERTY rows extend half a key toward the hinge on each side.
            val stagger = if (!quarterGrid && splitEnglish && (row.first().id == R.id.aKey || row.first().geometryId == R.id.shiftKey || splitSpaceRow))
                minOf(baseGap / 3, half / 10) else 0
            for ((side, group) in halves.withIndex()) {
                val split = halves.size == 2
                val unit = (span - gap) / 45f
                val startUnit = when (index) {
                    0, 1 -> if (side == 0) 2 else 1
                    2 -> if (side == 0) 3 else 2
                    else -> 0
                }
                val endUnit = when (index) {
                    0, 1 -> if (side == 0) 22 else 21
                    2 -> if (side == 0) 23 else 18
                    3 -> if (side == 0) 21 else 22
                    else -> if (side == 0) 23 else 22
                }
                val halfOrigin = if (side == 0) origin else origin + (23 * unit).roundToInt() + gap
                val koreanCut = origin + ((span - gap) * 4f / 7).roundToInt()
                val left = if (splitKorean) (if (side == 0) origin else koreanCut + gap)
                    else if (quarterGrid) halfOrigin + (startUnit * unit).roundToInt() else if (split && side == 1) origin + half + gap - stagger
                    else origin + span * row.first().left / width
                val right = if (splitKorean) (if (side == 0) koreanCut else origin + span)
                    else if (quarterGrid) halfOrigin + (endUnit * unit).roundToInt() else if (split && side == 0) origin + half + stagger
                    else origin + span * row.last().right / width
                val weights = group.map { key ->
                    val nominalWidth = if (splitKorean && !row.any { it.id == R.id.spaceKey }) 1
                    else if (!quarterGrid) key.width else when (key.geometryId) {
                        R.id.shiftKey -> 5
                        R.id.backspaceKey -> 9
                        R.id.languageKey -> 6
                        R.id.hanjaNumberPunctuationKey, R.id.commaQuestionDotExclamationKey -> 5
                        R.id.spaceKey -> if (slash?.visibility == VISIBLE) 8 else 12
                        R.id.splitSpaceKey -> 10
                        R.id.enterKey -> 7
                        else -> 4
                    }
                    nominalWidth * key.dimension(KeyDimension.WIDTH) / 100f
                }
                val sum = weights.sum().coerceAtLeast(1f)
                val backspaceGap = if (quarterGrid && index == 3 && side == 1) unit.roundToInt() else 0
                val available = right - left - backspaceGap
                val minWidth = minOf((16 * density).roundToInt(), available / (2 * group.size))
                var x = left
                var weight = 0f
                group.forEachIndexed { i, key ->
                    if (backspaceGap > 0 && key.id == R.id.backspaceKey) x += backspaceGap
                    weight += weights[i]
                    val end = if (i == group.lastIndex) right else {
                        val shift = (key.dimension(KeyDimension.X) + group[i+1].dimension(KeyDimension.X)) * density / 2
                        (left + available * weight / sum + shift).roundToInt()
                            .coerceIn(x + minWidth, right - minWidth * (group.lastIndex - i))
                    }
                    val h = (rowWeight(key) * (key.dimension(KeyDimension.HEIGHT) / 100f) * (bottom - top) / heights[index].coerceAtLeast(1f))
                        .roundToInt().coerceIn(0, bottom - top)
                    val y = (top + (bottom - top - h) / 2 + density * key.dimension(KeyDimension.Y))
                        .roundToInt().coerceIn(top, bottom - h)
                    val keyEnd = if (key.id == R.id.spaceKey && profile == "wide" && tag == "en" && !splitEnglish && keyboardFrame != null)
                        end - minOf((48 * density).roundToInt(), (end - x) / 2) else end
                    key.measure(MeasureSpec.makeMeasureSpec(keyEnd - x, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
                    key.layout(x, y, keyEnd, y + h)
                    x = end
                }
            }
            top = bottom
        }
        if (tag != "ko") return
        val scope = "$profile.$inputHand"
        val gridApplied = GridShift.decode(prefs.getString("touchGrid.$scope", null))?.let(::applyGrid) == true
        val group = gridKeys().filter { it.assignmentLabel("tap") == null }
        adaptive = AdaptiveTouch(group.associate { it.defaultLabel to box(it) })
        val saved = if (gridApplied) null else ContactBoundary.read(prefs,scope)?.takeIf { rule ->
            rule.donor in adaptive.boxes && rule.target in adaptive.boxes && supports(rule)
        }
        // Use manual layout parameters so the scaled settings preview shares the IME profile.
        val signature = buildList {
            if (profile == "wide") add(prefs.getInt("heightDp.$profile", DEFAULT_WIDE_HEIGHT_DP))
            else if (!original || prefs.contains("heightDp.$profile")) add(prefs.getInt("heightDp.$profile", 280))
            add(position.ordinal); add(context.boardWidth(profile,language,position,width,height)); add(prefs.boardMargin(profile,language))
            add(prefs.splitGap(profile,language)); add(resources.configuration.orientation)
            add(prefs.getString("touchGrid.$scope",null).hashCode()); add(prefs.getString("touchBoundary.$scope",null).hashCode())
            // Old normalized samples used the visibly resized rectangles.
            if (saved != null) add("virtualBoundary".hashCode())
        }
        calibrationLayout = CalibrationLayout.from(signature, group.map { key ->
            resources.getResourceEntryName(key.id) to KeyDimension.entries.filter { it != KeyDimension.FONT }.map(key::dimension)
        })
        val restore = canPreviewDensity || parent is pe.aioo.openmoa.view.keyboardview.OpenMoaView
        if (restore) calibrationLayout.restore(context, scope)
        val cells = buildMap {
            for ((rowIndex, row) in rows.withIndex()) {
                for ((column,key) in row.sortedBy { it.left }.withIndex()) {
                    if (key in group && key.defaultLabel.length == 1 && key.defaultLabel[0] in DensityMap.LETTERS)
                        put(key.defaultLabel, KeyCell(column,rowIndex))
                }
            }
        }
        val firstColumn = cells.values.minOfOrNull { it.column } ?: 0
        densityCells = cells.mapValues { (_,c) -> c.copy(column = c.column-firstColumn) }
        // An expired pre-1.17 trial must stay off after upgrading.
        val previousExpiry = "$densityPref.until"
        if (restore && prefs.contains(previousExpiry)) {
            val migration = prefs.edit()
            if (prefs.getLong(previousExpiry, 0L) <= System.currentTimeMillis()) migration.remove(densityPref)
            migration.remove(previousExpiry).apply()
        }
        val encoded = prefs.getString(densityPref, null)
        if (encoded != encodedDensity || densityMap?.let { it.cells != densityCells } == true) {
            densityMap = encoded?.let { DensityMap.decode(densityCells,it,adaptive.boxes.keys) }
            encodedDensity = encoded
        }
        val enabled = prefs.getBoolean("adaptiveEnabled.$scope",true)
        val selected = if (enabled)
            prefs.getStringSet("adaptiveRules.$adaptiveScope",emptySet()).orEmpty() else emptySet()
        val rules = if (saved == null) selected else {
            val sameSeam = adaptive.edges.filter { (it.donor == saved.donor && it.target == saved.target) ||
                (it.donor == saved.target && it.target == saved.donor) }
            selected - sameSeam.map { it.encode() }.toSet()
        }
        layers = adaptive.layers(rules)
        visibleLayout = layers.visible.map { it.encode() }.toSet().hashCode()
        virtualBoundaries = listOfNotNull(saved) + layers.virtual
        val adjusted = group.associateWith { box(it) }.toMutableMap()
        for (edge in layers.visible) {
            val (donor,target) = pair(edge) ?: continue
            val dx = (donor.width * edge.percent / 100f).roundToInt()
            val dy = (donor.height * edge.percent / 100f).roundToInt()
            val a = adjusted.getValue(donor)
            val bBox = adjusted.getValue(target)
            when (edge.side) {
                ContactBoundary.Side.TOP -> {
                    adjusted[donor] = a.copy(t = a.t + dy)
                    adjusted[target] = bBox.copy(b = bBox.b + dy)
                }
                ContactBoundary.Side.BOTTOM -> {
                    adjusted[donor] = a.copy(b = a.b - dy)
                    adjusted[target] = bBox.copy(t = bBox.t - dy)
                }
                ContactBoundary.Side.LEFT -> {
                    adjusted[donor] = a.copy(l = a.l + dx)
                    adjusted[target] = bBox.copy(r = bBox.r + dx)
                }
                ContactBoundary.Side.RIGHT -> {
                    adjusted[donor] = a.copy(r = a.r - dx)
                    adjusted[target] = bBox.copy(l = bBox.l - dx)
                }
            }
        }
        for ((key, rect) in adjusted) if (rect != box(key)) {
            key.measure(MeasureSpec.makeMeasureSpec(rect.width,MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(rect.height,MeasureSpec.EXACTLY))
            key.layout(rect.l,rect.t,rect.r,rect.b)
        }
        val ordinary = prefs.getString(ordinaryPref, null)
        if (ordinary != ordinaryEncoding || ordinaryMap?.cells?.let { it != densityCells } == true) {
            ordinaryMap = ordinary?.let { DensityMap.decode(densityCells, it, adaptive.boxes.keys) }
            ordinaryEncoding = ordinary
        }
        val backspace = group.firstOrNull { it.id == R.id.backspaceKey && !it.hasAssignment }
        val vowel = group.firstOrNull { it.id == R.id.iKey && !it.hasAssignment }
        val adjacent = backspace != null && vowel != null && backspace.bottom == vowel.top &&
            backspace.left == vowel.left && backspace.right == vowel.right
        deleteKey = backspace.takeIf { adjacent }
        vowelKey = vowel.takeIf { adjacent }
        deleteMask = if (adjacent) prefs.getInt(deleteEdgePref, 0) else 0
        val commonRules = if (usingDensity) layers.visible else layers.visible + virtualBoundaries
        val codaRules = if (prefs.codaEnabled(scope)) prefs.getStringSet("codaRules.$adaptiveScope", emptySet()).orEmpty()
            .mapNotNull(ContactBoundary::decode) else emptyList()
        codaBoundaries = codaRules.filter { rule ->
            supports(rule) && rule.target in pe.aioo.openmoa.hangul.simpleCodas &&
                adaptive.edges.any { it.copy(percent = rule.percent) == rule } &&
                commonRules.none { (it.donor == rule.donor && it.target == rule.target && it.percent >= rule.percent) ||
                    (it.donor == rule.target && it.target == rule.donor) } &&
                codaRules.none { it.donor == rule.target && it.target == rule.donor }
        }
        if (usingDensity || canPreviewDensity) {
            densityKeys = group.associateBy { it.defaultLabel }
            physicalIndex = HitIndex(gridKeys(),width,height)
        } else {
            densityKeys = emptyMap()
            physicalIndex = null
        }
        boundaryAdjusted = usingDensity || usingDeleteEdge || gridApplied || layers.visible.isNotEmpty() || virtualBoundaries.isNotEmpty()
    }
}
