package pe.aioo.openmoa.config

import android.annotation.SuppressLint
import android.content.Context
import android.view.ContextThemeWrapper
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.ColorResourcesOverride
import pe.aioo.openmoa.R

enum class KeyboardColor(val label: String, val resource: Int) {
    BOARD("키보드 배경", R.color.custom_keyboard_background),
    KEY("일반 키", R.color.custom_key_background),
    FUNCTION("기능 키", R.color.custom_function_background),
    PRESSED("눌린 키", R.color.custom_pressed_background),
    TEXT("기본 글자", R.color.custom_key_text),
    HINT("보조 글자", R.color.custom_hint_text),
    ACCENT("강조 글자", R.color.custom_accent)
}

fun Context.savedKeyboardColors() = KeyboardColor.values().associateWith {
    keyboardPreferences.getInt("theme.color.${it.name}", getColor(it.resource))
}

fun Context.saveKeyboardColors(colors: Map<KeyboardColor, Int>) {
    val edit = keyboardPreferences.edit().putBoolean("customTheme", true)
    for ((role, color) in colors) edit.putInt("theme.color.${role.name}", color)
    edit.apply()
}

fun contrastProblem(colors: Map<KeyboardColor, Int>): String? {
    for (ink in listOf(KeyboardColor.TEXT, KeyboardColor.HINT, KeyboardColor.ACCENT)) {
        for (face in listOf(KeyboardColor.KEY, KeyboardColor.FUNCTION, KeyboardColor.PRESSED, KeyboardColor.BOARD)) {
            if (ColorUtils.calculateContrast(colors.getValue(ink), colors.getValue(face)) < 4.5)
                return "${ink.label}와 ${face.label} 색의 대비가 낮습니다. 한쪽을 더 밝거나 어둡게 조정하세요."
        }
    }
    return null
}

@SuppressLint("RestrictedApi")
fun customKeyboardContext(context: Context, colors: Map<KeyboardColor, Int>): Context {
    val base = ContextThemeWrapper(context, R.style.Theme_OpenMoa_Custom)
    // Isolate the color loader while retaining the editor's display size and density.
    base.applyOverrideConfiguration(context.resources.configuration)
    requireNotNull(ColorResourcesOverride.getInstance()).applyIfPossible(base, colors.mapKeys { it.key.resource })
    return base
}
