package com.luolit.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 两套主题：
 *  - Dracula（深色）
 *  - Everforest（浅色）
 *
 * 色值取各自官方配色规范。课程配色也从主题调色板里取，
 * 这样换主题时课程颜色会跟着走，而不是写死一套。
 */

// -- Dracula ------------------------------------------------------------- //
private object Dracula {
    val Background = Color(0xFF282A36)
    val CurrentLine = Color(0xFF44475A)
    val Foreground = Color(0xFFF8F8F2)
    val Comment = Color(0xFF6272A4)
    val Cyan = Color(0xFF8BE9FD)
    val Green = Color(0xFF50FA7B)
    val Orange = Color(0xFFFFB86C)
    val Pink = Color(0xFFFF79C6)
    val Purple = Color(0xFFBD93F9)
    val Red = Color(0xFFFF5555)
    val Yellow = Color(0xFFF1FA8C)
}

// -- Everforest (Light, Medium) ------------------------------------------ //
private object Everforest {
    val Bg0 = Color(0xFFFDF6E3)
    val Bg4 = Color(0xFFE0DCC7)
    val Bg1 = Color(0xFFF4F0D9)
    val Bg2 = Color(0xFFEFEBD4)
    val Bg3 = Color(0xFFE6E2CC)
    val Foreground = Color(0xFF5C6A72)
    val Grey0 = Color(0xFFA6B0A0)
    val Grey1 = Color(0xFF939F91)
    val Red = Color(0xFFF85552)
    val Orange = Color(0xFFF57D26)
    val Yellow = Color(0xFFDFA000)
    val Green = Color(0xFF8DA101)
    val Aqua = Color(0xFF35A77C)
    val Blue = Color(0xFF3A94C5)
    val Purple = Color(0xFFDF69BA)
}

enum class ThemeId(val label: String) {
    System("跟随系统"),
    Dracula("Dracula"),
    Everforest("Everforest"),
    ;

    val isDark: Boolean
        get() = when (this) {
            Dracula -> true
            Everforest -> false
            System -> isSystemDarkFallback()
        }

    fun resolve(systemDark: Boolean): Boolean = when (this) {
        Dracula -> true
        Everforest -> false
        System -> systemDark
    }

    companion object {
        fun of(name: String?): ThemeId = entries.firstOrNull { it.name == name } ?: System

        // 仅用于非组合上下文的兜底，实际渲染走 resolve(systemDark)
        private fun isSystemDarkFallback(): Boolean = false
    }
}

/** 课程卡片色相环：直接取当前主题的强调色，保证整体协调。 */
data class ExtraColors(
    val card: Color,
    val cardAlt: Color,
    val hairline: Color,
    val muted: Color,
    val success: Color,
    val palette: List<Color>,
    val onAccent: Color,
)

val LocalExtraColors = staticCompositionLocalOf {
    ExtraColors(
        card = Color.White,
        cardAlt = Color(0xFFF0F1F4),
        hairline = Color(0xFFE6E8EC),
        muted = Color(0xFF6E7480),
        success = Color(0xFF12855F),
        palette = listOf(Color(0xFF2F80ED), Color(0xFF8B5CF6), Color(0xFFE0568F)),
        onAccent = Color.White,
    )
}

/** 依课程名稳定地取一个主题色。 */
@Composable
fun courseColor(course: String): Color {
    val palette = LocalExtraColors.current.palette
    var hash = 0
    for (ch in course) hash = (hash * 31 + ch.code) % 1000
    return palette[hash % palette.size]
}

/** 字号档位：设置里可切换，默认「大」——平板上原尺寸偏小。 */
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

private fun draculaScheme() = darkColorScheme(
    primary = Dracula.Purple,
    onPrimary = Dracula.Background,
    primaryContainer = Color(0xFF3A3D51),
    onPrimaryContainer = Dracula.Purple,
    secondary = Dracula.Cyan,
    onSecondary = Dracula.Background,
    tertiary = Dracula.Pink,
    background = Dracula.Background,
    onBackground = Dracula.Foreground,
    surface = Color(0xFF2E3040),
    onSurface = Dracula.Foreground,
    surfaceVariant = Dracula.CurrentLine,
    onSurfaceVariant = Dracula.Comment,
    outline = Color(0xFF55597A),
    outlineVariant = Color(0xFF3C3F54),
    error = Dracula.Red,
    errorContainer = Color(0xFF4A2A33),
    onErrorContainer = Dracula.Red,
)

private fun everforestScheme() = lightColorScheme(
    primary = Everforest.Aqua,
    onPrimary = Color.White,
    primaryContainer = Everforest.Bg2,
    onPrimaryContainer = Everforest.Aqua,
    secondary = Everforest.Blue,
    onSecondary = Color.White,
    tertiary = Everforest.Purple,
    background = Everforest.Bg0,
    onBackground = Everforest.Foreground,
    surface = Color(0xFFFFFDF5),
    onSurface = Everforest.Foreground,
    surfaceVariant = Everforest.Bg2,
    onSurfaceVariant = Everforest.Grey1,
    outline = Everforest.Bg4,
    outlineVariant = Everforest.Bg3,
    error = Everforest.Red,
    errorContainer = Color(0xFFFBE3DE),
    onErrorContainer = Everforest.Red,
)

private val EverforestBg4 = Color(0xFFE0DCC7)

private fun draculaExtra() = ExtraColors(
    card = Color(0xFF2E3040),
    cardAlt = Color(0xFF383B4D),
    hairline = Color(0xFF3C3F54),
    muted = Dracula.Comment,
    success = Dracula.Green,
    palette = listOf(
        Dracula.Purple,
        Dracula.Cyan,
        Dracula.Pink,
        Dracula.Green,
        Dracula.Orange,
        Dracula.Yellow,
        Dracula.Red,
    ),
    onAccent = Dracula.Background,
)

private fun everforestExtra() = ExtraColors(
    card = Color(0xFFFFFDF5),
    cardAlt = Everforest.Bg2,
    hairline = Everforest.Bg3,
    muted = Everforest.Grey1,
    // Everforest 的 Green (0xFF8DA101) 偏黄，做「成功」不够醒目，改用更正的青绿
    success = Everforest.Aqua,
    palette = listOf(
        Everforest.Green,
        Everforest.Blue,
        Everforest.Purple,
        Everforest.Aqua,
        Everforest.Orange,
        Everforest.Yellow,
        Everforest.Red,
    ),
    onAccent = Color.White,
)

@Composable
fun LitKbTheme(
    theme: String,
    fontScale: FontScale = FontScale.Large,
    content: @Composable () -> Unit,
) {
    val id = ThemeId.of(theme)
    val dark = id.resolve(isSystemInDarkTheme())
    val scheme = if (dark) draculaScheme() else everforestScheme()
    val extra = if (dark) draculaExtra() else everforestExtra()

    // 系统栏图标明暗必须跟着 App 内主题走，不能只看系统深浅；
    // 否则选了 Dracula 而系统是浅色时，状态栏图标会是深色，压在深底上看不清。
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

/** 卡片底色。 */
@Composable
fun cardBackground(): Color = LocalExtraColors.current.card

val EverforestOutline: Color get() = EverforestBg4
