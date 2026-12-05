package com.luolit.app.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import ui.feice.mochi.theme.MochiMaterials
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
 * 由 [mochiGlassMaterials] 一次装配。
 *
 * **有一个总开关 [glass]**，但它不是「主题材质」的第二处判断 —— 它只回答
 * 「用户想不想要」，`MochiGraphics.level` 回答「这台设备画不画得起」，两者是「与」。
 * 加它是因为有实测代价：本机 1440×3200 / 120Hz，滚动时 p50 从 9ms 涨到 14ms
 * （概览页），关掉之后 p99 也从 22ms 降到 12ms（课表页）。开关拨了立刻生效 ——
 * `materials` 以它为 key 重建，不是「拨了不生效」的假开关。
 *
 * 系统能力不足时库自己回落：Android 13 以下没有 AGSL，Android 12 只剩系统模糊 + 面色矩阵，
 * 再低画纯色。所以这里不需要按 `Build.VERSION` 分支。
 */
@Composable
fun LitTheme(
    darkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    glass: Boolean = true,
    /** 不跟壁纸取色时使用的主题色。 */
    seedColor: androidx.compose.ui.graphics.Color = LitSeedColor,
    content: @Composable () -> Unit,
) {
    val controller = remember(darkTheme, dynamicColor, seedColor) {
        ThemeController(
            colorSchemeMode = LitPalette(dark = darkTheme, dynamicColor = dynamicColor).toColorSchemeMode(),
            keyColor = seedColor,
            paletteStyle = PaletteStyle.Vibrant,
        )
    }
    // 与深浅无关（玻璃按背后亮度自适应），只跟开关走。
    //
    // 关掉时 `scrollEdge = null` 而不是留 `Default`：`Default` 是 Frosted —— 顶栏
    // 照样每帧模糊一次，那才是开销最大的那一处。null 等于 SolidFade，不模糊。
    val materials = remember(glass) {
        if (glass) {
            mochiGlassMaterials(scrollEdge = MochiScrollEdge.Default)
        } else {
            MochiMaterials(scrollEdge = null)
        }
    }

    MochiTheme(controller = controller, materials = materials, content = content)
}