package com.luolit.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 各主题的原始色板。
 *
 * 这里只放「官方调色板里有什么」，不做任何语义映射 —— 角色映射统一在
 * [Palette] 里完成，避免新增主题时到处改 `when` 分支。
 * 色值均取自各主题官方仓库，改动前请对照上游，不要凭感觉调。
 */

// -- Catppuccin ---------------------------------------------------------- //
// 官方 palette.json：base / mantle / crust / surface0-2 / overlay0-2 / text / subtext / accents

internal object Latte {
    val Base = Color(0xFFEFF1F5)
    val Mantle = Color(0xFFE6E9EF)
    val Crust = Color(0xFFDCE0E8)
    val Surface0 = Color(0xFFCCD0DA)
    val Surface1 = Color(0xFFBCC0CC)
    val Surface2 = Color(0xFFACB0BE)
    val Overlay0 = Color(0xFF9CA0B0)
    val Text = Color(0xFF4C4F69)
    val Subtext0 = Color(0xFF6C6F85)
    val Pink = Color(0xFFEA76CB)
    val Mauve = Color(0xFF8839EF)
    val Red = Color(0xFFD20F39)
    val Peach = Color(0xFFFE640B)
    val Yellow = Color(0xFFDF8E1D)
    val Green = Color(0xFF40A02B)
    val Teal = Color(0xFF179299)
    val Blue = Color(0xFF1E66F5)
}

internal object Frappe {
    val Base = Color(0xFF303446)
    val Mantle = Color(0xFF292C3C)
    val Surface0 = Color(0xFF414559)
    val Surface1 = Color(0xFF51576D)
    val Overlay0 = Color(0xFF737994)
    val Text = Color(0xFFC6D0F5)
    val Subtext0 = Color(0xFFA5ADCE)
    val Pink = Color(0xFFF4B8E4)
    val Mauve = Color(0xFFCA9EE6)
    val Red = Color(0xFFE78284)
    val Peach = Color(0xFFEF9F76)
    val Yellow = Color(0xFFE5C890)
    val Green = Color(0xFFA6D189)
    val Teal = Color(0xFF81C8BE)
    val Blue = Color(0xFF8CAAEE)
}

internal object Macchiato {
    val Base = Color(0xFF24273A)
    val Mantle = Color(0xFF1E2030)
    val Surface0 = Color(0xFF363A4F)
    val Surface1 = Color(0xFF494D64)
    val Overlay0 = Color(0xFF6E738D)
    val Text = Color(0xFFCAD3F5)
    val Subtext0 = Color(0xFFA5ADCB)
    val Pink = Color(0xFFF5BDE6)
    val Mauve = Color(0xFFC6A0F6)
    val Red = Color(0xFFED8796)
    val Peach = Color(0xFFF5A97F)
    val Yellow = Color(0xFFEED49F)
    val Green = Color(0xFFA6DA95)
    val Teal = Color(0xFF8BD5CA)
    val Blue = Color(0xFF8AADF4)
}

internal object Mocha {
    val Base = Color(0xFF1E1E2E)
    val Mantle = Color(0xFF181825)
    val Surface0 = Color(0xFF313244)
    val Surface1 = Color(0xFF45475A)
    val Overlay0 = Color(0xFF6C7086)
    val Text = Color(0xFFCDD6F4)
    val Subtext0 = Color(0xFFA6ADC8)
    val Pink = Color(0xFFF5C2E7)
    val Mauve = Color(0xFFCBA6F7)
    val Red = Color(0xFFF38BA8)
    val Peach = Color(0xFFFAB387)
    val Yellow = Color(0xFFF9E2AF)
    val Green = Color(0xFFA6E3A1)
    val Teal = Color(0xFF94E2D5)
    val Blue = Color(0xFF89B4FA)
}

// -- Dracula ------------------------------------------------------------- //

internal object Dracula {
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

    /** Dracula 官方没有「卡片」层级，用背景与 CurrentLine 之间插一档。 */
    val Card = Color(0xFF2E3040)
    val CardAlt = Color(0xFF383B4D)
    val Outline = Color(0xFF55597A)
}

// -- Everforest (Light, Medium) ------------------------------------------ //

internal object Everforest {
    val Bg0 = Color(0xFFFDF6E3)
    val Bg2 = Color(0xFFEFEBD4)
    val Bg3 = Color(0xFFE6E2CC)
    val Bg4 = Color(0xFFE0DCC7)
    val Foreground = Color(0xFF5C6A72)
    val Grey1 = Color(0xFF939F91)
    val Red = Color(0xFFF85552)
    val Orange = Color(0xFFF57D26)
    val Yellow = Color(0xFFDFA000)
    val Green = Color(0xFF8DA101)
    val Aqua = Color(0xFF35A77C)
    val Blue = Color(0xFF3A94C5)
    val Purple = Color(0xFFDF69BA)

    /** 比 Bg0 更亮的浮层色，用于卡片与背景拉开层次。 */
    val Card = Color(0xFFFFFDF5)
}
