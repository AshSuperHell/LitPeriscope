package com.luolit.app.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.theme.ColorSchemeMode
import ui.feice.mochi.theme.MochiColorScheme
import ui.feice.mochi.theme.PaletteStyle
import ui.feice.mochi.theme.ThemeController
import ui.feice.mochi.theme.darkColorScheme
import ui.feice.mochi.theme.lightColorScheme

/** 洛理蓝：默认种子色，也是主题色预设里的第一项。 */
val LitSeedColor = Color(0xFF4659C7)

/**
 * 设置页的主题色预设。
 *
 * 第一项是品牌洛理蓝，其余取自 Mochi 挑过的那组种子色（色相铺开、明度彩度都适合生成
 * TonalSpot 配色）。不放更多：一排色块的目标是「几秒钟挑一个」，不是调色板软件。
 */
val LitSeedColors: ImmutableList<Color> = persistentListOf(
    LitSeedColor,
    Color(0xFF2B6A5A),
    Color(0xFF3C7D8C),
    Color(0xFF4A6FA5),
    Color(0xFF6750A4),
    Color(0xFFB0507A),
    Color(0xFFD97757),
    Color(0xFFC08A2B),
    Color(0xFF5E8C31),
    Color(0xFF8C5A3C),
    Color(0xFF6B6B7B),
)

/** 应用的配色偏好：深浅 + 是否动态取色 + 固定配色时的种子色。 */
data class LitPalette(
    val dark: Boolean,
    val dynamicColor: Boolean,
    /** 关闭动态取色时使用的种子色。动态取色时由系统壁纸决定，这里不参与。 */
    val seed: Color = LitSeedColor,
)

/**
 * 把外观偏好翻成 Mochi 的配色模式。
 *
 * 抽出来是因为**同一个映射有两个消费者**：界面里的 [LitTheme]，和桌面小组件。
 * 小组件跑在 `RemoteViews` 上，没有 Compose 运行时，拿不到 `MochiTheme.colorScheme`，
 * 只能自己算一份。两边若各写一遍映射，早晚会出现「App 换了主题、桌面没跟上」。
 */
fun LitPalette.toColorSchemeMode(): ColorSchemeMode = when {
    dynamicColor && dark -> ColorSchemeMode.MonetDark
    dynamicColor -> ColorSchemeMode.MonetLight
    dark -> ColorSchemeMode.Dark
    else -> ColorSchemeMode.Light
}

/**
 * 在**非 Composable 环境**里算出这套偏好对应的 Mochi 配色。
 *
 * 桌面小组件用：Glance 的 `ColorProvider` 要么吃资源 id、要么吃颜色值，
 * 而 Mochi 的配色是运行时从种子色生成的，没有对应的资源 id。
 * 这里生成同一份配色再交出去，小组件与界面就是同一套颜色。
 *
 * 代价是**动态取色（Monet）两边的种子色不同**：界面的 Monet 取系统壁纸，
 * 小组件拿不到（`ThemeController` 要 Context 与系统取色接口），这里固定用
 * 应用选的 [seed]。所以开了动态取色时，桌面会稳定落在用户选的主题色，不会跟壁纸走 ——
 * 这是刻意的取舍：桌面卡片本来就该是品牌色，跟着壁纸变反而认不出是哪个 App。
 */
fun LitPalette.toMochiColorScheme(): MochiColorScheme =
    if (dark) darkColorScheme(seed, PaletteStyle.TonalSpot) else
        lightColorScheme(seed, PaletteStyle.TonalSpot)

/** `Color.toArgb()` 的短名字，读「转成 Int」时比长名清楚。 */
internal fun Color.argb(): Int = toArgb()