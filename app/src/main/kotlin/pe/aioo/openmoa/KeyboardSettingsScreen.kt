package pe.aioo.openmoa

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.widget.EditText
import pe.aioo.openmoa.config.keyboardPreferences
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

    protected fun editLength(title: String, initial: Int, save: (Int) -> Unit) {
        val field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine()
            setText(initial.toString())
            selectAll()
        }
        val dialog = AlertDialog.Builder(this).setTitle("$title (dp)").setView(field)
            .setNegativeButton("취소", null).setPositiveButton("수동 길이 적용", null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val value = field.text.toString().toIntOrNull()
            if (value == null || value < 1) field.error = "1 이상의 정수를 입력하세요"
            else {
                dialog.dismiss()
                save(value)
            }
        }
    }

    protected fun snapshot(names: Collection<String>): Bundle {
        val values = keyboardPreferences.all
        return Bundle().apply {
            for (name in names) when (val old = values[name]) {
                is Boolean -> putBoolean(name, old)
                is Int -> putInt(name, old)
                is Set<*> -> putStringArrayList(name, ArrayList(old.filterIsInstance<String>().sorted()))
                else -> putString(name, old as? String)
            }
        }
    }

    protected fun restoreValues(before: Bundle) {
        val changes = keyboardPreferences.edit()
        for (name in before.keySet()) when (val old = before.get(name)) {
            is Boolean -> changes.putBoolean(name, old)
            is Int -> changes.putInt(name, old)
            is String -> changes.putString(name, old)
            is ArrayList<*> -> changes.putStringSet(name, old.filterIsInstance<String>().toSet())
            else -> changes.remove(name)
        }
        changes.apply()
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
