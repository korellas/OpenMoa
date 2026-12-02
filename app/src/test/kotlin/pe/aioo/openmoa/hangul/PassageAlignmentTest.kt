package pe.aioo.openmoa.hangul

import com.github.kimkevin.hangulparser.HangulParser
import org.junit.Assert.*
import org.junit.Test

class PassageAlignmentTest {
    @Test fun twoWrongCharactersDoNotMarkTheFollowingGreeting() {
        val reference = "안녕하세요 반갑습니다"
        val typed = "안ㄴ다하세요 반갑습니다"
        val diff = PassageAlignment.compare(reference, typed)!!
        assertEquals(listOf(1, 2), diff.typedErrors)
        assertEquals(listOf(1), diff.promptErrors)
        assertEquals(reference.length, diff.anchoredCursor)
        assertEquals('세', SentenceStroke.targetAt(reference,"안ㄴ다하",4,4))
    }
    @Test fun omissionsAndInsertionsAreColoredOnlyWhereTheyOccur() {
        assertEquals(listOf(1), PassageAlignment.compare("안녕하세요","안하세요")!!.promptErrors)
        assertEquals(listOf(1), PassageAlignment.compare("안녕하세요","안ㅋ녕하세요")!!.typedErrors)
        assertEquals(emptyList<Int>(), PassageAlignment.compare("안녕하세요","안녕")!!.promptErrors)
        assertNull(PassageAlignment.compare("가가가","나")!!.anchoredCursor)
    }
    @Test fun sentenceCollectionCoversInitialConsonantsAndVowelsInShortSessions() {
        val jamo = measurementPassages.flatMap { line ->
            assertTrue(line.all { it == ' ' || it in '가'..'힣' })
            line.filterNot(Char::isWhitespace).map { HangulParser.disassemble(it) }
        }
        for (key in "ㅃㅉㄸㄲㅆㅋㅌㅊㅍ") {
            val syllables = jamo.filter { it.first() == key.toString() }
            assertTrue("$key 긋기 횟수", syllables.size >= 16)
            assertTrue("$key 모음 종류", syllables.distinctBy { it[1] }.size >= 5)
            val batches = measurementPassages.chunked(3).count { batch ->
                batch.any { line -> line.any { it in '가'..'힣' && HangulParser.disassemble(it).first() == key.toString() } }
            }
            assertTrue("$key 묶음 분포", batches >= measurementPassages.chunked(3).size / 2)
        }
        assertEquals("ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ".map(Char::toString).toSet(),jamo.map { it.first() }.toSet())
        assertEquals("ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ".map(Char::toString).toSet(),jamo.map { it[1] }.toSet())
    }
}
