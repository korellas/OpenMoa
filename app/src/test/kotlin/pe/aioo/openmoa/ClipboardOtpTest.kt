package pe.aioo.openmoa

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipboardOtpTest {
    @Test fun suggestionsExpireTenMinutesAfterCopying() {
        val copied = 1_000_000L
        assertEquals(600_000L, ClipboardOtp.remainingMillis(copied, copied))
        assertEquals(1L, ClipboardOtp.remainingMillis(copied, copied + 599_999))
        assertEquals(0L, ClipboardOtp.remainingMillis(copied, copied + 600_000))
        assertEquals(0L, ClipboardOtp.remainingMillis(copied, copied + 700_000))
        assertEquals(0L, ClipboardOtp.remainingMillis(0, copied))
        assertEquals(0L, ClipboardOtp.remainingMillis(copied + 1, copied))
    }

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
