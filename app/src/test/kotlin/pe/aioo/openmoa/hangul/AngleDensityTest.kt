package pe.aioo.openmoa.hangul

import org.junit.Assert.*
import org.junit.Test

class AngleDensityTest {
    @Test fun widerDistributionMovesCrossingAwayFromMidpointAndPreservesUnmeasuredEdges() {
        val current = SwipeAngles()
        val model = AngleDensity.fit(current, 8) {
            when (it) {
                SwipeDirection.RIGHT -> List(20) { 0.0 }
                SwipeDirection.DOWN_RIGHT -> List(20) { i -> 33.0 + 24.0*i/19 }
                else -> emptyList()
            }
        }!!
        val crossing = model.angles.end(0)
        assertTrue(crossing in 3.0..20.0)
        assertEquals(model.curves.getValue(SwipeDirection.RIGHT).at(crossing),
            model.curves.getValue(SwipeDirection.DOWN_RIGHT).at(crossing), 1e-10)
        assertEquals(setOf(0), model.fitted)
        for (i in 1 until 8) assertEquals(current.end(i), model.angles.end(i), 0.0)
    }

    @Test fun sparsePositionKeepsCommonAnglesAndSeamUsesCircularNeighbours() {
        fun fit(repetitions: Int) = AngleDensity.fit(SwipeAngles(), 8) {
            when(it) {
                SwipeDirection.UP_RIGHT -> List(repetitions) { 340.0 }
                SwipeDirection.RIGHT -> List(12) { 10.0 }
                else -> emptyList()
            }
        }
        assertNull(fit(7))
        assertEquals(355.0,fit(8)!!.angles.end(7),1e-6)
    }
}
