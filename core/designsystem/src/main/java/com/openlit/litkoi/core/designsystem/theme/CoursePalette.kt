package com.openlit.litkoi.core.designsystem.theme

import androidx.compose.ui.graphics.Color

object CoursePalette {

    val light: List<Color> = listOf(
        Color(0xFF8B7BE8),
        Color(0xFF5B8DEF),
        Color(0xFF40BE83),
        Color(0xFFE0A93C),
        Color(0xFFEE7BA8),
        Color(0xFF3FA9A0),
    )

    val dark: List<Color> = listOf(
        Color(0xFFA99BF2),
        Color(0xFF7FA8F5),
        Color(0xFF6BD3A4),
        Color(0xFFEBC168),
        Color(0xFFF39BBE),
        Color(0xFF66C4BC),
    )

    fun of(dark: Boolean): List<Color> = if (dark) this.dark else light

    //index 来自 CourseColor，两边的下标基数不同（课表页用 indexOf 的 0..999、 小组件用 slotOf 的 0..5），所以这里自己取模，不要求调用方先收敛。
    fun tint(index: Int, dark: Boolean): Color {
        val palette = of(dark)
        return palette[index.mod(palette.size)]
    }
}