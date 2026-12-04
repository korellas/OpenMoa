package pe.aioo.openmoa.view

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

class EnglishLayoutTest {
    @Test fun vLongPressDefaultsToColon() {
        val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/layout/querty_view.xml"))
        val keys = xml.getElementsByTagName("pe.aioo.openmoa.view.EditableKey")
        val v = (0 until keys.length).map { keys.item(it) as Element }
            .single { it.getAttribute("android:id") == "@+id/vKey" }
        assertEquals(":", v.getAttribute("app:holdText"))
    }
}
