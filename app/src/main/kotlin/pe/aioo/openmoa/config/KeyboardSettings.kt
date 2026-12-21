package pe.aioo.openmoa.config

import android.content.SharedPreferences
import pe.aioo.openmoa.hangul.SwipeAngles
import pe.aioo.openmoa.hangul.SwipeDirection
import android.content.Context
import android.view.ContextThemeWrapper
import com.google.android.material.color.DynamicColors
import pe.aioo.openmoa.R
import pe.aioo.openmoa.view.message.SpecialKey

import kotlin.math.roundToInt

private var bundledFont: android.graphics.Typeface? = null
val Context.keyTypeface: android.graphics.Typeface
    get() = bundledFont ?: android.graphics.Typeface.createFromAsset(assets, "fonts/noto_sans_kr_medium.ttf").also { bundledFont = it }

val Context.keyboardPreferences get() = getSharedPreferences("keyboard", Context.MODE_PRIVATE)
internal var SharedPreferences.capsLockLanguageSwitch: Boolean
    get() = getBoolean("capsLockLanguageSwitch", false)
    set(value) { edit().putBoolean("capsLockLanguageSwitch", value).apply() }

internal const val DEBUG_BOUNDARY_FEEDBACK = "debugBoundaryFeedback"
internal const val CONTEXT_BOUNDARY = "contextBoundary"
internal const val CONTEXT_ANGLE = "contextAngle"
internal var SharedPreferences.englishAutoCapitalization: Boolean
    get() = getBoolean("englishAutoCapitalization", false)
    set(value) { edit().putBoolean("englishAutoCapitalization", value).apply() }

internal var SharedPreferences.cursorPadOnLeft: Boolean
    get() = getBoolean("cursorPadOnLeft", calibrationHand() != AnglePreset.LEFT)
    set(value) { edit().putBoolean("cursorPadOnLeft", value).apply() }

internal var SharedPreferences.keyboardHaptics: Boolean
    get() = getBoolean("keyboardHaptics", true)
    set(value) { edit().putBoolean("keyboardHaptics", value).apply() }

internal const val RHYTHM_SCORE = "rhythmScore"
internal const val FIGHT_OVERLAY = "fightOverlay"
internal const val FIGHT_CHARACTER = "fightCharacter"

internal enum class Fighter(val label: String, val portrait: Int, val sheet: Int, val accent: Int) {
    KYO("쿄", R.drawable.avatar_kyo, R.drawable.fight_kyo, 0xffff7124.toInt()),
    IORI("이오리", R.drawable.avatar_iori, R.drawable.fight_iori, 0xffaa6aff.toInt())
}

internal var SharedPreferences.fighter: Fighter
    get() {
        val saved = getString(FIGHT_CHARACTER, null)
        return Fighter.entries.find { it.name == saved } ?: Fighter.KYO
    }
    set(value) { edit().putString(FIGHT_CHARACTER, value.name).apply() }

internal const val RHYTHM_FIXED = "rhythmFixed"
internal const val RHYTHM_POSITION = "rhythmPosition"
internal const val FIGHT_FIXED = "fightFixed"
internal const val FIGHT_POSITION = "fightPosition"
internal const val RHYTHM_TRANSPARENCY = "rhythmTransparency"
internal const val DEFAULT_RHYTHM_POSITION = 15
internal const val DEFAULT_RHYTHM_TRANSPARENCY = 24

internal enum class KeyEffect(val label: String) {
    NONE("없음"), RIPPLE("오로라"), CONFETTI("별가루"), WAVE("번짐"), TINT("컬러키"), BEAM("키빔")
}

internal var SharedPreferences.keyEffect: KeyEffect
    get() {
        val saved = getString("keyEffect", null) ?: return KeyEffect.NONE
        return KeyEffect.entries.find { it.name == saved } ?: KeyEffect.NONE
    }
    set(value) { edit().putString("keyEffect", value.name).apply() }

