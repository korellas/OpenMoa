package pe.aioo.openmoa.hangul

import org.junit.Assert
import org.junit.Test

class MoeumGestureProcessorTest {

    @Test
    fun testYaGesture() {
        val processor = MoeumGestureProcessor()
        processor.appendMoeum("ㅏ")
        processor.appendMoeum("ㅓ")
        processor.appendMoeum("ㅏ")
        Assert.assertEquals("ㅑ", processor.resolveMoeumList())
    }

    @Test
    fun testSingleMoeum() {
        Assert.assertEquals("ㅏ", MoeumGestureProcessor().apply { appendMoeum("ㅏ") }.resolveMoeumList())
        Assert.assertEquals("ㅓ", MoeumGestureProcessor().apply { appendMoeum("ㅓ") }.resolveMoeumList())
        Assert.assertEquals("ㅗ", MoeumGestureProcessor().apply { appendMoeum("ㅗ") }.resolveMoeumList())
        Assert.assertEquals("ㅜ", MoeumGestureProcessor().apply { appendMoeum("ㅜ") }.resolveMoeumList())
    }

    @Test
    fun testWaGesture() {
        val processor = MoeumGestureProcessor()
        processor.appendMoeum("ㅗ")
        processor.appendMoeum("ㅏ")
        Assert.assertEquals("ㅘ", processor.resolveMoeumList())
    }

    @Test
    fun waChangesToWaeOnlyOnAReturnStroke() {
        for ((tail, expected) in listOf(
            "ㅡR" to "ㅘ", "ㅜ" to "ㅘ", "ㅣR" to "ㅘ", "ㅏ" to "ㅘ",
            "ㅓ" to "ㅙ", "ㅡL" to "ㅙ", "ㅣL" to "ㅙ", "ㅗ" to "ㅛ"
        )) {
            val processor = MoeumGestureProcessor()
            listOf("ㅗ", "ㅏ", tail).forEach { processor.appendMoeum(it) }
            Assert.assertEquals(tail, expected, processor.previewMoeum())
            Assert.assertEquals(tail, expected, processor.resolveMoeumList())
        }
    }

    @Test
    fun returnStrokesRequireTravelBackAcrossTheOutgoingDirection() {
        val prefixes = listOf(
            listOf("ㅏ") to "ㅐ", listOf("ㅓ") to "ㅔ",
            listOf("ㅏ", "ㅓ") to "ㅑ", listOf("ㅓ", "ㅏ") to "ㅕ",
            listOf("ㅏ", "ㅓ", "ㅏ") to "ㅒ", listOf("ㅓ", "ㅏ", "ㅓ") to "ㅖ",
            listOf("ㅗ", "ㅏ") to "ㅙ", listOf("ㅜ", "ㅓ") to "ㅞ",
            listOf("ㅗ") to "ㅚ", listOf("ㅜ") to "ㅟ",
            listOf("ㅗ", "ㅜ") to "ㅛ", listOf("ㅜ", "ㅗ") to "ㅠ"
        )
        for ((prefix, returned) in prefixes) {
            val returning = when (prefix.last()) {
                "ㅏ" -> setOf("ㅓ", "ㅡL", "ㅣL")
                "ㅓ" -> setOf("ㅏ", "ㅡR", "ㅣR")
                "ㅗ" -> setOf("ㅜ", "ㅡL", "ㅡR")
                "ㅜ" -> setOf("ㅗ", "ㅣL", "ㅣR")
                else -> error("Unexpected outgoing direction")
            }
            for (tail in SwipeDirection.values()) {
                val processor = MoeumGestureProcessor()
                (prefix + tail.vowel).forEach { processor.appendMoeum(it) }
                val message = "${prefix.joinToString()} + ${tail.arrow} → $returned"
                Assert.assertEquals(message, tail.vowel in returning, processor.previewMoeum() == returned)
            }
        }
    }

    @Test
    fun testYoGesture() {
        // ㅗ → ㅚ(+ㅜ) → ㅛ(+ㅗ)
        val processor = MoeumGestureProcessor()
        processor.appendMoeum("ㅗ")
        processor.appendMoeum("ㅜ")
        processor.appendMoeum("ㅗ")
        Assert.assertEquals("ㅛ", processor.resolveMoeumList())
    }

    @Test
    fun testEuiGesture() {
        // ㅡL → ㅢ(+ㅣL)
        val processor = MoeumGestureProcessor()
        processor.appendMoeum("ㅡL")
        processor.appendMoeum("ㅣL")
        Assert.assertEquals("ㅢ", processor.resolveMoeumList())
    }

    @Test
    fun testEmptyReturnsNull() {
        Assert.assertNull(MoeumGestureProcessor().resolveMoeumList())
    }

    @Test
    fun previewKeepsCompoundGestureForCommit() {
        val processor = MoeumGestureProcessor()
        processor.appendMoeum("ㅗ")
        Assert.assertEquals("ㅗ", processor.previewMoeum())
        processor.appendMoeum("ㅏ")
        Assert.assertEquals("ㅘ", processor.previewMoeum())
        Assert.assertEquals("ㅘ", processor.resolveMoeumList())
        Assert.assertNull(processor.previewMoeum())
    }

    @Test
    fun testClearsAfterResolve() {
        val processor = MoeumGestureProcessor()
        processor.appendMoeum("ㅏ")
        Assert.assertEquals("ㅏ", processor.resolveMoeumList())
        Assert.assertNull(processor.resolveMoeumList())
    }

}
