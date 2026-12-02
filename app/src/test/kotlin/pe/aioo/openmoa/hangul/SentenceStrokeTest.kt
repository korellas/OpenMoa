package pe.aioo.openmoa.hangul

import org.junit.Assert.*
import org.junit.Test

class SentenceStrokeTest {
    @Test fun targetTracksCursorAndRecoversAfterAnEdit() {
        val passage = "아침 바다"
        fun at(text: String) = SentenceStroke.targetAt(passage, text, text.length, text.length)
        assertEquals('아', at(""))
        assertEquals('침', at("아"))
        assertNull(at("오"))
        assertEquals('바', at("오침 "))
        assertEquals('바', at("아아침 "))
        assertNull(SentenceStroke.targetAt(passage, "아침", 0, 2))
    }

    @Test fun intendedVowelIsIndependentOfClassifierAndFinalConsonant() {
        val stroke = SentenceStroke('쇄', "ㅅ", "ㅞ", listOf(87.0, 181.0, 1.0), 36f)
        assertEquals("ㅙ", stroke.intendedVowel)
        assertFalse(stroke.matches)
        assertEquals(SwipeDirection.UP, stroke.initialDirection())
        assertNull(stroke.copy(key = "ㅁ").initialDirection())
        assertEquals(SwipeDirection.UP_LEFT, stroke.copy(target = '실', angles = listOf(224.0)).initialDirection())
        assertTrue(stroke.copy(target = '삭', vowel = "ㅏ").matches)
    }

    @Test fun tracksActualSegmentsAndAmbiguousTurns() {
        val stroke = SentenceStroke('쇄', "ㅅ", "ㅙ", listOf(270.0, 275.0, 4.0, 180.0), 50f)
        assertEquals(listOf(SwipeDirection.UP, SwipeDirection.UP, SwipeDirection.RIGHT, SwipeDirection.LEFT),
            stroke.segmentTargets())
        assertEquals(listOf(SwipeDirection.UP, null), stroke.copy(angles = listOf(270.0, 2.0)).segmentTargets())
        assertTrue(stroke.copy(key = "ㄴ").segmentTargets().all { it == null })
    }

    @Test fun touchTargetFollowsInitialAndFinalIncludingCompoundFinal() {
        fun key(prompt: String, text: String) = SentenceStroke.touchTarget(prompt, text, text.length, text.length)
        assertEquals("ㅈ", key("작은 배", ""))
        assertEquals("ㄱ", key("작은 배", "자"))
        assertEquals("ㅇ", key("작은 배", "작"))
        assertEquals("ㄴ", key("앉아", "아"))
        assertEquals("ㅈ", key("앉아", "안"))
    }
}
