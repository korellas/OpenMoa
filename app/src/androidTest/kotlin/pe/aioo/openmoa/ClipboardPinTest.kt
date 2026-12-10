package pe.aioo.openmoa

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ClipboardPinTest {
    @Test fun oldImageSurvivesCacheEvictionAndUnpinning() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = app.getSharedPreferences("clipboard_history", Context.MODE_PRIVATE)
        val previous = prefs.getString("items", null)
        val cache = File(app.cacheDir, "clipboard-images").apply { mkdirs() }
        val image = File.createTempFile("pin-test-", ".png", cache)
        val payload = byteArrayOf(1, 2, 3)
        image.writeBytes(payload)
        val stamp = System.currentTimeMillis()
        val entry = JSONObject().put("file", image.name).put("mime", "image/png").put("time", stamp)
        try {
            prefs.edit().putString("items", JSONArray().put(entry).toString()).commit()
            val history = ClipboardHistory(app)
            fun pin(time: Long, enabled: Boolean) {
                val result = java.util.concurrent.ArrayBlockingQueue<Boolean>(1)
                InstrumentationRegistry.getInstrumentation().runOnMainSync { history.setPinned(time, enabled) { result.add(it) } }
                assertEquals(true, result.poll(5, java.util.concurrent.TimeUnit.SECONDS))
            }
            pin(stamp, true)
            image.delete()
            val stored = JSONArray(prefs.getString("items", null)).getJSONObject(0)
            stored.put("time", 1L)
            prefs.edit().putString("items", JSONArray().put(stored).toString()).commit()
            val clip = ClipboardHistory(app).list().single()
            assertTrue(clip.pinned)
            app.contentResolver.openInputStream(clip.image!!)!!.use { assertArrayEquals(payload, it.readBytes()) }
            pin(clip.time, false)
            val unpinned = history.list().single()
            assertEquals(false, unpinned.pinned)
            app.contentResolver.openInputStream(unpinned.image!!)!!.use { assertArrayEquals(payload, it.readBytes()) }
            history.remove(unpinned.time)
        } finally {
            prefs.edit().putString("items", previous).commit()
            image.delete()
        }
    }

    @Test fun retentionCountsPinsAndKeepsTheNewestUnpinnedItemsAcrossRestarts() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = app.getSharedPreferences("clipboard_history", Context.MODE_PRIVATE)
        val previous = prefs.getString("items", null)
        val items = JSONArray()
        for (time in 1L..201L) {
            items.put(JSONObject().put("time", time).put("text", "clip-$time").put("pinned", time == 1L))
        }
        try {
            prefs.edit().putString("items", items.toString()).commit()
            val expected = listOf(1L) + (201L downTo 3L)
            assertEquals(expected, ClipboardHistory(app).list().map { it.time })
            assertEquals(expected, ClipboardHistory(app).list().map { it.time })
        } finally {
            prefs.edit().putString("items", previous).commit()
        }
    }
}
