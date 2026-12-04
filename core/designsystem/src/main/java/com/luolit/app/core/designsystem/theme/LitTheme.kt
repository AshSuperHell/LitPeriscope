package com.luolit.app.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import ui.feice.mochi.theme.MochiScrollEdge
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.PaletteStyle
import ui.feice.mochi.theme.ThemeController
import ui.feice.mochi.theme.mochiGlassMaterials

/**
 * 应用唯一主题入口。
 *
 * 视觉、字阶、形状、动效和组件全部由 Mochi 提供；这里只负责把应用的外观偏好
 * 映射成 Mochi 的配色模式，不再维护第二套 Material3 主题。
 *
 * 映射本身在 [toColorSchemeMode] —— 桌面小组件也要用同一份，不能各写一遍。
 *
 * ## 液态玻璃
 *
 * 栏（标签栏、顶栏）、栏里的控件、菜单、警告框、面板都用 Mochi 的液态玻璃，
 * 由 [mochiGlassMaterials] 一次装配。**这里不提供开关**：玻璃要不要画由主题材质决定，
 * 画不画得起由 `MochiGraphics.level` 决定 —— 再加一个开关就成了没人负责的第三处判断
 * （参见「没有消费方的偏好不许做成开关」那条约定）。
 *
 * 系统能力不足时库自己回落：Android 13 以下没有 AGSL，Android 12 只剩系统模糊 + 面色矩阵，
 * 再低画纯色。所以这里不需要按 `Build.VERSION` 分支。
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
    // 材质与深浅无关（玻璃按背后亮度自适应），所以没有 key，不随主题切换重建
    val materials = remember {
        mochiGlassMaterials(scrollEdge = MochiScrollEdge.Default)
    }

    MochiTheme(controller = controller, materials = materials, content = content)
}