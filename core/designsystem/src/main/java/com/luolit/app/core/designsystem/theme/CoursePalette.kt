package com.luolit.app.core.designsystem.theme

import androidx.compose.ui.graphics.Color

/**
 * 课程色板：六色，深浅各一套。
 *
 * 放在 `core:designsystem` 而不是课表页里，理由和 [LitPalette] 一样 ——
 * **它有两个消费者**：界面里的课表页（Compose）和桌面小组件（Glance）。
 *
 * 以前两边各有一份：课表页是紫 / 蓝 / 绿 / 黄 / 粉 / 青，小组件是那份从 Web 端抄来的
 * 深蓝 / 靛 / 深绿 / 棕 / 红 / 墨青。色号算法统一之后颜色仍然对不上，因为**色板本身不同** ——
 * 于是「小组件里的编译原理是墨青，点进去变成紫色」。现在只有这一份。
 *
 * 取值原则：
 * - 饱和度收着一点。色板压在卡片底上当色条用，不是标签贴纸，太艳会把标题压得看不清；
 * - 深色那套整体提亮、降饱和。同一个色相在深底上原样用会发闷，也压不住对比度。
 *
 * 选的是课表页那套（而不是小组件那套）：它是跟 Mochi 一起调的，色相分布更匀，
 * 六色之间的区分度也比原来那套高。
 */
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

    /** 按深浅取一套。 */
    fun of(dark: Boolean): List<Color> = if (dark) this.dark else light

    /**
     * 取第 [index] 号颜色。
     *
     * [index] 来自 `CourseColor`，两边的下标基数不同（课表页用 `indexOf` 的 0..999、
     * 小组件用 `slotOf` 的 0..5），所以这里自己取模，不要求调用方先收敛。
     * 用 `mod` 而不是 `%`：Kotlin 的 `%` 遇负数仍是负数，直接当列表下标会越界。
     */
    fun tint(index: Int, dark: Boolean): Color {
        val palette = of(dark)
        return palette[index.mod(palette.size)]
    }
}