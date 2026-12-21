package pe.aioo.openmoa.view.keytouchlistener

import android.annotation.SuppressLint
import android.content.Context
import pe.aioo.openmoa.view.EditableKey
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import com.google.android.material.color.MaterialColors
import pe.aioo.openmoa.R
import pe.aioo.openmoa.config.keyboardHaptics
import pe.aioo.openmoa.config.firstVowelHaptic
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.config.keyboardProfile
import pe.aioo.openmoa.config.keyDistancePx
import pe.aioo.openmoa.config.keyReturnDistancePx
import pe.aioo.openmoa.config.keyAngles
import pe.aioo.openmoa.hangul.SwipeAngles
import pe.aioo.openmoa.stats.SentenceMeasurements
import pe.aioo.openmoa.hangul.SwipeDirection
import pe.aioo.openmoa.stats.KeyStroke
import pe.aioo.openmoa.stats.ContextCorrection
import pe.aioo.openmoa.hangul.HangulAssembler
import android.view.MotionEvent
import android.view.View
import pe.aioo.openmoa.view.keyboardFrame
import pe.aioo.openmoa.view.sendKeyMessage
import pe.aioo.openmoa.hangul.MoeumGestureProcessor
import pe.aioo.openmoa.hangul.SentenceGestureTrace
import pe.aioo.openmoa.view.message.StringKeyMessage
import kotlin.math.*

