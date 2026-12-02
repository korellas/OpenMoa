package pe.aioo.openmoa.hangul

import org.junit.Assert.*
import org.junit.Test

class SwipeCalibrationTest {
    @Test fun learnsFromIntendedDirectionsEvenWhenCurrentClassifierIsWrong() {
        val session = SwipeCalibration()
        repeat(SwipeCalibration.ROUNDS * 8) {
            val intended = session.target.ordinal * 45.0
            session.record(intended + 26.0)
        }
        val candidate = session.recommendation()!!
        assertEquals(0, session.checkScore(SwipeAngles()))
        assertEquals(16, session.checkScore(candidate))
        assertEquals(48.5, candidate.end(0), .001)
        assertFalse(session.record(0.0))
        assertTrue(SwipeCalibration(session.samples.toDoubleArray()).complete)
    }

    @Test fun distanceRecommendationSeparatesTapsAndSwipesAcrossResumedRounds() {
        val samples = listOf(0f, 18f, 4f, 20f).let { it + it + it + it }
        assertEquals(9, separatingDistance(9f, 10f))
        assertNull(separatingDistance(9.5f, 10f))
        assertNull(LengthCalibration(samples.dropLast(1)).recommendation())
        val threshold = LengthCalibration(samples).recommendation()!!
        assertTrue(threshold in 5..18)
        assertNull(LengthCalibration(samples.dropLast(1) + 3f).recommendation())
        assertEquals("쁘", syllable("ㅃ", "ㅡL"))
        assertEquals("끼", syllable("ㄲ", "ㅣR"))
    }

    @Test fun checksAreIndependentAndWraparoundSpreadIsSmall() {
        val session = SwipeCalibration()
        repeat(8 * SwipeCalibration.ROUNDS) { i ->
            val delta = if (i / 8 >= SwipeCalibration.TRAIN) 26 else if (i / 8 % 2 == 0) -2 else 2
            session.record(session.target.ordinal * 45.0 + delta)
        }
        assertEquals(22.5, session.recommendation()!!.end(0), .001)
        assertEquals(0, session.checkScore(session.recommendation()!!))
        val dist = session.distribution(SwipeDirection.RIGHT)!!
        assertTrue(dist.mean in 5.0..8.0)
        assertTrue(dist.deviation in 9.0..14.0)
    }

    @Test fun incompleteOrIndistinguishableDirectionsDoNotProduceBoundaries() {
        val session = SwipeCalibration()
        assertNull(session.recommendation())
        repeat(64) { session.record(10.0) }
        assertNull(session.recommendation())
    }

    @Test fun exercisesCoverEveryNonBasicVowelAndTheirShownPathsCompose() {
        assertEquals("ㅐㅑㅒㅔㅕㅖㅘㅙㅚㅛㅝㅞㅟㅠㅢ".toSet(), vowelExercises.map { it.vowel.single() }.toSet())
        for (exercise in vowelExercises) {
            val processor = MoeumGestureProcessor(0f, 0f, SwipeAngles.twoHand(), 16f)
            var x = 0f
            var y = 0f
            for (arrow in exercise.route.split(" ")) {
                val direction = SwipeDirection.values().single { it.arrow == arrow }
                val radians = Math.toRadians(direction.ordinal * 45.0)
                x += kotlin.math.round(40 * kotlin.math.cos(radians)).toFloat()
                y += kotlin.math.round(40 * kotlin.math.sin(radians)).toFloat()
                processor.update(x, y)
            }
            assertEquals(exercise.route, exercise.vowel, processor.vowel)
            val syllable = HangulAssembler().apply { appendJamo(exercise.key); appendJamo(exercise.vowel) }
            assertEquals(exercise.syllable, syllable.getUnresolved())
        }
    }

    @Test fun compoundReleaseCannotTrainAndValidateDifferentLegs() {
        val directions = SwipeDirection.values()
        val singles = directions.drop(1).associateWith { it.ordinal * 45.0 }
        val full = directions.associateWith { it.ordinal * 45.0 }
        val fit = List(SwipeCalibration.TRAIN) { singles } + List(SwipeCalibration.TRAIN) { full }
        assertNull(SwipeCalibration.balancedStrokes(fit))
        val heldOut = full.mapValues { it.value + 30 }
        val session = SwipeCalibration.balancedStrokes(fit + listOf(heldOut, heldOut))!!
        assertEquals(0, session.checkScore(session.recommendation()!!))
    }

    @Test fun mixedPassagesOnlyNeedHangulAndSpacesAndCoverModernInitialsAndVowels() {
        val text = pe.aioo.openmoa.PracticeActivity.passages.joinToString(" ")
        assertTrue(text.all { it == ' ' || it in '가'..'힣' })
        val syllables = text.filterNot { it == ' ' }.map { it.code - '가'.code }
        assertEquals((0 until 19).toSet(), syllables.map { it / 588 }.toSet())
        assertEquals((0 until 21).toSet(), syllables.map { it / 28 % 21 }.toSet())
    }
}
