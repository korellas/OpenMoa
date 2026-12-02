package pe.aioo.openmoa

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.RootMatchers.isPlatformPopup
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import pe.aioo.openmoa.config.keyboardContext
import pe.aioo.openmoa.view.keyboardview.OpenMoaView

class HoldPopupTest {
    @Test fun punctuationWaitsAfterDriftingInsideOriginalKey() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        val messages = mutableListOf<String?>()
        ActivityScenario.launch(SettingsActivity::class.java).use { activity ->
            activity.onActivity {
                val frame = pe.aioo.openmoa.view.KeyboardFrameLayout(it)
                frame.onKeyMessage = { key -> messages.add((key as? pe.aioo.openmoa.view.message.LiteralKeyMessage)?.text) }
                frame.setKeyboardView(OpenMoaView(keyboardContext(it)))
                it.setContentView(frame)
            }
            instrument.waitForIdleSync()
            val location = IntArray(2)
            activity.onActivity {
                val key = it.findViewById<View>(R.id.commaQuestionDotExclamationKey)
                key.getLocationOnScreen(location)
                location[0] += key.width / 2
                location[1] += key.height / 2
            }
            var drift = 0f
            val downTime = SystemClock.uptimeMillis()
            fun touch(action: Int) {
                val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action,
                    location[0] + drift, location[1].toFloat(), 0)
                instrument.sendPointerSync(event)
                event.recycle()
            }
            touch(MotionEvent.ACTION_DOWN)
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout().toLong() + 100)
            drift = ViewConfiguration.get(instrument.targetContext).scaledTouchSlop + 1f
            touch(MotionEvent.ACTION_MOVE)
            touch(MotionEvent.ACTION_UP)
            instrument.waitForIdleSync()
            assertEquals(emptyList<String>(), messages)
            onView(withText("@")).inRoot(isPlatformPopup()).perform(click())
            instrument.waitForIdleSync()
            assertEquals(listOf("@"), messages)
        }
    }
}
