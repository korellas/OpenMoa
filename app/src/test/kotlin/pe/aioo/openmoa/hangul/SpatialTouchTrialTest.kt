package pe.aioo.openmoa.hangul

import org.junit.Assert.assertEquals
import org.junit.Test
import pe.aioo.openmoa.stats.*

class SpatialTouchTrialTest {
    private val board = AdaptiveTouch(mapOf("ㄴ" to KeyBox(0, 0, 100, 100), "ㅌ" to KeyBox(0, 100, 100, 200)))

    private fun tap(key: String, y: Float, intended: String, passage: String) =
        KeyContact(key, .5f, y, intended, null, null, physical = PhysicalTouch(key, .5f, y, "a", passage),
            role = TouchRole.SIMPLE_CODA, plainCodaTap = true)

    @Test fun unseenPassageTestsRecoveryAndDamageInBothDirections() {
        val train = List(16) { tap("ㄴ", .8f, "ㄴ", "one") } + List(16) { tap("ㅌ", .8f, "ㅌ", "one") }
        val check = listOf(tap("ㅌ", .08f, "ㄴ", "two"), tap("ㅌ", .08f, "ㅌ", "two"), tap("ㅌ", .7f, "ㅌ", "two"))
        val replay = board.spatialTrial(train + check + train, "a")
        assertEquals(3, replay.coda.checked)
        assertEquals(1, replay.coda.originalErrors)
        assertEquals(1, replay.coda.gained)
        assertEquals(1, replay.coda.lost)
        assertEquals(0, board.spatialTrial(train + check, "another layout").coda.checked)
    }

    @Test fun comparesAgainstAppliedCodaAndIgnoresUnconfirmedOrLegacyTaps() {
        val taps = listOf(tap("ㄴ", .8f, "ㄴ", "one"), tap("ㅌ", .04f, "ㄴ", "two"),
            tap("ㅌ", .04f, "ㄴ", "two").copy(plainCodaTap = false),
            tap("ㅌ", .04f, "ㄴ", "two").copy(physical = null))
        val result = board.spatialTrial(taps, "a", mapOf(1 to "ㄴ")).coda
        assertEquals(1, result.checked)
        assertEquals(0, result.originalErrors)
        assertEquals(0, result.lost)
    }

    @Test fun nextCodaPassageSamplesBothSidesWithANewPrompt() {
        val first = board.challengeText("ㄴ", "ㅌ", measurementPassages, null, coda = true)!!
        val second = board.challengeText("ㄴ", "ㅌ", measurementPassages, first, coda = true)!!
        for (phrase in listOf(first, second)) {
            val endings = phrase.filter { it in '가'..'힣' }.map { (it - '가') % 28 }
            org.junit.Assert.assertTrue(4 in endings && 25 in endings)
        }
        org.junit.Assert.assertFalse(measurementPassages.any { first in it && second in it })
    }
}
