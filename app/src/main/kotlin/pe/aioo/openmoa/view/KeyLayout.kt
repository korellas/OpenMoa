package pe.aioo.openmoa.view

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.children
import pe.aioo.openmoa.config.*
import pe.aioo.openmoa.stats.*
import pe.aioo.openmoa.R
import kotlin.math.roundToInt

class KeyLayout(context: Context, attrs: AttributeSet) : ConstraintLayout(context, attrs) {
    var practiceStroke: (String, Double?, String?, Float) -> Boolean = { _, _, _, _ -> false }
    internal var sentenceReceiver: () -> pe.aioo.openmoa.hangul.SentenceReceiver? = { null }
    internal var onSentenceDown: ((KeyLayout, Float, Float) -> Unit)? = null

    internal var ordinaryEdge: ((String, ContactBoundary) -> Unit)? = null
    internal var layoutId = ""
        private set
    internal var adaptive = AdaptiveTouch(emptyMap())
        private set
    internal var layers = AdaptiveTouch.Layers(emptyList(), emptyList())
        private set
    internal var virtualBoundaries = emptyList<ContactBoundary>()
        private set
    internal var acceptsSimpleCoda: () -> Boolean = { false }
    internal var codaBoundaries = emptyList<ContactBoundary>()
        private set

    internal fun codaCandidate(key: String, x: Float, y: Float): String? {
        if (codaBoundaries.isEmpty() || !acceptsSimpleCoda()) return null
        val point = physical(x, y, "") ?: return null
        if (point.key != key) return null
        return codaBoundaries.asSequence().filter {
            it.donor == key && adaptive.depth(it, point.x, point.y) < it.percent / 100f
        }.minByOrNull { adaptive.depth(it, point.x, point.y) }?.target
    }

    internal val adaptiveScope get() = "$profile.$inputHand.$layoutId"
    private var virtualStream = false
    private val owners = mutableMapOf<Int, EditableKey>()
    private val pressedAt = mutableMapOf<Int, Long>()

    internal fun physical(x: Float, y: Float, prompt: String): PhysicalTouch? {
        val label = adaptive.hit(x,y) ?: return null
        val box = adaptive.boxes.getValue(label)
        return PhysicalTouch(label, (x-box.l)/box.width, (y-box.t)/box.height, layoutId, prompt, x, y, box)
    }

