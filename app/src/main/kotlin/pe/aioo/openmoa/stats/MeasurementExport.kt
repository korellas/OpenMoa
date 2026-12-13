package pe.aioo.openmoa.stats

import org.json.JSONArray
import org.json.JSONObject
import pe.aioo.openmoa.config.AnglePreset
import pe.aioo.openmoa.config.keyAngles
import pe.aioo.openmoa.config.calibrationHand
import pe.aioo.openmoa.config.keyDistancePx
import pe.aioo.openmoa.config.keyReturnDistancePx
import pe.aioo.openmoa.config.keyboardPreferences
import pe.aioo.openmoa.view.KeyLayout

/** Keys use their physical labels. Editable key assignments may contain private snippets. */
internal class MeasurementExport(profile: String, hand: AnglePreset, board: KeyLayout) {
    private val layout = board.calibrationLayout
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
            val outward = board.context.keyDistancePx(profile, key.defaultLabel, hand)
            val returning = board.context.keyReturnDistancePx(profile, key.defaultLabel, hand, outward)
            val density = board.resources.displayMetrics.density
            settings.put(key.defaultLabel, JSONObject()
                .put("rectPx", JSONArray(listOf(key.left, key.top, key.right, key.bottom)))
                .put("clockwiseSectorEndsDeg", JSONArray(angles.directions.indices.map(angles::end)))
                .put("clockwiseSectorSplitsDeg", JSONArray(angles.directions.indices.map(angles::split)))
                .put("keyAngleOverride", prefs.contains("calibrated.$scope.${key.defaultLabel}"))
                .put("keyLengthOverride", prefs.contains("distance.$scope.${key.defaultLabel}"))
                .put("keyReturnLengthOverride", prefs.contains("returnDistance.$scope.${key.defaultLabel}"))
                .put("swipeThresholdDp", (outward / density).toDouble())
                .put("returnThresholdDp", (returning / density).toDouble()))
        }
        val statistics = InputStatistics(board.context)
        val histograms = JSONObject()
        val angles = JSONObject()
        val lengths = JSONObject()
        for (key in keys) {
            fun putBins(target: JSONObject, bins: LongArray) {
                if (bins.any { it > 0 }) target.put(key.defaultLabel, JSONArray(bins.toList()))
            }
            putBins(angles, statistics.gestureBins(board.touchMapScope, key.defaultLabel, true))
            putBins(lengths, statistics.gestureBins(board.touchMapScope, key.defaultLabel, false))
            val bins = statistics.touchBins(board.touchMapScope, key.defaultLabel)
            if (bins.any { it > 0 }) histograms.put(key.defaultLabel, JSONArray(bins.toList()))
        }
        val vowelRetries = JSONArray()
        for (key in keys.map { it.defaultLabel }) for ((vowel, replacement) in InputStatistics.retryPairs) {
            fun group(kind: String): JSONObject {
                fun n(field: String) = statistics.vowelEvidence(board.touchMapScope,key,vowel,kind,field)
                return JSONObject().put("count",n("count"))
                    .put("finalDirectionCountsClockwiseFromRight",JSONArray((0..7).map { n("finalDirection.$it") }))
                    .put("finalDistanceOverThresholdPermilleSum",n("thresholdPermilleSum"))
            }
            if (statistics.vowelEvidence(board.touchMapScope,key,vowel,"recognized") > 0)
                vowelRetries.put(JSONObject().put("key",key).put("recognizedVowel",vowel)
                    .put("replacementVowel",replacement)
                    .put("allRecognitions",group("recognized")).put("afterDeleteRetypes",group("retyped")))
        }
        val signals = JSONArray()
        for (edge in board.adaptive.edges) {
            val touches = statistics.signal(board.adaptiveScope,edge,"near")
            val retries = statistics.signal(board.adaptiveScope,edge,"retry")
            if (touches + retries > 0) signals.put(JSONObject().put("donor",edge.donor).put("neighbour",edge.target)
                .put("nearTouches",touches).put("deleteRetypes",retries))
        }
        val (shadowCompared, shadowDifferent) = statistics.angleComparison(scope)
        metadata = JSONObject().put("schemaVersion", 2).put("screenProfile", profile).put("measurementHand", hand.name)
            .put("activeHand", prefs.calibrationHand().name)
            .put("savedGridPercent", prefs.getString("touchGrid.$scope", null) ?: JSONObject.NULL)
            .put("savedBoundary", prefs.getString("touchBoundary.$scope", null) ?: JSONObject.NULL)
            .put("densityMapId",board.activeDensity?.id ?: JSONObject.NULL)
            .put("deleteEdgeVowelCells", JSONArray().apply {
                if (board.usingDeleteEdge) {
                    val mask = prefs.getInt(board.deleteEdgePref, 0)
                    for (cell in 0 until InputStatistics.TOUCH_GRID * InputStatistics.TOUCH_GRID)
                        if (DeleteEdgeTrial.contains(mask, cell)) put(cell)
                }
            })
            .put("ordinaryTouchGrid", JSONObject().put("scope", board.touchMapScope)
                .put("binsPerAxis", InputStatistics.TOUCH_GRID).put("rowMajorCountsByPhysicalKey", histograms))
            .put("ordinaryGestureBins", JSONObject().put("scope", board.touchMapScope)
                .put("firstAngleCountsByResolvedKey", angles).put("angleBinCentersStepDeg", 5)
                .put("peakDistanceCountsByResolvedKey", lengths).put("lengthBinWidthDp", 2).put("overflowFromDp", 128))
            .put("ordinarySimpleCodaTaps", JSONObject(statistics.codaCounts(board.touchMapScope)).put("scope", board.touchMapScope)
                .put("binsPerAxis", InputStatistics.TOUCH_GRID)
                .put("tapCellKey", "physicalKey/rowMajorBin/commonKey/outputCoda")
                .put("retypedCellKey", "original tapCellKey/retypedOutputCoda"))
            .put("ordinaryVowelRetries", JSONObject().put("scope",board.touchMapScope).put("byKey",vowelRetries))
            .put("ordinaryVowelComparison", JSONObject().put("compared", shadowCompared).put("different", shadowDifferent))
            .put("adaptiveLayout",board.layoutId).put("unlabeledEdgeCounts",signals)
            .put("codaEdges", JSONArray(board.codaBoundaries.map { it.encode() }))
            .put("visibleEdges", JSONArray(board.layers.visible.map { it.encode() }))
            .put("virtualEdges", JSONArray(board.virtualBoundaries.map { it.encode() }))
            .put("contactCoordinates", "fractions of key width/height from top left at touch-down")
            .put("currentPreviewSizePx", JSONArray(listOf(board.width, board.height)))
            .put("currentKeys", settings)
    }

    fun withSamples(records: SentenceMeasurements): JSONObject = metadata.put("deleteCount", records.deletes)
        .put("angleTrial", records.shadowEnds?.let { ends ->
            JSONObject().put("trainingStrokeCount", records.trainingCount)
                .put("candidateEndsDeg", JSONArray(ends.split(',').map(String::toDouble)))
                .put("baselineEndsAndSplitsDeg", JSONArray(records.shadowBaseline.orEmpty().split(',').mapNotNull(String::toDoubleOrNull)))
                .put("excludedKeys", JSONArray(records.excludedAngleKeys.toList()))
        } ?: JSONObject.NULL)
        .put("contacts", JSONArray().apply {
            for ((index, c) in records.contacts().map(layout::normalize).withIndex()) put(JSONObject().put("index", index).put("hitKey", c.key?.let(labels::get) ?: JSONObject.NULL)
                .put("x", c.x ?: JSONObject.NULL).put("y", c.y ?: JSONObject.NULL)
                .put("intendedKey", c.intended?.let(labels::get) ?: JSONObject.NULL)
                .put("densityMapId", c.densityMapId ?: JSONObject.NULL)
                .put("targetRole", c.role?.name ?: JSONObject.NULL).put("plainCodaTap", c.plainCodaTap)
                .put("targetX", c.targetX ?: JSONObject.NULL).put("targetY", c.targetY ?: JSONObject.NULL)
                .put("physicalTouch", c.physical?.let { p -> JSONObject().put("key", labels[p.key]).put("layout",p.layout)
                    .put("passage",p.prompt).put("x",p.x).put("y",p.y).put("boardX",p.boardX).put("boardY",p.boardY)
                    .put("rectPx",p.box?.let { JSONArray(listOf(it.l,it.t,it.r,it.b)) }) })
                .put("boundaryAdjusted", c.adjusted).put("confirmedRetained", c.retained))
        })
        .put("strokes", JSONArray().apply {
            for (s in records.read()) put(JSONObject().put("key", s.key).put("contactIndex", s.contactIndex ?: JSONObject.NULL).put("promptSyllable", s.target?.toString() ?: JSONObject.NULL)
                .put("shadowVowel", s.shadowVowel ?: JSONObject.NULL)
                .put("recognizedVowel", s.vowel ?: JSONObject.NULL).put("anglesClockwiseDeg", JSONArray(s.angles))
                .put("promptedDirection", s.promptedDirection?.name ?: JSONObject.NULL)
                .put("expectedDirections", JSONArray(s.segmentTargets().map { it?.name ?: JSONObject.NULL }))
                .put("peakDistanceDp", s.distance.toDouble()).put("retry", s.retried)
                .put("returnStroke", s.returnSample?.let { JSONObject().put("intended", it.intended)
                    .put("distanceDp", it.distanceDp.toDouble()) } ?: JSONObject.NULL)
                .put("appliedCoda", s.appliedCoda ?: JSONObject.NULL)
                .put("expectedCoda", s.expectedCoda ?: JSONObject.NULL)
                .put("expectedTap", s.expectedTap ?: JSONObject.NULL))
        })
}
