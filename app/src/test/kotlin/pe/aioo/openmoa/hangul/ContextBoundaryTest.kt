package pe.aioo.openmoa.hangul

import org.junit.Assert.assertEquals
import org.junit.Test

class ContextBoundaryTest {
    @Test fun competitionNarrowsTheStripBeforeItSuppressesCorrection() {
        fun choose(depth: Double, rival: Double) = ContextBoundary.Weights(
            doubleArrayOf(.02, .6, rival), intArrayOf(2, 60, 1), null).choose(0, doubleArrayOf(0.0, depth, depth))
        assertEquals(1, choose(.07, .01))
        assertEquals(0, choose(.07, .15))
        assertEquals(1, choose(.02, .15))
        assertEquals(0, choose(.02, .59))
    }

    @Test fun severalAlternativesCanOutweighASeeminglyClearWinner() {
        val weights = ContextBoundary.Weights(doubleArrayOf(.05, .6, .16, .16), intArrayOf(5, 60, 16, 16), null)
        assertEquals(0, weights.choose(0, doubleArrayOf(0.0, .02, .02, .02)))
        assertEquals(1, weights.choose(0, doubleArrayOf(0.0, .02, .02, Double.POSITIVE_INFINITY)))
        assertEquals(0, weights.choose(0, doubleArrayOf(0.0, .4, .4, .4)))
    }

    @Test fun winnerNeedsRepeatedEvidenceFromOneSource() {
        fun choose(publicCount: Int, learned: Int) = ContextBoundary.Weights(
            doubleArrayOf(.01, .9), intArrayOf(0, publicCount), intArrayOf(0, learned)
        ).choose(0, doubleArrayOf(0.0, .02))
        assertEquals(0, choose(1, 2))
        assertEquals(1, choose(3, 0))
        assertEquals(1, choose(0, 3))
    }
}
