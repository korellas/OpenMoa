package pe.aioo.openmoa

import android.graphics.Color
import android.widget.TextView
import android.view.LayoutInflater
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.color.MaterialColors
import org.junit.Assert.*
import org.junit.Test
import pe.aioo.openmoa.config.*
import pe.aioo.openmoa.view.KeyboardThumbnail

class KeyboardThemeTest {
    @Test fun previewAndInflatedKeysUseTheDraftWithoutChangingOtherContexts() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val context = instrument.targetContext
            val graphite = keyboardContext(context, false)
            val colors = context.savedKeyboardColors().toMutableMap()
            colors[KeyboardColor.TEXT] = Color.YELLOW
            colors[KeyboardColor.ACCENT] = Color.CYAN
            val custom = customKeyboardContext(context, colors)
            val thumb = KeyboardThumbnail(custom, R.layout.open_moa_view, "compact")
            val board = LayoutInflater.from(custom).inflate(R.layout.querty_view, null)
            assertEquals(Color.YELLOW, thumb.board.findViewById<TextView>(R.id.giyeokKey).currentTextColor)
            assertEquals(Color.CYAN, thumb.board.findViewById<TextView>(R.id.enterKey).currentTextColor)
            assertEquals(Color.CYAN, board.findViewById<TextView>(R.id.enterKey).currentTextColor)
            assertNotEquals(Color.YELLOW, MaterialColors.getColor(graphite, R.attr.keyForeground, 0))
        }
    }

    @Test fun defaultCustomColorsAreReadableAndIdenticalInkAndFaceAreRejected() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val colors = KeyboardColor.values().associateWith { context.getColor(it.resource) }.toMutableMap()
        assertNull(contrastProblem(colors))
        colors[KeyboardColor.TEXT] = colors.getValue(KeyboardColor.FUNCTION)
        assertNotNull(contrastProblem(colors))
    }
}
