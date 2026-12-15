package pe.aioo.openmoa.hangul

import android.view.KeyEvent

internal fun dubeolsikJamo(keyCode: Int, shifted: Boolean): String? {
    // Android assigns consecutive key codes from A to Z.
    val layout = if (shifted) "ㅁㅠㅊㅇㄸㄹㅎㅗㅑㅓㅏㅣㅡㅜㅒㅖㅃㄲㄴㅆㅕㅍㅉㅌㅛㅋ"
                 else "ㅁㅠㅊㅇㄷㄹㅎㅗㅑㅓㅏㅣㅡㅜㅐㅔㅂㄱㄴㅅㅕㅍㅈㅌㅛㅋ"
    return layout.getOrNull(keyCode - KeyEvent.KEYCODE_A)?.toString()
}
