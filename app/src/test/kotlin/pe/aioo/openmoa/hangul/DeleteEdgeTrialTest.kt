package pe.aioo.openmoa.hangul

import org.junit.Assert.*
import org.junit.Test
import pe.aioo.openmoa.stats.DeleteEdgeTrial as Trial

class DeleteEdgeTrialTest {
    private val miss = Trial.Tap(true, 3, "ㅣ")
    private val vowel = Trial.Tap(false, -1, "ㅣ")
    private val train = listOf(miss, vowel, miss, vowel)

    @Test fun verificationCountsExistingVowelFailuresInAllAttempts() {
        val wrong = vowel.copy(output = Trial.DELETE)
        val mask = Trial.fit(train)
        val score = Trial.verify(mask, listOf(miss, wrong, wrong, vowel))
        assertEquals(3, score.vowelCount)
        assertEquals(0, score.losses)
        assertTrue(score.accepted)
        assertFalse(Trial.verify(mask, listOf(miss, wrong, wrong)).accepted)
    }

    @Test fun needsRepeatedMissAndIndependentRecoveryWithoutVowelLoss() {
        val mask = Trial.fit(train)
        assertEquals(1 shl 3, mask)
        assertTrue(Trial.verify(mask, listOf(miss, vowel)).accepted)
        assertFalse(Trial.verify(mask or (1 shl 4), listOf(miss, vowel)).accepted)
        assertFalse(Trial.verify(mask, listOf(miss)).accepted)
        assertFalse(Trial.verify(mask, listOf(miss, vowel.copy(cell = 3))).accepted)
        assertFalse(Trial.verify(mask, listOf(miss.copy(cell = 4), vowel)).accepted)
        assertEquals(0, Trial.fit(listOf(miss, vowel)))
        assertEquals(0, Trial.fit(train + vowel.copy(cell = 3)))
        assertEquals(0, Trial.fit(listOf(miss, miss)))
    }

    @Test fun correctedStripMustConnectToDeleteAndProtectVowelsAcrossItsDepth() {
        val deep = miss.copy(cell = 11)
        val mask = Trial.fit(listOf(deep, deep, vowel))
        assertEquals((1 shl 3) or (1 shl 11), mask)
        assertTrue(Trial.verify(mask, listOf(deep, vowel)).accepted)
        assertFalse(Trial.contains(mask, 10))
        assertFalse(Trial.verify(mask, listOf(deep, vowel.copy(cell = 3))).accepted)
        assertEquals(0, Trial.fit(listOf(deep, deep, vowel.copy(cell = 3))))
    }

    @Test fun usesOnlyMeasuredUpperVowelCells() {
        assertEquals(3, Trial.cell(.45f, .06f))
        assertEquals(-1, Trial.cell(.45f, .4f))
        assertEquals(-1, Trial.cell(-.1f, .01f))
        assertFalse(Trial.contains(1 shl 3, -1))
    }
}
