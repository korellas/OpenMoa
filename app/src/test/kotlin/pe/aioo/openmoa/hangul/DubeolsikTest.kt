package pe.aioo.openmoa.hangul

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class DubeolsikTest {
    private fun type(keys: String): String = buildString {
        val assembler = HangulAssembler()
        for (key in keys) {
            val code = KeyEvent.KEYCODE_A + (key.lowercaseChar() - 'a')
            val jamo = requireNotNull(dubeolsikJamo(code, key.isUpperCase()))
            append(assembler.appendJamo(jamo, dubeolsik = true).orEmpty())
        }
        append(assembler.getUnresolved().orEmpty())
    }

    @Test fun koreanTyping() {
        assertEquals("한글", type("gksrmf"))
        assertEquals("안녕하세요", type("dkssudgktpdy"))
        assertEquals("까따빠싸짜얘예", type("RkEkQkTkWkdOdP"))
        assertEquals("과괘괴궈궤귀의", type("rhkrhorhlrnjrnprnldml"))
        assertEquals("읽어", type("dlfrdj"))
        assertEquals("달가", type("ekfrk"))
        assertEquals("가ㅣ", type("rkl"))
    }

    @Test fun backspaceUndoesOneKeystroke() {
        val assembler = HangulAssembler()
        for (jamo in "ㄱㅗㅏㄴ") assembler.appendJamo(jamo.toString(), dubeolsik = true)
        assertEquals("관", assembler.getUnresolved())
        assembler.removeLastJamo()
        assertEquals("과", assembler.getUnresolved())
        assembler.removeLastJamo()
        assertEquals("고", assembler.getUnresolved())
    }
}
