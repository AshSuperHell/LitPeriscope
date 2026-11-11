package com.luolit.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导航排布的单元测试。
 *
 * 这一块的错误代价很高：顺序错了只是别扭，**隐错了页**会让用户找不到功能；
 * 而设置页一旦能被藏掉，界面上就再没有入口把它放回来（只能清数据）。
 * 所以纯逻辑单独测一遍，不靠真机点。
 */
class NavLayoutTest {

    private val none = NavLayout.Default

    @Test
    fun `默认排布就是枚举顺序且全部可见`() {
        assertEquals(Route.entries.toList(), none.order)
        assertEquals(Route.entries.toList(), none.visible)
        assertTrue(Route.entries.all { none.isVisible(it) })
    }

    @Test
    fun `上移一格换位且不改变长度`() {
        val moved = none.moved(Route.Week, up = true)
        assertEquals(
            listOf(Route.Week, Route.Overview, Route.Exam, Route.Grades, Route.Settings),
            moved.order,
        )
        assertEquals(moved.order.size, none.order.size)
    }

    @Test
    fun `已经在首位时上移无效`() {
        val first = none.order.first()
        assertEquals(none, none.moved(first, up = true))
        assertEquals(none, none.moved(none.order.last(), up = false))
    }

    @Test
    fun `隐藏的页面不参与导航但保留在顺序里`() {
        val hidden = none.withVisible(Route.Exam, false)
        assertFalse(hidden.isVisible(Route.Exam))
        assertFalse(hidden.visible.contains(Route.Exam))
        // 顺序里还在原位：重新显示时不用再挪一遍
        assertEquals(Route.Exam, hidden.order[2])
        assertEquals(4, hidden.visible.size)
    }

    @Test
    fun `隐藏后再显示回到原来的位置`() {
        val restored = none.withVisible(Route.Grades, false).withVisible(Route.Grades, true)
        assertEquals(none, restored)
    }

    @Test
    fun `设置页不允许隐藏`() {
        val attempt = none.withVisible(Route.Settings, false)
        assertEquals(none, attempt)
        assertTrue(attempt.isVisible(Route.Settings))
        assertFalse(attempt.canHide(Route.Settings))
        assertTrue(attempt.canHide(Route.Grades))
    }

    @Test
    fun `页码跟着可见列表走而不是枚举下标`() {
        // 把考试挪到第二格、藏掉成绩之后，「设置」的位置必然和枚举下标不同
        val layout = none.moved(Route.Exam, up = true).withVisible(Route.Grades, false)
        assertEquals(listOf(Route.Overview, Route.Exam, Route.Week, Route.Settings), layout.visible)
        assertEquals(3, layout.pageOf(Route.Settings))
        assertEquals(Route.Settings, layout.routeAt(3))
        // 藏掉的页没有位置，调用方据此拒绝跳转
        assertEquals(-1, layout.pageOf(Route.Grades))
        assertNull(layout.routeAt(9))
    }

    @Test
    fun `解析空串得到默认排布`() {
        assertEquals(NavLayout.Default, NavLayout.parse("", ""))
    }

    @Test
    fun `解析时补上没提到的页面`() {
        // 老版本存下的排布只有四页：新增的页面要自动补到末尾并默认可见
        val layout = NavLayout.parse("Week,Exam,Overview,Grades", "")
        assertEquals(Route.Settings, layout.order.last())
        assertEquals(5, layout.visible.size)
    }

    @Test
    fun `解析时丢弃认不出的名字与重复项`() {
        val layout = NavLayout.parse("Week,Ghost,Week,Overview", "")
        assertEquals(listOf(Route.Week, Route.Overview, Route.Exam, Route.Grades, Route.Settings), layout.order)
    }

    @Test
    fun `脏数据里即使写了设置页也不会被隐藏`() {
        val layout = NavLayout.parse("", "Settings,Exam")
        assertTrue(layout.isVisible(Route.Settings))
        assertFalse(layout.isVisible(Route.Exam))
    }

    @Test
    fun `编码后再解析得到同一份排布`() {
        val layout = none.moved(Route.Settings, up = true).withVisible(Route.Week, false)
        val decoded = NavLayout.parse(layout.encodeOrder(), layout.encodeHidden())
        assertEquals(layout, decoded)
    }
}
