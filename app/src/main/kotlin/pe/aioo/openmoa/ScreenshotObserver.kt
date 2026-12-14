package pe.aioo.openmoa

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.FileObserver
import android.provider.DocumentsContract
import java.io.File

internal class ScreenshotObserver(
    private val context: Context,
    private val tree: Uri,
    private val onScreenshot: (ScreenshotObserver, ClipData) -> Unit
) : FileObserver(
    File(Environment.getExternalStorageDirectory(), DocumentsContract.getTreeDocumentId(tree).substringAfter(':')),
    MOVED_TO
) {
    // 삼성 캡처는 임시 파일을 최종 이름으로 옮긴 뒤에도 CLOSE_WRITE를 여러 번 보낸다.
    override fun onEvent(event: Int, path: String?) {
        if (path == null || !isScreenshot(path)) return
        val id = DocumentsContract.getTreeDocumentId(tree) + "/" + path
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val clip = runCatching { ClipData.newUri(context.contentResolver, "스크린샷", uri) }.getOrNull() ?: return
        if (clip.description.hasMimeType("image/*")) {
            context.mainExecutor.execute { onScreenshot(this, clip) }
        }
    }

    companion object {
        const val ENABLED = "autoCopyScreenshots"
        private const val AUTHORITY = "com.android.externalstorage.documents"
        private const val DEFAULT_FOLDER = "primary:DCIM/Screenshots"
        private val extensions = setOf("png", "jpg", "jpeg")

        fun picker() = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildDocumentUri(AUTHORITY, DEFAULT_FOLDER))

        fun isScreenshotTree(uri: Uri): Boolean {
            if (uri.authority != AUTHORITY || !DocumentsContract.isTreeUri(uri)) return false
            val id = DocumentsContract.getTreeDocumentId(uri)
            return id == DEFAULT_FOLDER || id == "primary:Pictures/Screenshots"
        }

        fun grantedTree(context: Context): Uri? = context.contentResolver.persistedUriPermissions
            .firstOrNull { it.isReadPermission && isScreenshotTree(it.uri) }?.uri

        internal fun isScreenshot(name: String) = name.startsWith("Screenshot_") && '/' !in name &&
            name.substringAfterLast('.').lowercase() in extensions
    }
}
