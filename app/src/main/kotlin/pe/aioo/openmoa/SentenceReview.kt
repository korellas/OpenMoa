package pe.aioo.openmoa

import android.content.Context
import pe.aioo.openmoa.config.*
import pe.aioo.openmoa.hangul.SentenceCalibration
import pe.aioo.openmoa.hangul.SentenceStroke
import pe.aioo.openmoa.stats.ContactBoundary
import pe.aioo.openmoa.stats.KeyContact
import pe.aioo.openmoa.stats.SentenceMeasurements
import pe.aioo.openmoa.stats.TouchRole
import pe.aioo.openmoa.view.ContactBoard
import kotlin.math.abs
import kotlin.math.roundToInt

internal class SentenceReview(context: Context, val profile: String, val hand: AnglePreset,
                              val data: List<SentenceStroke>, rawContacts: List<KeyContact>) {
    companion object { const val CONSONANTS = "ㅃㅉㄸㄲㅆㅂㅈㄷㄱㅅㅁㄴㅇㄹㅎㅋㅌㅊㅍ" }
    val prefs = context.keyboardPreferences
    val scope = "$profile.$hand"
    val angleKey = "calibrated.$scope.*"
    val lengthKey = "distance.$scope.*"
    val returnLengthKey = "returnDistance.$scope.*"
    val touchKey = "touchBoundary.$scope"
    val board = ContactBoard(context, profile, hand, rawContacts)
    val contacts = board.contacts
    val analysis = SentenceCalibration(data,
        useAngle = { !prefs.contains("calibrated.$scope.$it") },
        useLength = { !prefs.contains("distance.$scope.$it") },
        useReturn = { !prefs.contains("returnDistance.$scope.$it") })
    val current = prefs.keyAngles(profile, "*", hand)
    val trial = SentenceMeasurements(context.getSharedPreferences("practice_samples", 0), scope)
    val baseline = current.sectorEdges().joinToString(",")
    val excluded = CONSONANTS.map(Char::toString).filter { prefs.contains("calibrated.$scope.$it") }.toSet()
    private val sameTrial = trial.shadowEnds != null && trial.shadowBaseline == baseline &&
        trial.trainingCount in 0..data.size && trial.excludedAngleKeys == excluded
    private val previousFit = if (sameTrial)
        SentenceCalibration(data.take(trial.trainingCount), useAngle = { it !in excluded }).fit(current) else null
    val frozen = previousFit?.recommend == true && previousFit.angles.encodedEnds() == trial.shadowEnds
    val trainingCount = if (frozen) trial.trainingCount else data.size
    val angleFit = if (frozen) previousFit else if (data.isEmpty()) null else analysis.fit(current)
    val angle = angleFit?.angles?.takeIf { proposed -> current.directions.indices.any { abs(current.end(it) - proposed.end(it)) > .000001 } }
    val currentLength = context.keyDistanceDp(profile, "*", hand).roundToInt()
    val length = analysis.length()
    val savedBoundary = ContactBoundary.read(prefs, scope)
    val automatic = board.board.layers
    val hasAutomatic = board.board.usingDensity || automatic.visible.isNotEmpty() || automatic.virtual.isNotEmpty() || board.board.codaBoundaries.isNotEmpty()
    val commonContacts = contacts.filter { it.role == null || it.role == TouchRole.ONSET }
    val recovered = if (!hasAutomatic && savedBoundary == null && !prefs.contains("touchGrid.$scope")) ContactBoundary.recommend(commonContacts, board.board::supports) else null
    val gridKey = "touchGrid.$scope"
    val savedGrid = pe.aioo.openmoa.stats.GridShift.decode(prefs.getString(gridKey, null))
    val geometry = board.board.gridGeometry()
    val fitting get() = commonContacts.isNotEmpty() && !hasAutomatic && savedGrid == null && savedBoundary == null && recovered == null
    val gridAssessment = if (fitting) geometry.assess(commonContacts) else null
    val grid = gridAssessment?.shift
    val local = if (fitting && grid == null) geometry.localFit(commonContacts, board.board::supports) else null
    val boundary = recovered?.rule ?: local?.rule
    val active = hand == prefs.calibrationHand()
    val proposedLength = length?.takeIf { it != currentLength }
    val currentReturn = (context.keyReturnDistancePx(profile, "*", hand, context.keyDistancePx(profile, "*", hand)) /
        context.resources.displayMetrics.density).roundToInt()
    val proposedReturn = analysis.returnLength()?.takeIf { !prefs.contains(returnLengthKey) || it != currentReturn }
    val known = contacts.count { it.intended != null }
    val missed = contacts.count { it.intended != null && it.intended != it.key }
    val keyAngles = CONSONANTS.toList().filter { prefs.contains("calibrated.$scope.$it") }
    val keyLengths = CONSONANTS.toList().filter { prefs.contains("distance.$scope.$it") }
    val keyReturnLengths = CONSONANTS.filter { prefs.contains("returnDistance.$scope.$it") }
    val hasTouch = savedBoundary != null || savedGrid != null || hasAutomatic || board.board.usingDeleteEdge
    val paired = data.drop(trainingCount).filter { it.shadowVowel != null && it.sameKey && it.expectedTap == false }
    val recoveredVowels = paired.count { !it.matches && it.shadowVowel == it.intendedVowel }
    val lostVowels = paired.count { it.matches && it.shadowVowel != it.intendedVowel }
    val recommendAngle get() = angle != null && angleFit?.recommend == true && lostVowels == 0
    val recommendationCount get() = listOf(recommendAngle, proposedLength != null, proposedReturn != null, boundary != null || grid != null).count { it }
    val hasSavedLength = prefs.contains(manualLengthKey(profile, hand)) || prefs.contains(lengthKey) ||
        keyLengths.isNotEmpty() || keyReturnLengths.isNotEmpty() || prefs.contains(returnLengthKey) || prefs.contains("gestureDistance")
    val applied = board.board.boundaryAdjusted || board.board.usingDeleteEdge || board.board.codaBoundaries.isNotEmpty() ||
        (active && prefs.anglePreset() == AnglePreset.CUSTOM) || keyAngles.isNotEmpty() || prefs.contains(angleKey) ||
        prefs.contains(manualAngleKey(profile, hand)) || (prefs.lengthEnabled(scope) && hasSavedLength)
}
