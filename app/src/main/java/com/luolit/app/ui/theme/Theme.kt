package com.luolit.app.ui.theme

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/**
 * 主题入口。
 *
 * 主题不再是「7 选 1 的一条平铺列表」，而是三个正交的概念：
 *  - [ThemeMode]：深浅从哪来（跟随系统 / 固定浅色 / 固定深色）
 *  - [ThemeId]：具体用哪套配色，自带固定深浅，天然分成亮色组与暗色组
 *  - [ThemeSpec]：把上面两者 + 用户为「跟随系统」指定的亮/暗主题打包
 *
 * 这样「跟随系统时用 Latte、深色时用 Mocha」这类组合不用再写特例分支，
 * 新增主题只要在 [ThemeId] 里加一项、在 [paletteOf] 里补一条映射。
 */

/** Material 配色之外、页面到处要用的补充色。 */
data class ExtraColors(
    val card: Color,
    val cardAlt: Color,
    val hairline: Color,
    val muted: Color,
    val success: Color,
    /** 课程卡片色相环 */
    val palette: List<Color>,
    val onAccent: Color,
)

val LocalExtraColors = staticCompositionLocalOf {
    ExtraColors(
        card = Color(0xFF313244),
        cardAlt = Color(0xFF45475A),
        hairline = Color(0xFF45475A),
        muted = Color(0xFFA6ADC8),
        success = Color(0xFFA6E3A1),
        palette = listOf(Color(0xFFCBA6F7), Color(0xFF89B4FA), Color(0xFFF5C2E7)),
        onAccent = Color(0xFF1E1E2E),
    )
}

/** 深浅来源。 */
enum class ThemeMode(val label: String) {
    System("跟随系统"),
    Light("浅色"),
    Dark("深色"),
    ;

    companion object {
        fun of(name: String?): ThemeMode = entries.firstOrNull { it.name == name } ?: System
    }
}

/**
 * 一套完整的主题配置。
 *
 * [light] / [dark] 始终都有值：它们的含义是「跟随系统时，浅色/深色各用哪一套」，
 * 同时也是固定模式下的取值。所以在三种模式之间切换不会有信息丢失。
 */
data class ThemeSpec(
    val mode: ThemeMode = ThemeMode.System,
    val light: ThemeId = ThemeId.Latte,
    val dark: ThemeId = ThemeId.Mocha,
) {
    /** 当前实际是不是深色。 */
    fun isDark(systemDark: Boolean): Boolean = when (mode) {
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
        ThemeMode.System -> systemDark
    }

    /** 当前实际生效的配色。 */
    fun themeId(systemDark: Boolean): ThemeId = if (isDark(systemDark)) dark else light

    fun palette(systemDark: Boolean): Palette = paletteOf(themeId(systemDark))

    /** 设置页用的一句话说明，例如「跟随系统 · 当前 Catppuccin Mocha」。 */
    fun summary(systemDark: Boolean): String {
        val id = themeId(systemDark)
        val head = when (mode) {
            ThemeMode.System -> "跟随系统（${if (systemDark) "深色" else "浅色"}）"
            ThemeMode.Light -> "固定浅色"
            ThemeMode.Dark -> "固定深色"
        }
        return "$head · ${id.full}"
    }
}

/**
 * 旧版只有一个 `theme` 字符串（含 `System`），升级时要翻译成新的三件套。
 *
 * 规则保持「看到的还是原来那套」：
 *  - `system` → 跟随系统，默认 Latte / Mocha
 *  - `Latte`、`Everforest` → 固定浅色 + 对应亮色主题
 *  - 其余已知深色 → 固定深色 + 对应暗色主题
 *  - 空值 = 从未设置过，用默认；无法识别的脏值也回落到默认，不能崩
 */
fun legacyThemeSpec(legacy: String?): ThemeSpec {
    val raw = legacy?.trim().orEmpty()
    if (raw.isEmpty() || raw.equals("system", ignoreCase = true)) return ThemeSpec()
    val id = ThemeId.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
        ?: return ThemeSpec()
    return if (id.dark) {
        ThemeSpec(mode = ThemeMode.Dark, dark = id)
    } else {
        ThemeSpec(mode = ThemeMode.Light, light = id)
    }
}

/** 字号档位：设置里可切换，默认「大」——手机上来原尺寸偏小。 */
enum class FontScale(val label: String, val scale: Float) {
    Normal("标准", 1.0f),
    Large("大", 1.15f),
    Larger("特大", 1.3f),
    ;

    companion object {
        fun of(name: String?): FontScale = entries.firstOrNull { it.name == name } ?: Large
    }
}

/** 统一字号表：所有档位共用同一套比例，只整体缩放。 */
fun buildTypography(scale: Float): Typography {
    fun size(value: Float) = (value * scale).sp
    fun line(value: Float) = (value * scale).sp
    return Typography(
        displaySmall = TextStyle(fontSize = size(34f), lineHeight = line(41f), fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = TextStyle(fontSize = size(26f), lineHeight = line(33f), fontWeight = FontWeight.Bold),
        headlineSmall = TextStyle(fontSize = size(23f), lineHeight = line(30f), fontWeight = FontWeight.Bold),
        titleLarge = TextStyle(fontSize = size(20f), lineHeight = line(27f), fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontSize = size(17f), lineHeight = line(24f), fontWeight = FontWeight.SemiBold),
        titleSmall = TextStyle(fontSize = size(15f), lineHeight = line(21f), fontWeight = FontWeight.SemiBold),
        bodyLarge = TextStyle(fontSize = size(17f), lineHeight = line(26f)),
        bodyMedium = TextStyle(fontSize = size(15f), lineHeight = line(23f)),
        bodySmall = TextStyle(fontSize = size(13.5f), lineHeight = line(20f)),
        labelLarge = TextStyle(fontSize = size(15f), lineHeight = line(20f), fontWeight = FontWeight.Medium),
        labelMedium = TextStyle(fontSize = size(13.5f), lineHeight = line(18f), fontWeight = FontWeight.Medium),
        labelSmall = TextStyle(fontSize = size(12.5f), lineHeight = line(17f), fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
    )
}

/** 依课程名稳定地取一个主题色，同一门课每次都是同一个颜色。 */
@Composable
fun courseColor(course: String): Color {
    val palette = LocalExtraColors.current.palette
    if (palette.isEmpty()) return MaterialTheme.colorScheme.primary
    var hash = 0
    for (ch in course) hash = (hash * 31 + ch.code) % 1000
    return palette[hash % palette.size]
}

/** 卡片底色。 */
@Composable
fun cardBackground(): Color = LocalExtraColors.current.card

@Composable
fun LitKbTheme(
    spec: ThemeSpec,
    fontScale: FontScale = FontScale.Large,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = spec.isDark(systemDark)
    val palette = spec.palette(systemDark)
    val scheme = palette.toColorScheme(dark)
    val extra = palette.toExtraColors()

    // 系统栏图标明暗必须跟着 App 内主题走，不能只看系统深浅；
    // 否则选了深色主题而系统是浅色时，状态栏图标会是深色，压在深底上看不清。
    val view = LocalView.current
    val activity = LocalActivity.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = activity?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    CompositionLocalProvider(
        LocalExtraColors provides extra,
        LocalContentColor provides scheme.onBackground,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = buildTypography(fontScale.scale),
            content = content,
        )
    }
}
