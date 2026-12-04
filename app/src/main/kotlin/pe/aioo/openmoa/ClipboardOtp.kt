package pe.aioo.openmoa

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle

internal class ClipboardOtp(private val context: Context) {
    private val authority = "com.samsung.android.scs.ai.text"
    private val uri = Uri.parse("content://$authority")
    private fun korean() = Bundle().apply {
        putString("language", "ko")
        putString("country", "KR")
    }

    fun supported(): Boolean = try {
        val owner = context.packageManager.resolveContentProvider(authority, 0)
        owner?.packageName == "com.samsung.android.scs" &&
            owner.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 &&
            context.contentResolver.call(uri, "getEntitySupported", null, korean())?.let {
                it.getInt("resultCode") == 1 && it.getBoolean("textSupportedBoolean")
            } == true
    } catch (_: RuntimeException) {
        false
    }

    fun extract(text: String): List<String> {
        val request = korean().apply {
            putString("string", text)
            putLong("baseTime", System.currentTimeMillis())
            putStringArrayList("entityTypeList", arrayListOf("VERIFICATION_CODE"))
        }
        return try {
            val reply = context.contentResolver.call(uri, "getBasicEntity", null, request)
            if (reply?.getInt("resultCode") != 1) return emptyList()
            val types = reply.getStringArrayList("entityTypeList").orEmpty()
            val values = reply.getStringArrayList("textList").orEmpty()
            verifiedCodes(text, types, values)
        } catch (_: RuntimeException) {
            emptyList()
        }
    }

    companion object {
        private const val DISPLAY_WINDOW_MS = 10 * 60_000L

        internal fun remainingMillis(copiedAt: Long, now: Long): Long {
            if (copiedAt <= 0 || copiedAt > now) return 0
            return (DISPLAY_WINDOW_MS - (now - copiedAt)).coerceAtLeast(0)
        }

        internal fun verifiedCodes(text: String, types: List<String>, values: List<String>): List<String> =
            types.zip(values).filter { (kind, value) ->
                kind == "VERIFICATION_CODE" && value.length in 4..8 &&
                    value.all { it in '0'..'9' } && value in text
            }.map { it.second }.distinct().sortedBy(text::indexOf)
    }
}
