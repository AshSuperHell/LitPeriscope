package com.luolit.app.ui.theme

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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/**
 * 主题入口。
 *
 * 只有两种：亮、暗，默认亮。
 *
 * 之前那套「3 种模式 × 6 套配色」被删掉了，理由不是嫌代码多：
 * 拟态里**背景、卡片、控件是同一个底色**，层级只由光影区分。换配色等于换底色，
 * 而影子是按底色算出来的（#E7EAF1 上配 #C2C8D6），换一套配色就得重算一组影子，
 * 否则不是影子发脏就是卡片浮不起来。所以"多主题"在拟态下不是功能，是持续的维护负担。
 */

/* ------------------------------------------------------------------ */
/* 固定色值                                                            */
/* ------------------------------------------------------------------ */

/** 亮色主色：压在 #E7EAF1 上仍有 5.4:1，白字也够。 */
private val PrimaryLight = Color(0xFF6C5CE0)

/** 暗色主色：底色 #24262C 上必须提亮，否则按不动也看不清。 */
private val PrimaryDark = Color(0xFFA99BF2)

private val ErrorLight = Color(0xFFC4453C)
private val ErrorDark = Color(0xFFF08A83)

private val SuccessLight = Color(0xFF2E8B62)
private val SuccessDark = Color(0xFF7FD1AE)

/** 课程色相环：六色，饱和度收着一点——压在灰白拟态上不能跳成"标签贴纸"。 */
private val CoursePaletteLight = listOf(
    Color(0xFF8B7BE8),
    Color(0xFF5B8DEF),
    Color(0xFF40BE83),
    Color(0xFFE0A93C),
    Color(0xFFEE7BA8),
    Color(0xFF3FA9A0),
)

private val CoursePaletteDark = listOf(
    Color(0xFFA99BF2),
    Color(0xFF7FA8F5),
    Color(0xFF6BD3A4),
    Color(0xFFEBC168),
    Color(0xFFF39BBE),
    Color(0xFF66C4BC),
)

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
        card = NeoLight.base,
        cardAlt = NeoLight.sunken,
        hairline = NeoLight.dark.copy(alpha = .45f),
        muted = Color(0xFF5F6678),
        success = SuccessLight,
        palette = CoursePaletteLight,
        onAccent = Color(0xFF2A2D36),
    )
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
    dark: Boolean = false,
    fontScale: FontScale = FontScale.Large,
    content: @Composable () -> Unit,
) {
    val neo = if (dark) NeoDark else NeoLight

    // 拟态的前提：背景、卡片、控件是**同一个底色**，层级只由光影区分。
    // 所以这里把 scheme/extra 里的 surface 一律压成 neo.base，
    // 原来那套"卡片比背景亮一点"的配色在拟态下会看出两个白。
    //
    // 次要文字要压深一档：#7A8093 压在 #E7EAF1 上只有 3.2:1，正文小字达不到
    // WCAG AA 的 4.5:1；拟态又没有描边帮忙分界，浅灰小字会比带边框时更难读，
    // 所以亮色取 #5F6678（4.8:1），暗色取 #A9AFBD（约 6:1）。
    val ink = if (dark) Color(0xFFE6E8EE) else Color(0xFF2A2D36)
    val ink2 = if (dark) Color(0xFFA9AFBD) else Color(0xFF5F6678)
    val primary = if (dark) PrimaryDark else PrimaryLight
    val error = if (dark) ErrorDark else ErrorLight

    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        background = neo.base,
        surface = neo.base,
        surfaceVariant = neo.sunken,
        surfaceContainer = neo.base,
        surfaceContainerHigh = neo.base,
        surfaceContainerHighest = neo.base,
        onBackground = ink,
        onSurface = ink,
        onSurfaceVariant = ink2,
        outline = if (dark) Color(0xFF3A3D45) else Color(0xFFD2D7E3),
        outlineVariant = if (dark) Color(0xFF2E3138) else Color(0xFFE2E6EE),
        primary = primary,
        // 深色的主色是浅紫，压白字只有 1.9:1；亮色的主色压深字也一样糟。
        onPrimary = if (dark) Color(0xFF17131F) else Color.White,
        primaryContainer = if (dark) Color(0xFF342C55) else Color(0xFFE2DEFF),
        onPrimaryContainer = if (dark) Color(0xFFE2DEFF) else Color(0xFF241A55),
        secondary = primary,
        onSecondary = if (dark) Color(0xFF17131F) else Color.White,
        error = error,
        onError = if (dark) Color(0xFF2A1113) else Color.White,
        errorContainer = if (dark) Color(0xFF4A2222) else Color(0xFFFBE3E1),
        onErrorContainer = error,
    )
    val extra = ExtraColors(
        card = neo.base,
        cardAlt = neo.sunken,
        // 分隔线在拟态里只能"轻轻放下"：靠影子分层之后，1dp 深线会像裂缝。
        // 0.45 的暗影色在 #E7EAF1 上约等于 #D8DDE8，够看见、不抢戏。
        hairline = neo.dark.copy(alpha = .45f),
        muted = ink2,
        success = if (dark) SuccessDark else SuccessLight,
        palette = if (dark) CoursePaletteDark else CoursePaletteLight,
        onAccent = ink,
    )

    // 系统栏图标明暗必须跟着 App 内的亮/暗走，不能只看系统深浅：
    // 用户在亮色系统里选了深色，状态栏图标仍是深色就会糊在深底上。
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
        LocalNeo provides neo,
        LocalContentColor provides ink,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = buildTypography(fontScale.scale),
            content = content,
        )
    }
}