internal var SharedPreferences.firstVowelHaptic: Boolean
    get() = getBoolean("firstVowelHaptic", true)
    set(value) { edit().putBoolean("firstVowelHaptic", value).apply() }

val Context.keyboardProfile get() = if (resources.configuration.smallestScreenWidthDp >= 600) "wide" else "compact"

internal val holdDelays = listOf(0, 200, 300, 400, 500, 700)
internal fun SharedPreferences.holdDelayMs(): Long {
    val chosen = getInt("holdDelayMs", 0)
    return (if (chosen in holdDelays && chosen != 0) chosen else android.view.ViewConfiguration.getLongPressTimeout()).toLong()
}

fun keyboardContext(context: Context): Context =
    if (context.keyboardPreferences.getBoolean("customTheme", false))
        customKeyboardContext(context, context.savedKeyboardColors())
    else if (context.keyboardPreferences.getBoolean("paperTheme", false))
        ContextThemeWrapper(context, R.style.Theme_OpenMoa_Paper)
    else keyboardContext(context, context.keyboardPreferences.getBoolean("systemTheme", false))

fun keyboardContext(context: Context, systemTheme: Boolean): Context =
    if (systemTheme) {
        DynamicColors.wrapContextIfAvailable(ContextThemeWrapper(context, R.style.Theme_OpenMoa))
    } else {
        ContextThemeWrapper(context, R.style.Theme_OpenMoa_Graphite)
    }

