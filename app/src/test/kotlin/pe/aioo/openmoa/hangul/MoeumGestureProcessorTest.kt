package pe.aioo.openmoa.hangul

import org.junit.Assert.*
import org.junit.Test

class MoeumGestureProcessorTest {
    @Test fun onlyTheCurrentLegCanSuggestAnAdjacentVowel() {
        val angles = SwipeAngles.twoHand()
        val gesture = MoeumGestureProcessor(0f, 0f, angles, 16f, checkAngles = true)
        gesture.update(100f, 40f)
        assertEquals("ㅏ", gesture.vowel)
        assertEquals("ㅡ", gesture.alternative?.vowel)
        gesture.update(50f, 40f)
        assertEquals("ㅐ", gesture.vowel)
        assertNull(gesture.alternative)
        gesture.update(100f, 40f)
        assertEquals("ㅑ", gesture.vowel)
        assertNull(gesture.alternative)

        val custom = SwipeAngles(10)
        val tilted = MoeumGestureProcessor(0f, 0f, custom, 16f, checkAngles = true)
        tilted.update(100f, 40f)
        assertNull(tilted.alternative)
        tilted.update(200f, 125f)
        assertEquals("ㅡ", tilted.alternative?.vowel)
    }

    @Test fun returnNeedsItsFullDistanceAndTwoValidDirections() {
        val gesture = MoeumGestureProcessor(0f, 0f, SwipeAngles.twoHand(), 16f, 32f, checkAngles = true)
        gesture.update(70f, -100f)
        gesture.update(50f, -81f)
        assertEquals("ㅣ", gesture.vowel)
        assertNull(gesture.alternative)
        gesture.update(-30f, -2f)
        assertEquals("ㅐ", gesture.vowel)
        assertEquals("ㅚ", gesture.alternative?.vowel)
        assertTrue(gesture.alternative!!.degrees in 0.5..0.7)
    }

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
