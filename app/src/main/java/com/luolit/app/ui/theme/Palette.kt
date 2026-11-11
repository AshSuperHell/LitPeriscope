package com.luolit.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * 主题的角色化调色板。
 *
 * 一套主题 = 一个 [Palette]。新增主题只需在 [ThemeId] 里加一项、在 [paletteOf]
 * 里补一条映射，不用改 Material 的 `colorScheme(...)` 组装代码 —— 这是上一版
 * 「scheme 一份 when + extra 再一份 when」最容易写错的地方。
 */
data class Palette(
    /** 背景（页面底色） */
    val bg: Color,
    /** 背景之下的一层，用于对比块与标签 */
    val mantle: Color,
    /** 卡片/表面 */
    val surface: Color,
    /** 卡片的次级表面 */
    val surfaceAlt: Color,
    val text: Color,
    val subtext: Color,
    val outline: Color,
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val error: Color,
    val success: Color,
    val onPrimary: Color,
    /** 课程卡片色相环，按顺序循环取色 */
    val accents: List<Color>,
)

/**
 * 可选配色。
 *
 * 每套主题自带固定的深浅（[dark]），因此「亮色 / 暗色」两组是天然的划分，
 * 设置页直接按这个分组展示。跟随系统时用哪一套，由用户分别指定。
 */
enum class ThemeId(val label: String, val full: String, val dark: Boolean) {
    Latte("Latte", "Catppuccin Latte", false),
    Everforest("Everforest", "Everforest Light", false),
    Frappe("Frappé", "Catppuccin Frappé", true),
    Macchiato("Macchiato", "Catppuccin Macchiato", true),
    Mocha("Mocha", "Catppuccin Mocha", true),
    Dracula("Dracula", "Dracula", true),
    ;

    companion object {
        val lightThemes: List<ThemeId> = entries.filter { !it.dark }
        val darkThemes: List<ThemeId> = entries.filter { it.dark }

        /**
         * 按名字取主题。存量的非法值不能把用户甩到「不存在」的状态：
         * 落到同深浅组的默认项，至少不会出现深色主题配浅色文字。
         */
        fun of(name: String?, fallback: ThemeId = Latte): ThemeId =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: fallback

        /** 取亮色主题；传进来深色的名字则回落到 [Latte]。 */
        fun ofLight(name: String?): ThemeId =
            entries.firstOrNull { !it.dark && it.name.equals(name, ignoreCase = true) } ?: Latte

        /** 取暗色主题；传进来亮色的名字则回落到 [Mocha]。 */
        fun ofDark(name: String?): ThemeId =
            entries.firstOrNull { it.dark && it.name.equals(name, ignoreCase = true) } ?: Mocha
    }
}

// -- 各主题的角色映射 ------------------------------------------------------- //

private val LattePalette = Palette(
    bg = Latte.Base,
    mantle = Latte.Mantle,
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Latte.Mantle,
    text = Latte.Text,
    subtext = Latte.Subtext0,
    outline = Latte.Surface1,
    primary = Latte.Mauve,
    secondary = Latte.Blue,
    tertiary = Latte.Pink,
    error = Latte.Red,
    success = Latte.Green,
    onPrimary = Color.White,
    accents = listOf(Latte.Mauve, Latte.Blue, Latte.Green, Latte.Pink, Latte.Peach, Latte.Teal, Latte.Yellow, Latte.Red),
)

private fun catppuccinDark(
    base: Color, mantle: Color, surface0: Color, surface1: Color,
    text: Color, subtext0: Color,
    mauve: Color, blue: Color, pink: Color, red: Color,
    green: Color, peach: Color, teal: Color, yellow: Color,
) = Palette(
    bg = base,
    mantle = mantle,
    surface = surface0,
    surfaceAlt = surface1,
    text = text,
    subtext = subtext0,
    outline = surface1,
    primary = mauve,
    secondary = blue,
    tertiary = pink,
    error = red,
    success = green,
    onPrimary = base,
    accents = listOf(mauve, blue, green, pink, peach, teal, yellow, red),
)

private val FrappePalette = catppuccinDark(
    Frappe.Base, Frappe.Mantle, Frappe.Surface0, Frappe.Surface1,
    Frappe.Text, Frappe.Subtext0,
    Frappe.Mauve, Frappe.Blue, Frappe.Pink, Frappe.Red,
    Frappe.Green, Frappe.Peach, Frappe.Teal, Frappe.Yellow,
)

