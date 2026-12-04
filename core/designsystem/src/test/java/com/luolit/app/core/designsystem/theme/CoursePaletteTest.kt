package com.luolit.app.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课程色板的约定。
 *
 * 这份色板被**两个进程**共用（App 界面、桌面小组件），所以「两边算出同一个颜色」
 * 是这里最该守住的事 —— 单看某一边的代码是看不出问题的。
 */
class CoursePaletteTest {

    @Test
    fun `深浅两套长度一致`() {
        assertEquals(
            "深浅两套色板长度必须一致，否则同一个色号在深色下会换到别的色相上",
            CoursePalette.light.size,
            CoursePalette.dark.size,
        )
    }

    @Test
    fun `同一套里没有重复色`() {
        for ((name, palette) in listOf("light" to CoursePalette.light, "dark" to CoursePalette.dark)) {
            assertEquals("$name 色板里有重复颜色，两门不同的课会撞色", palette.size, palette.toSet().size)
        }
    }

    @Test
    fun `tint 对任意下标都返回色板内的颜色`() {
        val light = CoursePalette.light.toSet()
        val dark = CoursePalette.dark.toSet()
        for (index in listOf(0, 1, 5, 6, 7, 999, 1000, Int.MAX_VALUE)) {
            assertTrue("浅色下 $index 取出了色板外的颜色", CoursePalette.tint(index, dark = false) in light)
            assertTrue("深色下 $index 取出了色板外的颜色", CoursePalette.tint(index, dark = true) in dark)
        }
    }

    /**
     * 负下标不能越界。
     *
     * Kotlin 的 `%` 遇负数仍返回负数，当列表下标用会直接 `IndexOutOfBoundsException` ——
     * 而小组件崩溃在桌面上是没有 toast、没有报错弹窗的，只会静默变成「无法加载小组件」。
     */
    @Test
    fun `tint 接受负数下标`() {
        assertEquals(CoursePalette.light.last(), CoursePalette.tint(-1, dark = false))
        assertTrue(CoursePalette.tint(Int.MIN_VALUE, dark = false) in CoursePalette.light)
    }

    @Test
    fun `同一门课在深浅两套里落在同一个槽位`() {
        val course = "编译原理"
        val lightSlot = CoursePalette.light.indexOf(CoursePalette.tint(7, dark = false))
        val darkSlot = CoursePalette.dark.indexOf(CoursePalette.tint(7, dark = true))
        assertEquals("「$course」切换深浅后换到了别的色相上", lightSlot, darkSlot)
    }

    @Test
    fun `深浅两套不是同一组颜色`() {
        assertNotEquals(
            "深色板直接复用了浅色板 —— 同一个色相在深底上会发闷、压不住对比度",
            CoursePalette.light,
            CoursePalette.dark,
        )
    }

    @Test
    fun `of 按深浅返回对应那一套`() {
        assertEquals(CoursePalette.light, CoursePalette.of(dark = false))
        assertEquals(CoursePalette.dark, CoursePalette.of(dark = true))
    }

    @Test
    fun `所有颜色都不透明`() {
        // 色板本身必须是实色：透明度由使用方决定（课表页会给已下课的课降 alpha），
        // 色板自己带一层 alpha 的话两边叠起来就没法控制了。
        for (color in CoursePalette.light + CoursePalette.dark) {
            assertEquals("色板里出现了半透明色", 1f, color.alpha, 0f)
        }
    }

    @Test
    fun `色板颜色不是纯黑或纯白`() {
        val forbidden = setOf(Color.Black, Color.White)
        for (color in CoursePalette.light + CoursePalette.dark) {
            assertTrue("色板里不该出现纯黑 / 纯白", color !in forbidden)
        }
    }
}