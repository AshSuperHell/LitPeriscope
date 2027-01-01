package com.openlit.litkoi.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import ui.feice.mochi.theme.LocalMochiContentMaxWidth
import ui.feice.mochi.theme.MochiGlass
import ui.feice.mochi.theme.MochiGlassStyle
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.PaletteStyle
import ui.feice.mochi.theme.ThemeController
import ui.feice.mochi.theme.defaultTextStyles
import ui.feice.mochi.theme.mochiGlassMaterials
import ui.feice.mochi.theme.withSerifDisplay

//映射本身在 toColorSchemeMode，桌面小组件也要用同一份，不能各写一遍。
//系统能力不足时库自己回落：Android 13 以下没有 AGSL，Android 12 只剩系统模糊 + 面色矩阵，再低画纯色。
@Composable
fun LitTheme(
    darkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    glass: Boolean = true,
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
    //adaptive=false 避免 PixelCopy 回读；scrollEdge=null 避免每帧整屏模糊；sheet=null 避免大面积离屏模糊掉帧。
    val materials = remember(glass) {
        if (glass) {
            mochiGlassMaterials(
                glass = LitRegularGlass,
                menu = LitThickGlass,
                scrollEdge = null,
            ).copy(sheet = null)
        } else {
            MochiMaterials(scrollEdge = null)
        }
    }

    //保持平板全宽正文，避免 Mochi 0.5.10 默认收成 640dp 居中。
    CompositionLocalProvider(LocalMochiContentMaxWidth provides Dp.Infinity) {
        MochiTheme(
            controller = controller,
            textStyles = defaultTextStyles().withSerifDisplay(),
            materials = materials,
            content = content,
        )
    }
}

private val LitRegularGlass = MochiGlass(
    style = MochiGlassStyle.Regular,
    adaptive = false,
)

private val LitThickGlass = MochiGlass(
    style = MochiGlassStyle.Thick,
    adaptive = false,
)