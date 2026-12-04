package pe.aioo.openmoa.view

import org.junit.Assert.assertEquals
import org.junit.Test

class AngleHistogramTest {
    @Test fun circularEnvelopeConservesMassAcrossTheSeamForSparseAndFrequentDirections() {
        val counts = LongArray(72).also { it[0] = 1 }
        val rare = DirectionEnvelope.density(counts)
        counts[0] = 100000
        val frequent = DirectionEnvelope.density(counts)
        assertEquals(1.0, rare.sum(), 1e-10)
        assertEquals(rare[1], rare[359], 1e-12)
        assertEquals(rare[0], frequent[0], 1e-12)
        assertEquals(0.0, DirectionEnvelope.density(LongArray(72)).sum(), 0.0)
    }

    @Test fun northZeroAndRepeatedIntervalUseTheSameRecordedAngles() {
        val axis = AngleAxis(720,2f)
        assertEquals(270.0,AngleAxis.raw(0.0),0.0)
        assertEquals(0.0,AngleAxis.raw(90.0),0.0)
        for (b in -50..-40) {
            val raw = AngleAxis.raw(b.toDouble())
            assertEquals(raw,AngleAxis.raw(b+360.0),0.0)
            for (display in listOf(b.toDouble(),b+360.0)) {
                assertEquals(display,axis.atX(axis.x(display)),.0001)
                assertEquals(display,AngleAxis.near(raw,display),0.0)
            }
        }
    }

    @Test fun wrapsAcrossRightwardAxisAndNormalizesEachTargetIndependently() {
        val angles = listOf(-2.5, 359.0, 360.0, 2.5, Double.NaN)
        val rare = AngleHistogram(angles)
        val frequent = AngleHistogram(List(20) { angles }.flatten())
        assertEquals(4, rare.total)
        assertEquals(3, rare.counts[0])
        assertEquals(1, rare.counts[1])
        assertEquals(.75, rare.fraction(0), 0.0)
        assertEquals(rare.fraction(0), frequent.fraction(0), 0.0)
        assertEquals(0.0, AngleHistogram(emptyList()).fraction(0), 0.0)
    }
}
