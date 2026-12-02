package pe.aioo.openmoa.stats

import org.json.JSONArray
import org.json.JSONObject
import pe.aioo.openmoa.config.AnglePreset
import pe.aioo.openmoa.config.keyAngles
import pe.aioo.openmoa.config.calibrationHand
import pe.aioo.openmoa.config.keyDistanceDp
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.view.KeyLayout

/** Keys use their physical labels. Editable key assignments may contain private snippets. */
internal class MeasurementExport(profile: String, hand: AnglePreset, board: KeyLayout) {
    private val labels: Map<String?, String>
    private val metadata: JSONObject
    init {
        val prefs = board.context.keyboardPreferences
        val scope = "$profile.$hand"
        val keys = board.keys.filter { it.visibility == android.view.View.VISIBLE }.toList()
        labels = keys.associate { it.contentDescription?.toString() to it.defaultLabel } +
            keys.associate { it.defaultLabel to it.defaultLabel }
        val settings = JSONObject()
        for (key in keys) {
            val angles = prefs.keyAngles(profile, key.defaultLabel, hand)
            settings.put(key.defaultLabel, JSONObject()
                .put("rectPx", JSONArray(listOf(key.left, key.top, key.right, key.bottom)))
                .put("clockwiseSectorEndsDeg", JSONArray(angles.directions.indices.map(angles::end)))
                .put("clockwiseSectorSplitsDeg", JSONArray(angles.directions.indices.map(angles::split)))
                .put("keyAngleOverride", prefs.contains("calibrated.$scope.${key.defaultLabel}"))
                .put("keyLengthOverride", prefs.contains("distance.$scope.${key.defaultLabel}"))
                .put("swipeThresholdDp", board.context.keyDistanceDp(profile, key.defaultLabel, hand).toDouble()))
        }
        val statistics = InputStatistics(board.context)
        val signals = JSONArray()
        for (edge in board.adaptive.edges) {
            val touches = statistics.signal(board.adaptiveScope,edge,"near")
            val retries = statistics.signal(board.adaptiveScope,edge,"retry")
            if (touches + retries > 0) signals.put(JSONObject().put("donor",edge.donor).put("neighbour",edge.target)
                .put("nearTouches",touches).put("deleteRetypes",retries))
        }
        metadata = JSONObject().put("schemaVersion", 2).put("screenProfile", profile).put("measurementHand", hand.name)
            .put("activeHand", prefs.calibrationHand().name)
            .put("savedGridPercent", prefs.getString("touchGrid.$scope", null) ?: JSONObject.NULL)
            .put("savedBoundary", prefs.getString("touchBoundary.$scope", null) ?: JSONObject.NULL)
            .put("adaptiveLayout",board.layoutId).put("unlabeledEdgeCounts",signals)
            .put("codaEdges", JSONArray(board.codaBoundaries.map { it.encode() }))
            .put("visibleEdges", JSONArray(board.layers.visible.map { it.encode() }))
            .put("virtualEdges", JSONArray(board.virtualBoundaries.map { it.encode() }))
            .put("contactCoordinates", "fractions of key width/height from top left at touch-down")
            .put("currentPreviewSizePx", JSONArray(listOf(board.width, board.height)))
            .put("currentKeys", settings)
    }

    fun withSamples(records: SentenceMeasurements): JSONObject = metadata.put("deleteCount", records.deletes)
        .put("contacts", JSONArray().apply {
            for ((index, c) in records.contacts().withIndex()) put(JSONObject().put("index", index).put("hitKey", c.key?.let(labels::get) ?: JSONObject.NULL)
                .put("x", c.x ?: JSONObject.NULL).put("y", c.y ?: JSONObject.NULL)
                .put("intendedKey", c.intended?.let(labels::get) ?: JSONObject.NULL)
                .put("targetRole", c.role?.name ?: JSONObject.NULL).put("plainCodaTap", c.plainCodaTap)
                .put("targetX", c.targetX ?: JSONObject.NULL).put("targetY", c.targetY ?: JSONObject.NULL)
                .put("physicalTouch", c.physical?.let { p -> JSONObject().put("key", labels[p.key]).put("layout",p.layout)
                    .put("passage",p.prompt).put("x",p.x).put("y",p.y).put("boardX",p.boardX).put("boardY",p.boardY)
                    .put("rectPx",p.box?.let { JSONArray(listOf(it.l,it.t,it.r,it.b)) }) })
                .put("boundaryAdjusted", c.adjusted).put("confirmedRetained", c.retained))
        })
        .put("strokes", JSONArray().apply {
            for (s in records.read()) put(JSONObject().put("key", s.key).put("contactIndex", s.contactIndex ?: JSONObject.NULL).put("promptSyllable", s.target?.toString() ?: JSONObject.NULL)
                .put("recognizedVowel", s.vowel ?: JSONObject.NULL).put("anglesClockwiseDeg", JSONArray(s.angles))
                .put("expectedDirections", JSONArray(s.segmentTargets().map { it?.name ?: JSONObject.NULL }))
                .put("peakDistanceDp", s.distance.toDouble()).put("retry", s.retried)
                .put("appliedCoda", s.appliedCoda ?: JSONObject.NULL)
                .put("expectedCoda", s.expectedCoda ?: JSONObject.NULL)
                .put("expectedTap", s.expectedTap ?: JSONObject.NULL))
        })
}
