package pe.aioo.openmoa

import android.provider.DocumentsContract
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotObserverTest {
    @Test fun acceptsOnlySupportedLocalScreenshotTrees() {
        fun accepts(id: String, authority: String = "com.android.externalstorage.documents") =
            ScreenshotObserver.isScreenshotTree(DocumentsContract.buildTreeDocumentUri(authority, id))

        assertTrue(accepts("primary:DCIM/Screenshots"))
        assertTrue(accepts("primary:Pictures/Screenshots"))
        assertFalse(accepts("primary:DCIM"))
        assertFalse(accepts("primary:DCIM/Camera"))
        assertFalse(accepts("primary:DCIM/Screenshots", "other.documents"))
    }

    @Test fun ignoresTemporaryAndUnrelatedFiles() {
        assertTrue(ScreenshotObserver.isScreenshot("Screenshot_20261214_185825_Settings.png"))
        assertTrue(ScreenshotObserver.isScreenshot("Screenshot_20261214_185825.jpg"))
        assertFalse(ScreenshotObserver.isScreenshot(".pending-123-Screenshot_123.png"))
        assertFalse(ScreenshotObserver.isScreenshot("Screenshot_123.png.tmp"))
        assertFalse(ScreenshotObserver.isScreenshot("IMG_123.jpg"))
    }
}
