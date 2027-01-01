package com.openlit.litkoi.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import ui.feice.mochi.theme.ColorSchemeMode
import ui.feice.mochi.theme.MochiColorScheme
import ui.feice.mochi.theme.PaletteStyle
import ui.feice.mochi.theme.ThemeController
import ui.feice.mochi.theme.darkColorScheme
import ui.feice.mochi.theme.lightColorScheme

val LitSeedColor = Color(0xFF4659C7)

data class LitPalette(
    val dark: Boolean,
    val dynamicColor: Boolean,
    val seed: Long = 0L,
) {
    val seedColor: Color get() = if (seed == 0L) LitSeedColor else Color(seed)
}

//小组件跑在 RemoteViews 上，没有 Compose 运行时，拿不到 MochiTheme.colorScheme，只能自己算一份。
fun LitPalette.toColorSchemeMode(): ColorSchemeMode = when {
    dynamicColor && dark -> ColorSchemeMode.MonetDark
    dynamicColor -> ColorSchemeMode.MonetLight
    dark -> ColorSchemeMode.Dark
    else -> ColorSchemeMode.Light
}

fun LitPalette.toMochiColorScheme(): MochiColorScheme =
    if (dark) darkColorScheme(seedColor, PaletteStyle.Vibrant) else
        lightColorScheme(seedColor, PaletteStyle.Vibrant)

internal fun Color.argb(): Int = toArgb()