package pe.aioo.openmoa.hangul

import org.junit.Assert.*
import org.junit.Test

class MoeumGestureProcessorTest {
    @Test fun reversalUsesItsOwnDistanceOnlyAfterAnOutgoingLeg() {
        val gesture = MoeumGestureProcessor(0f, 0f, SwipeAngles.twoHand(), 16f, 24f)
        gesture.update(0f, -17f)
        gesture.update(17f, -17f)
        gesture.update(40f, -17f)
        gesture.update(16f, -17f)
        assertEquals("ㅘ", gesture.vowel)
        gesture.update(15f, -17f)
        assertEquals("ㅙ", gesture.vowel)

        val shortReturn = MoeumGestureProcessor(0f, 0f, SwipeAngles.twoHand(), 20f, 10f)
        shortReturn.update(11f, 0f)
        assertNull(shortReturn.vowel)
        shortReturn.update(30f, 0f)
        shortReturn.update(19f, 0f)
        assertEquals("ㅐ", shortReturn.vowel)
    }

    private fun stroke(vararg points: Pair<Int, Int>): MoeumGestureProcessor {
        val processor = MoeumGestureProcessor(0f, 0f, SwipeAngles.twoHand(), 16f)
        points.forEach { (x, y) -> processor.update(x.toFloat(), y.toFloat()) }
        return processor
    }

    @Test fun straightTravelMovesThePivotWithoutWaitingForAnotherFullStroke() {
        assertNull(stroke(0 to -16).vowel)
        assertEquals("ㅗ", stroke(0 to -17, 0 to -29, 16 to -29).vowel)
        assertEquals("ㅘ", stroke(0 to -17, 0 to -29, 18 to -29).vowel)
    }

    @Test fun upwardTiltSelectsDifferentFollowupsForTheSameFirstVowel() {
        assertEquals("ㅚ", stroke(-7 to -40, -30 to -7).vowel)
        assertEquals("ㅗ", stroke(7 to -40, -16 to -7).vowel)
    }

    @Test fun aShallowFirstTurnIsReclassifiedFromTouchDown() {
        val result = stroke(1 to -20, 21 to -40)
        assertEquals(1, result.steps)
        assertEquals("ㅣ", stroke(1 to -20, 51 to -70).vowel)
    }

    @Test fun waAcceptsOnlyItsOwnContinuationSectors() {
        assertEquals("ㅙ", stroke(0 to -30, 30 to -30, 25 to 0).vowel)
        assertEquals("ㅙ", stroke(0 to -30, 30 to -30, 0 to -30).vowel)
        assertEquals("ㅘ", stroke(0 to -30, 30 to -30, 0 to -55).vowel)
    }
}