// Existing installations keep the key rectangles on which their touch measurements were taken.
val Context.originalBoardProportions: Boolean get() {
    val prefs = keyboardPreferences
    val setting = "originalBoardProportions"
    if (!prefs.contains(setting)) {
        val install = packageManager.getPackageInfo(packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
        prefs.edit().putBoolean(setting, install.firstInstallTime < install.lastUpdateTime).apply()
    }
    return prefs.getBoolean(setting, false)
}

internal const val DEFAULT_WIDE_HEIGHT_DP = 252

fun Context.keyboardHeightPx(profile: String): Int {
    val metrics = resources.displayMetrics
    val config = resources.configuration
    val prefs = keyboardPreferences
    val heightDp = when {
        prefs.contains("heightDp.$profile") -> prefs.getInt("heightDp.$profile", 280).coerceIn(220, 320).toFloat()
        profile == "wide" -> DEFAULT_WIDE_HEIGHT_DP.toFloat()
        originalBoardProportions -> config.smallestScreenWidthDp * .60f
        else -> 280f
    }
    return kotlin.math.round(minOf(heightDp, config.screenHeightDp.toFloat()) * metrics.density).toInt()
}

enum class BoardPosition(val label: String) {
    FULL("전체 폭"), LEFT("왼쪽"), RIGHT("오른쪽"), SPLIT("좌우 분할"), CENTER("가운데")
}

internal fun SharedPreferences.numberPosition(profile: String): BoardPosition? =
    getString("numberPosition.$profile", null)?.let(BoardPosition::valueOf)

fun SharedPreferences.boardPosition(profile: String, language: String): BoardPosition {
    val initial = when {
        profile != "wide" -> BoardPosition.FULL
        language == "ko" -> BoardPosition.RIGHT
        else -> BoardPosition.SPLIT
    }
    val old = getString("position.$profile", initial.name)
    return BoardPosition.valueOf(getString("position.$profile.$language", old)!!)
}

internal val dockPositions = listOf(BoardPosition.LEFT, BoardPosition.CENTER, BoardPosition.RIGHT)

internal fun boardWidthKey(profile: String, language: String, position: BoardPosition) =
    if (profile == "wide" && language == "en" && position == BoardPosition.FULL) "boardWidth.wide.en.full"
    else "boardWidth.$profile.$language"

private fun Context.dockedWidthPx(width: Int, height: Int): Int {
    val gripSpace = 96 * resources.displayMetrics.density
    return minOf(height * 1.62f, width - gripSpace).roundToInt().coerceIn(width * 30 / 100, width)
}

fun Context.boardWidth(profile: String, language: String, position: BoardPosition,
                       referenceWidth: Int = (resources.configuration.smallestScreenWidthDp * resources.displayMetrics.density).toInt(),
                       boardHeight: Int = keyboardHeightPx(profile)): Int {
    val aligned = position in dockPositions
    val initial = when {
        profile == "wide" && language == "en" && position == BoardPosition.CENTER -> 100 - keyboardPreferences.splitGap(profile, language, position)
        profile == "wide" && aligned -> {
            val width = referenceWidth.coerceAtLeast(1)
            (100f * dockedWidthPx(width, boardHeight) / width).roundToInt()
        }
        aligned -> 68
        else -> 100
    }
    val stored = keyboardPreferences.getInt("boardWidth.$profile.$language", initial)
    return keyboardPreferences.getInt(boardWidthKey(profile, language, position), stored).coerceIn(30, 100)
}

internal fun Context.boardSpanPx(width: Int, profile: String, language: String, position: BoardPosition,
                                 numberPadPercent: Int? = null, height: Int = keyboardHeightPx(profile)): Int {
    // Keep the default key width independent of whole-percent rounding on rotation.
    if (numberPadPercent == null && profile == "wide" && language == "ko" && position in dockPositions &&
        !keyboardPreferences.contains(boardWidthKey(profile, language, position))) {
        return dockedWidthPx(width, height)
    }
    val percent = numberPadPercent ?: boardWidth(profile, language, position, width, height)
    return width * percent / 100
}

fun SharedPreferences.boardMargin(profile: String, language: String) =
    getInt("boardMargin.$profile.$language", if (profile == "wide") 5 else 0).coerceIn(0, 25)

internal fun SharedPreferences.boardMarginPx(width: Int, span: Int, profile: String, language: String): Int {
    val margin = width * boardMargin(profile, language) / 100
    // If both edge margins no longer fit, keep a side-aligned pad on its selected side.
    return if (width - span < 2 * margin) 0 else margin
}

fun SharedPreferences.splitGap(profile: String, language: String, position: BoardPosition = BoardPosition.SPLIT): Int {
    val initial = when {
        profile != "wide" -> 14
        language == "en" && position == BoardPosition.SPLIT -> 5
        else -> 27
    }
    return getInt("splitGap.$profile.$language", initial).coerceIn(4, 42)
}

internal const val SPLIT_ENGLISH_WIDTH = "wide.en.splitWidth"
internal val splitEnglishWidthRange = 70..160
internal val SharedPreferences.splitEnglishWidth: Int
    get() = getInt(SPLIT_ENGLISH_WIDTH, 130).coerceIn(splitEnglishWidthRange)

enum class KeyDimension(val label: String, val min: Int, val max: Int, val initial: Int, val unit: String) {
    WIDTH("너비", 45, 160, 100, "%"),
    HEIGHT("높이", 45, 160, 100, "%"),
    X("가로 위치", -80, 80, 0, "dp"),
    Y("세로 위치", -60, 60, 0, "dp"),
    FONT("글자 크기", 8, 40, 18, "dp")
}

val assignableFunctions = mapOf(
    SpecialKey.CLIPBOARD to "클립보드", SpecialKey.IMGBB to "ImgBB 사진",
    SpecialKey.COPY to "복사", SpecialKey.PASTE to "붙여넣기", SpecialKey.CUT to "잘라내기",
    SpecialKey.SELECT_ALL to "전체 선택", SpecialKey.BACKSPACE to "지우기", SpecialKey.ENTER to "엔터",
    SpecialKey.LANGUAGE to "한/영", SpecialKey.HANJA_NUMBER_PUNCTUATION to "기호 전환",
    SpecialKey.HANJA to "한자 변환", SpecialKey.ARROW to "방향키", SpecialKey.EMOJI to "이모지", SpecialKey.SETTINGS to "설정"
)

enum class AnglePreset(val label: String) {
    RIGHT("오른손용"), LEFT("왼손용"), BOTH("양손용"), CUSTOM("직접 설정")
}

fun SharedPreferences.anglePreset(): AnglePreset {
    val previous = if (contains("gestureRotation") || contains("cardinalWidth")) AnglePreset.CUSTOM else AnglePreset.BOTH
    return AnglePreset.valueOf(getString("anglePreset", previous.name)!!)
}

fun SharedPreferences.swipeAngles(preset: AnglePreset = anglePreset()): SwipeAngles {
    return when (preset) {
        AnglePreset.RIGHT -> SwipeAngles.rightHand()
        AnglePreset.LEFT -> SwipeAngles.leftHand()
        AnglePreset.BOTH -> SwipeAngles.twoHand()
        AnglePreset.CUSTOM -> {
            if (contains("angleEnd.0")) {
                SwipeAngles.fromEnds(DoubleArray(SwipeDirection.values().size) { getFloat("angleEnd.$it", 0f).toDouble() })
            } else SwipeAngles(getInt("gestureRotation", 0), getInt("cardinalWidth", 45))
        }
    }
}

internal fun manualAngleKey(profile: String, hand: AnglePreset) = "manualAngles.$profile.$hand"
internal fun manualLengthKey(profile: String, hand: AnglePreset) = "manualLength.$profile.$hand"

internal fun SharedPreferences.codaEnabled(scope: String) =
    getBoolean("codaEnabled.$scope", getBoolean("adaptiveEnabled.$scope", true))

internal fun SharedPreferences.lengthEnabled(scope: String) = getBoolean("lengthEnabled.$scope", true)

fun SharedPreferences.calibrationHand(): AnglePreset = when (val preset = anglePreset()) {
    AnglePreset.CUSTOM -> AnglePreset.valueOf(getString("customHand", AnglePreset.BOTH.name)!!)
    else -> preset
}

fun SharedPreferences.keyAngles(profile: String, key: String, hand: AnglePreset = calibrationHand()): SwipeAngles {
    val stored = getString(manualAngleKey(profile, hand), null) ?: getString("calibrated.$profile.$hand.$key", null)
        ?: getString("calibrated.$profile.$hand.*", null)
    if (stored != null) return SwipeAngles.fromEnds(stored.split(',').map(String::toDouble).toDoubleArray())
    return swipeAngles(if (hand == calibrationHand()) anglePreset() else hand)
}

fun SharedPreferences.keyDistance(profile: String, key: String, hand: AnglePreset = calibrationHand()) =
    if (lengthEnabled("$profile.$hand")) getInt(manualLengthKey(profile, hand), getInt("distance.$profile.$hand.$key",
        getInt("distance.$profile.$hand.*", getInt("gestureDistance", Config.gestureThresholdDp)))) else Config.gestureThresholdDp

internal fun Context.keyDistancePx(profile: String, key: String, hand: AnglePreset): Float {
    val prefs = keyboardPreferences
    val metrics = resources.displayMetrics
    val length = prefs.keyDistance(profile, key, hand)
    val scope = "distance.$profile.$hand"
    if (prefs.lengthEnabled("$profile.$hand") && (prefs.contains(manualLengthKey(profile,hand)) ||
        prefs.contains("$scope.$key") || prefs.contains("$scope.*"))) return length * metrics.density
    val inches = when (length) {
        10 -> 0.0933f
        16 -> 0.1067f
        24 -> 0.12f
        else -> return length * metrics.density
    }
    return (metrics.xdpi * inches).toInt().toFloat()
}

internal fun Context.keyDistanceDp(profile: String, key: String, hand: AnglePreset) =
    keyDistancePx(profile, key, hand) / resources.displayMetrics.density

internal fun Context.keyReturnDistancePx(profile: String, key: String, hand: AnglePreset, outwardPx: Float): Float {
    val prefs = keyboardPreferences
    val distance = prefs.getInt("returnDistance.$profile.$hand.$key", prefs.getInt("returnDistance.$profile.$hand.*", 0))
    return if (distance > 0 && prefs.lengthEnabled("$profile.$hand")) distance * resources.displayMetrics.density else outwardPx
}
