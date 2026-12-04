package pe.aioo.openmoa

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipboardOtpTest {
    @Test fun keepsOriginalDigitsAndOrderFromConfirmedServiceResults() {
        val type = "VERIFICATION_CODE"
        assertEquals(
            listOf("004281", "0572"),
            ClipboardOtp.verifiedCodes(
                "인증번호 004281, 새 코드 0572. 문의 1588",
                listOf(type, "PHONE_NUMBER", type, type, type),
                listOf("0572", "1588", "004281", "0572", "9999"),
            ),
        )
    }

    @Test fun ignoresEmptyOrUnpairedAndMalformedValues() {
        assertEquals(
            emptyList<String>(),
            ClipboardOtp.verifiedCodes("확인 코드 AB1234", listOf("VERIFICATION_CODE", "VERIFICATION_CODE"),
                listOf("", "AB1234", "1234")),
        )
    }
}