private val MacchiatoPalette = catppuccinDark(
    Macchiato.Base, Macchiato.Mantle, Macchiato.Surface0, Macchiato.Surface1,
    Macchiato.Text, Macchiato.Subtext0,
    Macchiato.Mauve, Macchiato.Blue, Macchiato.Pink, Macchiato.Red,
    Macchiato.Green, Macchiato.Peach, Macchiato.Teal, Macchiato.Yellow,
)

private val MochaPalette = catppuccinDark(
    Mocha.Base, Mocha.Mantle, Mocha.Surface0, Mocha.Surface1,
    Mocha.Text, Mocha.Subtext0,
    Mocha.Mauve, Mocha.Blue, Mocha.Pink, Mocha.Red,
    Mocha.Green, Mocha.Peach, Mocha.Teal, Mocha.Yellow,
)

private val DraculaPalette = Palette(
    bg = Dracula.Background,
    mantle = Dracula.Card,
    surface = Dracula.Card,
    surfaceAlt = Dracula.CardAlt,
    text = Dracula.Foreground,
    subtext = Dracula.Comment,
    outline = Dracula.Outline,
    primary = Dracula.Purple,
    secondary = Dracula.Cyan,
    tertiary = Dracula.Pink,
    error = Dracula.Red,
    success = Dracula.Green,
    onPrimary = Dracula.Background,
    accents = listOf(Dracula.Purple, Dracula.Cyan, Dracula.Pink, Dracula.Green, Dracula.Orange, Dracula.Yellow, Dracula.Red),
)

private val EverforestPalette = Palette(
    bg = Everforest.Bg0,
    mantle = Everforest.Bg2,
    surface = Everforest.Card,
    surfaceAlt = Everforest.Bg2,
    text = Everforest.Foreground,
    subtext = Everforest.Grey1,
    outline = Everforest.Bg4,
    primary = Everforest.Aqua,
    secondary = Everforest.Blue,
    tertiary = Everforest.Purple,
    error = Everforest.Red,
    // Everforest 的 Green(0xFF8DA101) 偏黄，做「成功」不够醒目，改用更正的青绿
    success = Everforest.Aqua,
    onPrimary = Color.White,
    accents = listOf(Everforest.Green, Everforest.Blue, Everforest.Purple, Everforest.Aqua, Everforest.Orange, Everforest.Yellow, Everforest.Red),
)

/** 取得主题对应的调色板。 */
fun paletteOf(id: ThemeId): Palette = when (id) {
    ThemeId.Latte -> LattePalette
    ThemeId.Everforest -> EverforestPalette
    ThemeId.Frappe -> FrappePalette
    ThemeId.Macchiato -> MacchiatoPalette
    ThemeId.Mocha -> MochaPalette
    ThemeId.Dracula -> DraculaPalette
}

/** 主题色点，供设置页画选择器用。 */
fun ThemeId.swatchColor(): Color = paletteOf(this).primary

// -- 组装 ------------------------------------------------------------------ //

/** 由角色化调色板生成 Material 3 配色，深浅两套走同一份映射。 */
fun Palette.toColorScheme(dark: Boolean): ColorScheme = if (dark) {
    darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = surfaceAlt,
        onPrimaryContainer = primary,
        secondary = secondary,
        onSecondary = onPrimary,
        tertiary = tertiary,
        background = bg,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = surfaceAlt,
        onSurfaceVariant = subtext,
        outline = outline,
        outlineVariant = surfaceAlt,
        error = error,
        errorContainer = mantle,
        onErrorContainer = error,
    )
} else {
    lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = mantle,
        onPrimaryContainer = primary,
        secondary = secondary,
        onSecondary = onPrimary,
        tertiary = tertiary,
        background = bg,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = surfaceAlt,
        onSurfaceVariant = subtext,
        outline = outline,
        outlineVariant = mantle,
        error = error,
        errorContainer = mantle,
        onErrorContainer = error,
    )
}

/** 由角色化调色板生成 Material 之外的补充色。 */
fun Palette.toExtraColors() = ExtraColors(
    card = surface,
    cardAlt = surfaceAlt,
    hairline = outline,
    muted = subtext,
    success = success,
    palette = accents,
    onAccent = onPrimary,
)