class JaumKeyTouchListener(
    context: Context,
    private val key: String,
    private val collectStatistics: () -> Boolean,
) : BaseKeyTouchListener(context) {

    private var gesture: MoeumGestureProcessor? = null
    private var sentenceTrace: SentenceGestureTrace? = null

    private val samples by lazy { context.getSharedPreferences("practice_samples", Context.MODE_PRIVATE) }
    private var cachedBaseline: String? = null
    private var baselineEdges = doubleArrayOf()
    private var cachedEnds: String? = null
    private var candidateAngles: SwipeAngles? = null
    private var shadow: MoeumGestureProcessor? = null
    private var shadowScope = ""

    private var tracking = false
    private var edge: String? = null
    private var boundary: String? = null
    private val path = mutableListOf<SwipeDirection>()
    private var sentenceAngles: MutableList<Double>? = null
    private var firstAngle: Double? = null
    private val prefs = context.keyboardPreferences
    private var angles = prefs.keyAngles(context.keyboardProfile, key)
    private var threshold = 0f
    private var returnThreshold = 0f

    private var trace: SwipeTrail? = null
    private var startX = 0f
    private var startY = 0f

    private fun traceMove(view: View, event: MotionEvent) {
        if (view.keyboardFrame?.keyPreview?.isShowingFor(view) != true) return
        val board = view.parent as? View ?: return
        val trail = trace ?: SwipeTrail(board).also {
            trace = it
            it.add(view.left + startX, view.top + startY, event.downTime)
        }
        for (i in 0 until event.historySize) {
            trail.add(view.left + event.getHistoricalX(i), view.top + event.getHistoricalY(i), event.getHistoricalEventTime(i))
        }
        trail.add(view.left + event.x, view.top + event.y, event.eventTime)
        trail.animate()
    }

    private fun preview(anchor: View, vowel: String) {
        if (!prefs.getBoolean("gesturePreview", true)) return
        val preview = anchor.keyboardFrame?.keyPreview ?: return
        val syllable = HangulAssembler().apply { appendJamo(key); appendJamo(vowel) }.getUnresolved() ?: return
        preview.show(anchor, syllable)
    }

    private fun shadowGesture(scope: String, down: MotionEvent): MoeumGestureProcessor? {
        if (prefs.contains("calibrated.$scope.$key")) return null
        val trial = SentenceMeasurements(samples, scope)
        val ends = trial.shadowEnds ?: return null
        val baseline = trial.shadowBaseline ?: return null
        if (baseline != cachedBaseline) {
            baselineEdges = baseline.split(',').map(String::toDouble).toDoubleArray()
            cachedBaseline = baseline
        }
        if (angles.directions.indices.any { angles.end(it) != baselineEdges[2 * it] || angles.split(it) != baselineEdges[2 * it + 1] }) return null
        if (ends != cachedEnds) {
            candidateAngles = SwipeAngles.fromEnds(ends.split(',').map(String::toDouble).toDoubleArray())
            cachedEnds = ends
        }
        val candidate = candidateAngles ?: return null
        if (candidate.directions.indices.all { candidate.end(it) == angles.end(it) && candidate.split(it) == angles.split(it) }) return null
        return MoeumGestureProcessor(down.x, down.y, candidate, threshold, returnThreshold)
    }

    private fun track(currentX: Float, currentY: Float): Boolean {
        val processor = gesture ?: return false
        sentenceTrace?.add(currentX, currentY)
        shadow?.update(currentX, currentY)
        val degree = processor.update(currentX, currentY) ?: return false
        if (processor.steps == 1) {
            firstAngle = degree
            sentenceAngles?.clear()
            path.clear()
            boundary = null
        }
        sentenceAngles?.add(degree)
        if (tracking) {
            val (direction, nearby) = angles.classify(degree)
            if (path.size < 32 && path.lastOrNull() != direction) path.add(direction)
            if (nearby != null) boundary = listOf(direction, nearby).sortedBy { it.ordinal }
                .joinToString(" / ") { it.arrow }
        }
        return true
    }

    private fun trackEvent(view: View, event: MotionEvent) {
        val hadVowel = gesture?.vowel != null
        var changed = false
        for (i in 0 until event.historySize) {
            if (track(event.getHistoricalX(i), event.getHistoricalY(i))) changed = true
        }
        if (track(event.x, event.y)) changed = true
        if (changed) gesture?.let { current ->
            val vowel = (view as EditableKey).adjustedVowel(current) ?: current.vowel ?: return@let
            if (!hadVowel && prefs.keyboardHaptics && prefs.firstVowelHaptic) {
                view.performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK)
            }
            preview(view, vowel)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(view: View, motionEvent: MotionEvent): Boolean {
        when (motionEvent.action) {
            MotionEvent.ACTION_DOWN -> {
                startX = motionEvent.x
                startY = motionEvent.y
                val hand = (view as EditableKey).inputHand
                angles = prefs.keyAngles(view.boardProfile, key, hand)
                threshold = view.context.keyDistancePx(view.boardProfile, key, hand)
                returnThreshold = view.context.keyReturnDistancePx(view.boardProfile, key, hand, threshold)
                gesture = MoeumGestureProcessor(motionEvent.x, motionEvent.y, angles, threshold, returnThreshold,
                    checkAngles = view.checkAngles)
                tracking = collectStatistics()
                sentenceAngles = if ((view as EditableKey).sentenceReceiver != null) mutableListOf() else null
                sentenceTrace = sentenceAngles?.let { SentenceGestureTrace(startX, startY, angles, threshold, returnThreshold,
                    view.resources.displayMetrics.density) }
                shadowScope = "${view.boardProfile}.$hand"
                shadow = if (tracking || sentenceAngles != null) shadowGesture(shadowScope, motionEvent) else null
                firstAngle = null
                path.clear()
                boundary = null
                if (tracking) {
                    val x = motionEvent.x / view.width
                    val y = motionEvent.y / view.height
                    edge = listOf("왼쪽" to x, "오른쪽" to 1-x, "위" to y, "아래" to 1-y)
                        .minByOrNull { it.second }?.takeIf { it.second <= .18f }?.first
                }
            }
            MotionEvent.ACTION_MOVE -> {
                trackEvent(view, motionEvent)
                traceMove(view, motionEvent)
            }
            MotionEvent.ACTION_CANCEL -> {
                sentenceTrace = null
                sentenceAngles = null
                view.keyboardFrame?.keyPreview?.cancel(view)
                trace?.stop()
                trace = null
                gesture = null
                shadow = null
            }
            MotionEvent.ACTION_UP -> {
                trackEvent(view, motionEvent)
                view.keyboardFrame?.keyPreview?.release(view)
                trace = null
                val completed = gesture
                val vowel = completed?.vowel
                val longest = completed?.longest ?: 0f
                gesture = null
                val editable = view as EditableKey
                val plainTap = vowel == null && longest <= threshold
                val codaCandidate = if (plainTap) editable.codaCandidate() else null
                val prediction = shadow?.vowel.orEmpty()
                val compared = shadow != null && (vowel != null || prediction.isNotEmpty())
                shadow = null
                sentenceAngles?.let { editable.sentenceReceiver?.invoke(key, it, vowel, editable.reachDp, codaCandidate, prediction.takeIf { compared }, sentenceTrace) }
                sentenceAngles = null
                sentenceTrace = null
                if (editable.practiceStroke(key, firstAngle, vowel))
                    return super.onTouch(view, motionEvent)
                val reach = editable.reachDp * view.resources.displayMetrics.density
                val predicted = if (codaCandidate == null && ((plainTap && reach < threshold * .75f) ||
                        (vowel != null && reach >= threshold * 1.15f))) editable.contextCandidate(vowel) else null
                val adjusted = completed?.let(editable::adjustedVowel)
                val correction = when {
                    predicted != null -> ContextCorrection.CONSONANT
                    adjusted == null -> null
                    completed.steps == 1 -> ContextCorrection.FIRST_SWIPE
                    else -> ContextCorrection.RETURN
                }
                val stroke = if (correction == null && tracking && collectStatistics()) {
                    KeyStroke(key, editable.boardProfile, edge, boundary, path.toList(),
                        path.isEmpty() && longest >= threshold * .75f, view.left + view.width / 2,
                        view.top + view.height / 2, view.width, view.height, motionEvent.eventTime, editable.layoutScope, vowel,
                        shadowScope.takeIf { compared }, prediction != vowel.orEmpty(),
                        editable.distributionScope, firstAngle, editable.reachDp,
                        completed?.lastAcceptedAngle, completed?.lastDistanceOverThreshold, plainTap,
                        if (plainTap) editable.tapCell() else null)
                } else null
                // Keep the original consonant for a tap that a later standalone vowel turns into an onset.
                val onset = if (vowel != null) predicted ?: key else key
                // Mark the word immediately, but count the gesture only on its last message.
                view.sendKeyMessage(StringKeyMessage(onset, stroke,
                    codaCandidate = codaCandidate ?: predicted?.takeIf { plainTap },
                    corrected = editable.redirectedDown || correction != null,
                    correction = if (vowel == null) correction else null))
                if (vowel != null) {
                    val swipe = if (view.keyboardFrame?.rhythmBar?.fight != null)
                        firstAngle?.let { angles.classify(it).first } else null
                    view.sendKeyMessage(StringKeyMessage(adjusted ?: vowel, gestureContinuation = true,
                        swipe = swipe, correction = correction))
                }
            }
        }
        return super.onTouch(view, motionEvent)
    }

}

private class SwipeTrail(private val board: View) : Drawable(), Runnable {
    private data class Point(val x: Float, val y: Float, val time: Long)
    private val points = ArrayDeque<Point>()
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MaterialColors.getColor(board.context, R.attr.enterSurface, 0xffe8763a.toInt())
        strokeWidth = 2.5f * board.resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }
    private var visibleOnBoard = false

    fun add(x: Float, y: Float, time: Long) {
        points.addLast(Point(x, y, time))
    }

    fun animate() {
        if (!visibleOnBoard) {
            setBounds(0, 0, board.width, board.height)
            board.overlay.add(this)
            visibleOnBoard = true
            run()
        } else invalidateSelf()
    }

    override fun run() {
        val cutoff = SystemClock.uptimeMillis() - LIFETIME_MS
        while (points.size > 1 && points[1].time <= cutoff) points.removeFirst()
        if (!board.isAttachedToWindow || points.isEmpty() || points.last().time <= cutoff) {
            stop()
            return
        }
        invalidateSelf()
        board.postOnAnimation(this)
    }

    override fun draw(canvas: Canvas) {
        val cutoff = SystemClock.uptimeMillis() - LIFETIME_MS
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            if (b.time <= cutoff) continue
            val clipped = ((cutoff - a.time).toFloat() / (b.time - a.time).coerceAtLeast(1)).coerceIn(0f, 1f)
            val freshness = ((b.time - cutoff).toFloat() / LIFETIME_MS).coerceIn(0f, 1f)
            pen.alpha = (100 * freshness * freshness).roundToInt()
            canvas.drawLine(a.x + (b.x - a.x) * clipped, a.y + (b.y - a.y) * clipped, b.x, b.y, pen)
        }
    }

    fun stop() {
        board.removeCallbacks(this)
        board.overlay.remove(this)
        points.clear()
        visibleOnBoard = false
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        private const val LIFETIME_MS = 220L
    }
}
