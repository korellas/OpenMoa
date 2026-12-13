package pe.aioo.openmoa

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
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
            val target = instrument.targetContext
            val context = target.createConfigurationContext(Configuration(target.resources.configuration).apply {
                densityDpi = 160
                smallestScreenWidthDp = 360
            })
            val graphite = keyboardContext(context, false)
            val colors = context.savedKeyboardColors().toMutableMap()
            colors[KeyboardColor.TEXT] = Color.YELLOW
            colors[KeyboardColor.ACCENT] = Color.CYAN
            val custom = customKeyboardContext(context, colors)
            assertEquals(context.keyboardProfile, custom.keyboardProfile)
            assertEquals(context.resources.displayMetrics.densityDpi, custom.resources.displayMetrics.densityDpi)
            val thumb = KeyboardThumbnail(custom, R.layout.open_moa_view, "compact")
            val board = LayoutInflater.from(custom).inflate(R.layout.querty_view, null)
            assertEquals(Color.YELLOW, thumb.board.findViewById<TextView>(R.id.giyeokKey).currentTextColor)
            assertEquals(Color.CYAN, thumb.board.findViewById<TextView>(R.id.enterKey).currentTextColor)
            assertEquals(Color.CYAN, board.findViewById<TextView>(R.id.enterKey).currentTextColor)
            assertNotEquals(Color.YELLOW, MaterialColors.getColor(graphite, R.attr.keyForeground, 0))
            assertNotEquals(Color.YELLOW, context.getColor(KeyboardColor.TEXT.resource))
        }
    }

    @Test fun englishIUsesTheSameFaceAndTypeAsItsNeighbors() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = keyboardContext(instrument.targetContext, false)
            val board = LayoutInflater.from(ctx).inflate(R.layout.querty_view, null)
            val i = board.findViewById<TextView>(R.id.iKey)
            val u = board.findViewById<TextView>(R.id.uKey)
            assertEquals(u.typeface.weight, i.typeface.weight)
            assertEquals(u.textSize, i.textSize, 0f)
            assertEquals(face(u), face(i))
        }
    }

    @Test fun koreanVowelsMatchConsonantsAcrossThemes() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = instrument.targetContext
            val themes = listOf(keyboardContext(ctx, false),
                android.view.ContextThemeWrapper(ctx, R.style.Theme_OpenMoa_Paper),
                keyboardContext(ctx, true), customKeyboardContext(ctx, ctx.savedKeyboardColors()))
            for (theme in themes) {
                val board = LayoutInflater.from(theme).inflate(R.layout.open_moa_view, null)
                val consonant = board.findViewById<TextView>(R.id.giyeokKey)
                for (id in listOf(R.id.euKey, R.id.araeaKey, R.id.iKey)) {
                    val vowel = board.findViewById<TextView>(id)
                    assertEquals(face(consonant), face(vowel))
                    assertEquals(consonant.currentTextColor, vowel.currentTextColor)
                    assertEquals(consonant.typeface.weight, vowel.typeface.weight)
                    assertEquals(consonant.textSize, vowel.textSize, 0f)
                }
            }
        }
    }

    private fun face(key: TextView): Int {
        val image = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        key.background.setBounds(0, 0, 100, 100)
        key.background.draw(Canvas(image))
        return image.getPixel(50, 50)
    }

    @Test fun englishHoldSymbolsAreVisibleBeforeTouchingTheKey() =
        assertHoldHints(R.layout.querty_view, listOf(R.id.oneKey, R.id.wKey, R.id.iKey, R.id.mKey))

    @Test fun koreanHoldActionsAndPhrasesAreVisibleBeforeTouchingTheKey() =
        assertHoldHints(R.layout.open_moa_view, listOf(R.id.kieukKey, R.id.chieutKey,
            R.id.tieutKey, R.id.pieupKey, R.id.emojiKey, R.id.caretKey,
            R.id.hanjaNumberPunctuationKey, R.id.commaQuestionDotExclamationKey, R.id.spaceKey))

    private fun assertHoldHints(layout: Int, ids: List<Int>) {
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.runOnMainSync {
            val ctx = keyboardContext(instrument.targetContext, false)
            val board = LayoutInflater.from(ctx).inflate(layout, null)
            val density = ctx.resources.displayMetrics.density
            for (id in ids) {
                val key = board.findViewById<TextView>(id)
                val w = (40 * density).toInt()
                val h = (54 * density).toInt()
                key.layout(0, 0, w, h)
                key.background = null
                val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                key.draw(Canvas(image))
                val hasInk = (w / 2 until w).any { x ->
                    (0 until h / 3).any { y -> Color.alpha(image.getPixel(x, y)) > 64 }
                }
                assertTrue("Missing hold hint on ${key.text}", hasInk)
            }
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