    internal fun resolvedKey(x: Float, y: Float): EditableKey? {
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
        val i = event.actionIndex
        if (action == MotionEvent.ACTION_DOWN) {
            virtualStream = onSentenceDown != null && virtualBoundaries.isNotEmpty()
            owners.clear()
            pressedAt.clear()
        }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            val x = event.getX(i)
            val y = event.getY(i)
            if (virtualStream && resolvedKey(x,y) in owners.values) return true
            if (sentenceReceiver() != null) onSentenceDown?.invoke(this, x, y)
            else ordinaryEdge?.let { record ->
                physical(x,y,"")?.let { p ->
                    val near = adaptive.edges.filter { it.donor == p.key }.minByOrNull { adaptive.depth(it,p.x,p.y) }
                    if (near != null && adaptive.depth(near,p.x,p.y) <= .18f) record(adaptiveScope,near)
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
        val language = tag.toString()
        val position = prefs.boardPosition(profile, language)
        val density = resources.displayMetrics.density
        val span = width * prefs.boardWidth(profile, language, position) / 100
        val margin = minOf(width - span, width * prefs.boardMargin(profile, language) / 100)
        val origin = when (position) {
            BoardPosition.LEFT -> margin
            BoardPosition.RIGHT -> width - span - margin
            else -> (width - span) / 2
        }
        val gap = span * prefs.splitGap(profile, language) / 100
        val half = (span - gap) / 2
        val extraSpace = findViewById<EditableKey>(R.id.splitSpaceKey)
        val splitEnglish = language == "en" && position == BoardPosition.SPLIT
        extraSpace?.visibility = if (splitEnglish) VISIBLE else INVISIBLE
        val rows = keys.filter { it != extraSpace }.groupBy { it.top }.toSortedMap().values
        // Redistribute row heights when a key needs extra room. Shorter keys may move inside their row.
        val heights = rows.map { row -> row.maxOf { it.height * it.dimension(KeyDimension.HEIGHT) / 100f } }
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
            } else if (position == BoardPosition.SPLIT)
                row.partition { it.left + it.width / 2 <= width / 2 }.toList().filter { it.isNotEmpty() }
            else listOf(row)
            // The staggered QWERTY rows extend half a key toward the hinge on each side.
            val stagger = if (splitEnglish && (row.first().id == R.id.aKey || row.first().id == R.id.shiftKey || splitSpaceRow))
                minOf(gap / 3, half / 10) else 0
            for ((side, group) in halves.withIndex()) {
                val split = halves.size == 2
                val left = if (split && side == 1) origin + half + gap - stagger
                    else origin + span * row.first().left / width
                val right = if (split && side == 0) origin + half + stagger
                    else origin + span * row.last().right / width
                val weights = group.map { it.width * it.dimension(KeyDimension.WIDTH) / 100f }
                val sum = weights.sum().coerceAtLeast(1f)
                val available = right - left
                val minWidth = minOf((16 * density).roundToInt(), available / (2 * group.size))
                var x = left
                var weight = 0f
                group.forEachIndexed { i, key ->
                    weight += weights[i]
                    val end = if (i == group.lastIndex) right else {
                        val shift = (key.dimension(KeyDimension.X) + group[i+1].dimension(KeyDimension.X)) * density / 2
                        (left + available * weight / sum + shift).roundToInt()
                            .coerceIn(x + minWidth, right - minWidth * (group.lastIndex - i))
                    }
                    val h = (key.height * (key.dimension(KeyDimension.HEIGHT) / 100f) * (bottom - top) / heights[index].coerceAtLeast(1f))
                        .roundToInt().coerceIn(0, bottom - top)
                    val y = (top + (bottom - top - h) / 2 + density * key.dimension(KeyDimension.Y))
                        .roundToInt().coerceIn(top, bottom - h)
                    key.measure(MeasureSpec.makeMeasureSpec(end - x, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
                    key.layout(x, y, end, y + h)
                    x = end
                }
            }
            top = bottom
        }
        val scope = "$profile.$inputHand"
        if (tag != "ko") return
        val gridApplied = GridShift.decode(prefs.getString("touchGrid.$scope", null))?.let(::applyGrid) == true
        val group = gridKeys().filter { it.assignmentLabel("tap") == null }
        adaptive = AdaptiveTouch(group.associate { it.defaultLabel to box(it) })
        val saved = if (gridApplied) null else ContactBoundary.read(prefs,scope)?.takeIf { rule ->
            rule.donor in adaptive.boxes && rule.target in adaptive.boxes && supports(rule)
        }
        // Use manual layout parameters so the scaled settings preview shares the IME profile.
        val signature = buildList {
            add(position.ordinal); add(prefs.boardWidth(profile,language,position)); add(prefs.boardMargin(profile,language))
            add(prefs.splitGap(profile,language)); add(resources.configuration.orientation)
            add(prefs.getString("touchGrid.$scope",null).hashCode()); add(prefs.getString("touchBoundary.$scope",null).hashCode())
            // Old normalized samples used the visibly resized rectangles.
            if (saved != null) add("virtualBoundary".hashCode())
            group.forEach { key ->
                add(key.id)
                for (d in KeyDimension.entries) if (d != KeyDimension.FONT) add(key.dimension(d))
            }
        }
        layoutId = signature.hashCode().toUInt().toString(16)
        val enabled = prefs.getBoolean("adaptiveEnabled.$scope",true)
        val selected = if (enabled)
            prefs.getStringSet("adaptiveRules.$adaptiveScope",emptySet()).orEmpty() else emptySet()
        val rules = if (saved == null) selected else {
            val sameSeam = adaptive.edges.filter { (it.donor == saved.donor && it.target == saved.target) ||
                (it.donor == saved.target && it.target == saved.donor) }
            selected - sameSeam.map { it.encode() }.toSet()
        }
        layers = adaptive.layers(rules)
        virtualBoundaries = listOfNotNull(saved) + layers.virtual
        val commonRules = layers.visible + virtualBoundaries
        val codaRules = if (enabled) prefs.getStringSet("codaRules.$adaptiveScope", emptySet()).orEmpty()
            .mapNotNull(ContactBoundary::decode) else emptyList()
        codaBoundaries = codaRules.filter { rule ->
            supports(rule) && rule.target in pe.aioo.openmoa.hangul.simpleCodas &&
                adaptive.edges.any { it.copy(percent = rule.percent) == rule } &&
                commonRules.none { (it.donor == rule.donor && it.target == rule.target && it.percent >= rule.percent) ||
                    (it.donor == rule.target && it.target == rule.donor) } &&
                codaRules.none { it.donor == rule.target && it.target == rule.donor }
        }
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
        boundaryAdjusted = gridApplied || layers.visible.isNotEmpty() || virtualBoundaries.isNotEmpty()
    }
}
