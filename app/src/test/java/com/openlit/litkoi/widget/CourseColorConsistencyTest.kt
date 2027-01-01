package com.openlit.litkoi.widget

import com.openlit.litkoi.core.designsystem.theme.CoursePalette
import com.openlit.litkoi.core.model.CourseColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

//放在 app 模块是因为只有这里同时依赖 core:model（色号）和 core:designsystem（色板）。
class CourseColorConsistencyTest {

    @Test
    fun `色板长度与 CourseColor 声明的槽位数一致`() {
        assertEquals(
            "CourseColor.PALETTE_SIZE 和实际色板长度对不上，slotOf 会算出用不到的下标",
            CourseColor.PALETTE_SIZE,
            CoursePalette.light.size,
        )
        assertEquals(CourseColor.PALETTE_SIZE, CoursePalette.dark.size)
    }

    @Test
    fun `小组件的课程色号与课表页指向同一种颜色`() {
        val courses = listOf("编译原理", "高等数学", "大学英语", "大学物理", "数据结构", "体育")
        for (course in courses) {
            val fromSchedule = CoursePalette.tint(CourseColor.indexOf(course), dark = false)
            val fromWidget = CoursePalette.tint(WidgetRows.courseTone(course) - 1, dark = false)
            assertEquals("「$course」在课表页和桌面小组件上颜色不同", fromSchedule, fromWidget)
        }
    }

    @Test
    fun `小组件的课程色号与课表页在深色下也一致`() {
        val courses = listOf("编译原理", "高等数学", "大学英语")
        for (course in courses) {
            val fromSchedule = CoursePalette.tint(CourseColor.indexOf(course), dark = true)
            val fromWidget = CoursePalette.tint(WidgetRows.courseTone(course) - 1, dark = true)
            assertEquals("「$course」在深色下两边颜色不同", fromSchedule, fromWidget)
        }
    }

    @Test
    fun `小组件色号始终是可用的列表下标`() {
        val inputs = listOf("编译原理", "", "a", "🎓", "很长的课程名字用于测试溢出情况")
        for (input in inputs) {
            val tone = WidgetRows.courseTone(input)
            assertTrue("「$input」的色号 $tone 不在 1..6", tone in 1..CourseColor.PALETTE_SIZE)
            assertTrue(tone - 1 in CoursePalette.light.indices)
        }
    }
}