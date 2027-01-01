package com.openlit.litkoi.feature.settings

import com.openlit.litkoi.model.NavPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

//这里守的是用户关不掉不该关的页：概览与课表是标签栏的底座，关掉之后用户连「页面设置」都进不去（设置从页面右上角推入），只能重装。
class PageLayoutTest {

    @Test
    fun `默认五页全显示`() {
        assertEquals(
            listOf(
                NavPage.Overview, NavPage.Schedule, NavPage.Exams,
                NavPage.Grades, NavPage.Campus,
            ),
            PageLayout.Default.visible,
        )
    }

    @Test
    fun `概览与课表关不掉`() {
        listOf(NavPage.Overview, NavPage.Schedule).forEach { page ->
            assertFalse("${page.label} 不该能被关掉", page.canHide)
            val next = PageLayout.Default.withVisible(page, false)
            assertTrue("${page.label} 的关闭请求必须被挡回", next.isVisible(page))
        }
    }

    @Test
    fun `其余页面可以关掉再打开`() {
        val hidden = PageLayout.Default.withVisible(NavPage.Exams, false)
        assertFalse(hidden.isVisible(NavPage.Exams))
        assertEquals(4, hidden.visible.size)

        val shown = hidden.withVisible(NavPage.Exams, true)
        assertTrue(shown.isVisible(NavPage.Exams))
        assertEquals(PageLayout.Default, shown)
    }

    @Test
    fun `关掉之后标签栏至少还剩两页`() {
        //把所有能关的都关掉，剩下必须正好是概览 + 课表
        var layout = PageLayout.Default
        NavPage.entries.filter { it.canHide }.forEach { layout = layout.withVisible(it, false) }
        assertEquals(listOf(NavPage.Overview, NavPage.Schedule), layout.visible)
    }

    @Test
    fun `解析认不出的名字直接丢掉`() {
        val layout = PageLayout.parse("exams,不存在的页,grades")
        assertFalse(layout.isVisible(NavPage.Exams))
        assertFalse(layout.isVisible(NavPage.Grades))
        assertTrue(layout.isVisible(NavPage.Campus))
    }

    @Test
    fun `解析时强制放出不可关闭的页`() {
        val layout = PageLayout.parse("overview,schedule,exams")
        assertTrue("概览必须被放出来", layout.isVisible(NavPage.Overview))
        assertTrue("课表必须被放出来", layout.isVisible(NavPage.Schedule))
        assertFalse(layout.isVisible(NavPage.Exams))
    }

    @Test
    fun `空串等于全部显示`() {
        assertEquals(PageLayout.Default, PageLayout.parse(""))
    }

    @Test
    fun `存的是 key 不是下标`() {
        assertEquals("exams,grades", PageLayout.Default
            .withVisible(NavPage.Exams, false)
            .withVisible(NavPage.Grades, false)
            .encode())
        val hidden = PageLayout.Default.withVisible(NavPage.Campus, false)
        assertEquals(hidden, PageLayout.parse(hidden.encode()))
    }
}
