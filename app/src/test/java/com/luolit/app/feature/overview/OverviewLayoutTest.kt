package com.luolit.app.feature.overview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 概览卡片排布的单元测试。
 *
 * 核心是「至少留一张」：顺序错只是别扭，但「卡片全被藏掉」会让首页变成
 * 一张白纸 —— 用户看到的像是加载失败，而不是自己关的。所以这条规则必须在
 * 逻辑层就钉死，不能只靠 UI 不给开关。
 */
class OverviewLayoutTest {

    private val none = OverviewLayout.Default

    @Test
    fun `默认排布就是枚举顺序且全部可见`() {
        assertEquals(OverviewSection.entries.toList(), none.order)
        assertEquals(OverviewSection.entries.toList(), none.visible)
        assertTrue(OverviewSection.entries.all { none.isVisible(it) })
    }

    @Test
    fun `上移一格换位且不改变长度`() {
        val moved = none.moved(OverviewSection.Semester, up = true)
        assertEquals(
            listOf(
                OverviewSection.Timeline,
                OverviewSection.Card,
                OverviewSection.Power,
                OverviewSection.Bath,
                OverviewSection.Checkin,
                OverviewSection.Exams,
                OverviewSection.Semester,
                OverviewSection.Homework,
                OverviewSection.ThisWeek,
            ),
            moved.order,
        )
        assertEquals(none.order.size, moved.order.size)
    }

    @Test
    fun `已经在首尾时继续移动无效`() {
        assertEquals(none, none.moved(none.order.first(), up = true))
        assertEquals(none, none.moved(none.order.last(), up = false))
    }

    @Test
    fun `隐藏的卡不渲染但保留在顺序里`() {
        val hidden = none.withVisible(OverviewSection.Exams, false)
        assertFalse(hidden.isVisible(OverviewSection.Exams))
        assertFalse(hidden.visible.contains(OverviewSection.Exams))
        // 顺序里还在原位：重新打开时不用再挪一遍
        assertEquals(OverviewSection.Exams, hidden.order[5])
        assertEquals(OverviewSection.entries.size - 1, hidden.visible.size)
    }

    @Test
    fun `隐藏后再显示回到原来的位置`() {
        val restored = none
            .withVisible(OverviewSection.Card, false)
            .withVisible(OverviewSection.Card, true)
        assertEquals(none, restored)
    }

    @Test
    fun `最后一张卡不允许隐藏`() {
        val onlyOne = none
            .withVisible(OverviewSection.Timeline, false)
            .withVisible(OverviewSection.Card, false)
            .withVisible(OverviewSection.Bath, false)
            .withVisible(OverviewSection.Checkin, false)
            .withVisible(OverviewSection.Exams, false)
            .withVisible(OverviewSection.Homework, false)
            .withVisible(OverviewSection.Semester, false)
            .withVisible(OverviewSection.ThisWeek, false)

        // 只剩「寝室电费」一张，它的开关该变成「固定」标
        assertEquals(listOf(OverviewSection.Power), onlyOne.visible)
        assertFalse(onlyOne.canHide(OverviewSection.Power))
        assertEquals(onlyOne, onlyOne.withVisible(OverviewSection.Power, false))
        // 已经藏起来的仍可打开
        assertTrue(onlyOne.canHide(OverviewSection.Exams))
        assertEquals(2, onlyOne.withVisible(OverviewSection.Exams, true).visible.size)
    }

    @Test
    fun `解析空串得到默认排布`() {
        assertEquals(OverviewLayout.Default, OverviewLayout.parse("", ""))
    }

    @Test
    fun `解析时补上没提到的区块`() {
        // 老版本只存了前四张：新增的区块要自动补到末尾并可见
        val layout = OverviewLayout.parse("Timeline,Exams,Card,Semester", "")
        assertEquals(OverviewSection.Power, layout.order[4])
        assertEquals(OverviewSection.Bath, layout.order[5])
        assertEquals(OverviewSection.Checkin, layout.order[6])
        assertEquals(OverviewSection.Homework, layout.order[7])
        assertEquals(OverviewSection.ThisWeek, layout.order[8])
        assertEquals(OverviewSection.entries.size, layout.visible.size)
    }

    @Test
    fun `旧偏好里的 Grades 迁成 Power`() {
        // 电费卡改名前的枚举名还存留在老用户的偏好里：顺序与显隐都要跟过来，
        // 否则升级后这张卡的排布会悄悄重置。
        val layout = OverviewLayout.parse(
            order = "Timeline,Card,Grades,Bath,Checkin,Exams,Semester,ThisWeek",
            hidden = "Grades",
        )
        assertEquals(OverviewSection.Power, layout.order[2])
        assertFalse(layout.isVisible(OverviewSection.Power))
        assertFalse(layout.encodeOrder().contains("Grades"))
    }

    @Test
    fun `解析时丢弃认不出的名字与重复项`() {
        val layout = OverviewLayout.parse("Semester,Ghost,Semester,Timeline", "")
        assertEquals(
            listOf(
                OverviewSection.Semester,
                OverviewSection.Timeline,
                OverviewSection.Card,
                OverviewSection.Power,
                OverviewSection.Bath,
                OverviewSection.Checkin,
                OverviewSection.Exams,
                OverviewSection.Homework,
                OverviewSection.ThisWeek,
            ),
            layout.order,
        )
    }

    @Test
    fun `脏数据把卡全藏了也回落默认`() {
        val layout = OverviewLayout.parse(
            "",
            OverviewSection.entries.joinToString(",") { it.name },
        )
        assertEquals(OverviewLayout.Default, layout)
        assertTrue(layout.visible.isNotEmpty())
    }

    @Test
    fun `编码后再解析得到同一份排布`() {
        val layout = none
            .moved(OverviewSection.Power, up = true)
            .withVisible(OverviewSection.Card, false)
        val decoded = OverviewLayout.parse(layout.encodeOrder(), layout.encodeHidden())
        assertEquals(layout, decoded)
    }
}
