package pe.aioo.openmoa

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.view.WindowCompat

abstract class KeyboardSettingsScreen : Activity() {
    private var pageBack: OnBackInvokedCallback? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val light = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK != android.content.res.Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
        findViewById<View>(android.R.id.content).setOnApplyWindowInsetsListener { content, insets ->
            val safe = insets.getInsets(WindowInsets.Type.systemBars() or
                WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            content.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
    }

    protected fun handlePageBack(enabled: Boolean, action: () -> Unit) {
        if (enabled && pageBack == null) {
            pageBack = OnBackInvokedCallback(action).also {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it)
            }
        } else if (!enabled) {
            pageBack?.let(onBackInvokedDispatcher::unregisterOnBackInvokedCallback)
            pageBack = null
        }
    }
}
