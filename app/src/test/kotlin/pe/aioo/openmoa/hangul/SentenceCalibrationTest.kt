package pe.aioo.openmoa.hangul

import org.junit.Assert.*
import org.junit.Test
import pe.aioo.openmoa.stats.ContactBoundary
import pe.aioo.openmoa.stats.KeyContact

class SentenceCalibrationTest {
    @Test fun promptedDiagonalKeepsItsLabelAndStaysOutOfNaturalValidation() {
        val direction = SwipeDirection.UP_LEFT
        val mistaken = SentenceStroke('기',"ㄱ","ㅣ",listOf(315.0),37f,promptedDirection=direction)
        assertEquals(listOf(direction), mistaken.segmentTargets())
        val model = SentenceCalibration(listOf(mistaken))
        assertEquals(listOf(315.0), model.anglesFor(direction))
        assertTrue(model.anglesFor(SwipeDirection.UP_RIGHT).isEmpty())
        val samples = List(8) { mistaken.copy(angles=listOf(225.0)) } +
            List(8) { mistaken.copy(target='거',angles=listOf(180.0),promptedDirection=SwipeDirection.LEFT) }
        val fit = SentenceCalibration(samples).fit(SwipeAngles())
        assertNotNull(fit)
        assertEquals(0, fit!!.checked)
    }

    @Test fun lengthFollowsExpectedTextEvenWhenRecognizerMisses() {
        fun sample(tap: Boolean?, distance: Float) = SentenceStroke(null,"ㄱ",null, emptyList(),distance,expectedTap=tap)
        val samples = List(8) { sample(true, 3f) } + List(8) { sample(false, 17f) } + sample(null, 60f)
        assertEquals(10, SentenceCalibration(samples).length())
        assertNull(SentenceCalibration(samples + sample(true, 12f)).length())
        assertEquals("ㄱ", SentenceStroke.pendingCoda("작은", "자", 1, 1))
        assertNull(SentenceStroke.pendingCoda("작은", "작", 1, 1))
    }

    @Test fun sentenceFitCanMoveAnObservedBoundaryWithoutAllEightDirections() {
        val samples = List(8) {
            listOf(SentenceStroke('가',"ㄱ","ㅏ",listOf(24.0),24f), SentenceStroke('그',"ㄱ","ㅡ",listOf(55.0),30f),
                SentenceStroke('가',"ㄱ","ㅏ",listOf(24.0),24f), SentenceStroke(if(it%2==0) '가' else '그',"ㄱ","ㅏ",
                    listOf(if(it%2==0) 24.0 else 55.0),21f))
        }.flatten()
        val fit = SentenceCalibration(samples).fit(SwipeAngles())!!
        assertTrue(fit.after > fit.before)
        assertEquals(SwipeDirection.RIGHT, fit.angles.classify(24.0).first)
        assertEquals(SwipeAngles().end(4), fit.angles.end(4), .001)
    }

    @Test fun repeatedPhraseStillValidatesBothSidesOfTheAngleBoundary() {
        val rows = List(8) {
            listOf(24.0,55.0,24.0,55.0).map { a ->
                SentenceStroke(if (a < 30) '가' else '그',"ㄱ",null,listOf(a),20f)
            }
        }.flatten()
        assertTrue(SentenceCalibration(rows).fit(SwipeAngles())!!.recommend)
    }

    @Test fun touchRecommendationRequiresSeparableHeldOutTouchesOfBothKeys() {
        val miss = KeyContact("ㄴ",.5f,.03f,"ㅈ",.5f,1.03f)
        val hit = KeyContact("ㄴ",.5f,.4f,"ㄴ",.5f,.4f)
        val data = List(4) { miss } + List(8) { hit }
        assertEquals(ContactBoundary.Side.TOP, ContactBoundary.recommend(data) { true }!!.rule.side)
        assertNull(ContactBoundary.recommend(data + hit.copy(y=.02f)) { true })
        assertNull(ContactBoundary.recommend(data) { false })
        assertNull(ContactBoundary.recommend(data.map { it.copy(adjusted=true) }) { true })
    }
}
