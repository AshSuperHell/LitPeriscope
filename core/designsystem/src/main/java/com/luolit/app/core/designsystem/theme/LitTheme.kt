package com.luolit.app.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import ui.feice.mochi.theme.ColorSchemeMode
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.PaletteStyle
import ui.feice.mochi.theme.ThemeController

/** 洛理蓝，作为关闭动态取色时的种子色。 */
private val LitSeedColor = Color(0xFF4659C7)

/**
 * 应用唯一主题入口。
 *
 * 视觉、字阶、形状、动效和组件全部由 Mochi 提供；这里只负责把应用的外观偏好
 * 映射成 Mochi 的配色模式，不再维护第二套 Material3 主题。
 */
@Composable
fun LitTheme(
    darkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val controller = remember(darkTheme, dynamicColor) {
        ThemeController(
            colorSchemeMode = when {
                dynamicColor && darkTheme -> ColorSchemeMode.MonetDark
                dynamicColor -> ColorSchemeMode.MonetLight
                darkTheme -> ColorSchemeMode.Dark
                else -> ColorSchemeMode.Light
            },
            keyColor = LitSeedColor,
            paletteStyle = PaletteStyle.TonalSpot,
        )
    }

    MochiTheme(controller = controller, content = content)
}
