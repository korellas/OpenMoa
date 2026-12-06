package pe.aioo.openmoa.hangul

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class HanjaDictionaryTest {
    private val dictionary = HanjaDictionary(File("src/main/assets/hanja.txt").readText())

    @Test fun cursorUsesLongestSuffixAndProvidesDictionaryGlosses() {
        val input = HanjaReading.from(" 앞말수도!", 5, 5, 90)!!
        assertEquals(95, input.end)
        val found = dictionary.lookup(input)!!
        assertEquals("수도", found.reading)
        assertEquals("水 물 수 · 道 길 도", found.candidates.single { it.word == "水道" }.readings)
        assertEquals("首 머리 수 · 都 도읍 도", found.candidates.single { it.word == "首都" }.readings)
    }

    @Test fun selectionIsExactAndSupportsReversedRanges() {
        val selected = HanjaReading.from("앞 한국 뒤", 4, 2, 10)!!
        assertTrue(selected.selected)
        assertEquals(14, selected.end)
        assertEquals("대한민국", dictionary.lookup(selected)!!.candidates.single { it.word == "韓國" }.note)
        assertNull(dictionary.lookup(selected.copy(text = "힣힣한국")))
        assertNull(HanjaReading.from("한국!", 0, 3, 0))
        assertNull(HanjaReading.from("한국!", 3, 3, 0))
    }
}
