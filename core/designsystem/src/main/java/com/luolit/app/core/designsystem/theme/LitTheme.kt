package com.luolit.app.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.PaletteStyle
import ui.feice.mochi.theme.ThemeController

/**
 * 应用唯一主题入口。
 *
 * 视觉、字阶、形状、动效和组件全部由 Mochi 提供；这里只负责把应用的外观偏好
 * 映射成 Mochi 的配色模式，不再维护第二套 Material3 主题。
 *
 * 映射本身在 [toColorSchemeMode] —— 桌面小组件也要用同一份，不能各写一遍。
 */
@Composable
fun LitTheme(
    darkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val controller = remember(darkTheme, dynamicColor) {
        ThemeController(
            colorSchemeMode = LitPalette(dark = darkTheme, dynamicColor = dynamicColor).toColorSchemeMode(),
            keyColor = LitSeedColor,
            paletteStyle = PaletteStyle.TonalSpot,
        )
    }

    MochiTheme(controller = controller, content = content)
}