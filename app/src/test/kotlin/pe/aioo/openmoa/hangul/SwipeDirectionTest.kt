package pe.aioo.openmoa.hangul

import org.junit.Assert.*
import org.junit.Test
import pe.aioo.openmoa.stats.KeyStroke

class SwipeDirectionTest {
    @Test fun directionWrapsAndRotatesAroundBoundaries() {
        assertEquals(SwipeDirection.RIGHT, SwipeAngles(0, 45).classify(0.0).first)
        assertEquals(SwipeDirection.LEFT, SwipeAngles(0, 45).classify(-180.0).first)
        assertEquals(SwipeDirection.UP_RIGHT, SwipeAngles(0, 45).classify(-26.0).first)
        assertEquals(SwipeDirection.RIGHT, SwipeAngles(12, 45).classify(30.0).first)
        assertEquals(SwipeDirection.DOWN_RIGHT, SwipeAngles(0, 60).classify(32.0).first)
        assertEquals(SwipeDirection.RIGHT, SwipeAngles(0, 60).classify(32.0).second)
    }

    @Test fun editingAcrossZeroChangesOnlyTheTwoAdjacentSectors() {
        val angles = SwipeAngles()
        angles.move(7, 4.0)
        assertEquals(SwipeDirection.UP_RIGHT, angles.classify(2.0).first)
        assertEquals(SwipeDirection.RIGHT, angles.classify(8.0).first)
        assertEquals(SwipeDirection.UP_RIGHT, angles.classify(8.0).second)
        angles.move(7, 45.0)
        assertEquals(12.0, angles.width(0), .001)
        assertEquals(45.0, angles.width(1), .001)
        val restored = SwipeAngles.fromEnds(DoubleArray(8) { angles.end(it) })
        assertEquals(angles.classify(9.0), restored.classify(9.0))
    }

    @Test fun correctionNeedsRelatedKeysOrGestures() {
        val stroke = KeyStroke("ㄱ", "compact", "오른쪽", null, listOf(SwipeDirection.RIGHT),
            false, 50, 50, 50, 50, 0, vowel = "ㅏ")
        assertNull(stroke.correction(stroke))
        assertNotNull(stroke.correction(stroke.copy(key = "ㅅ", x = 100)))
        assertNull(stroke.correction(stroke.copy(key = "ㅅ", x = 200)))
        assertNotNull(stroke.correction(stroke.copy(path = listOf(SwipeDirection.UP_RIGHT), vowel = "ㅣ")))
        assertNull(stroke.correction(stroke.copy(path = listOf(SwipeDirection.LEFT))))
        assertNull(stroke.copy(path = listOf(SwipeDirection.RIGHT, SwipeDirection.UP)).correction(stroke))
        assertNotNull(stroke.copy(path = listOf(SwipeDirection.RIGHT, SwipeDirection.LEFT), vowel = "ㅐ").correction(stroke))
    }
}
