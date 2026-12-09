package com.luolit.app.core.data.jw

import com.luolit.app.core.model.Exam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 考试时间重叠检测。
 *
 * 存在的理由：`sameSlot` 只认「开始时刻完全相同」，09:00 与 09:30 不算同一场，
 * 于是两条时间重叠的考试会并排留在列表里，概览的「下一场考试」按开始时间排，
 * 用户可能跑去错的那场。手敲考试最容易犯这个错（改了时间忘了改另一条）。
 */
class ManualExamOverlapTest {

    private fun exam(
        course: String,
        date: String = "2026-12-24",
        start: String = "09:00",
        end: String = "11:00",
        id: String = "",
    ) = Exam(
        date = date,
        startTime = start,
        endTime = end,
        course = course,
        place = "X1",
        manual = true,
        id = id,
    )

    @Test
    fun `时间有交集就算重叠`() {
        val a = exam("TEST", start = "09:00", end = "11:00")
        val b = exam("TEST", start = "09:30", end = "11:30")

        assertTrue("09:00-11:00 与 09:30-11:30 确实撞了", ManualExam.overlaps(a, listOf(b)).isNotEmpty())
        assertTrue(ManualExam.overlaps(b, listOf(a)).isNotEmpty())
    }

    @Test
    fun `首尾相接不算重叠`() {
        val a = exam("A", start = "09:00", end = "11:00")
        val b = exam("B", start = "11:00", end = "12:00")

        assertTrue("11:00 结束、11:00 开始，中间没有重叠", ManualExam.overlaps(a, listOf(b)).isEmpty())
    }

    @Test
    fun `完全包含也算重叠`() {
        val wide = exam("Wide", start = "08:00", end = "12:00")
        val narrow = exam("Narrow", start = "09:00", end = "10:00")

        assertEquals(1, ManualExam.overlaps(wide, listOf(narrow)).size)
    }

    @Test
    fun `不同日期不算重叠`() {
        val a = exam("A", date = "2026-12-24")
        val b = exam("B", date = "2026-12-25")

        assertTrue(ManualExam.overlaps(a, listOf(b)).isEmpty())
    }

    @Test
    fun `时间待定的考试不参与判断`() {
        // 截图里 TEST 与「算法设计与分析」都是「时间待定」，它们不该被判成重叠
        val pending = exam("待定", start = "", end = "")
        val normal = exam("正常", start = "09:00", end = "11:00")

        assertTrue("待定那条自己没有可比的时间", ManualExam.overlaps(pending, listOf(normal)).isEmpty())
        assertTrue("正常那条也不该和待定的比", ManualExam.overlaps(normal, listOf(pending)).isEmpty())
    }

    @Test
    fun `编辑自己时不能和自己比`() {
        val me = exam("TEST", start = "09:00", end = "11:00", id = "m1")
        val other = exam("OTHER", start = "09:00", end = "11:00", id = "m2")

        val hits = ManualExam.overlaps(me, listOf(me, other), excludeId = me.id)

        assertEquals("只该撞上另一条", 1, hits.size)
        assertEquals("m2", hits.single().id)
    }

    @Test
    fun `整份列表里找出所有重叠的考试`() {
        val a = exam("A", start = "09:00", end = "11:00", id = "m1")
        val b = exam("B", start = "10:00", end = "12:00", id = "m2")
        val c = exam("C", start = "14:00", end = "16:00", id = "m3")

        val hit = ManualExam.overlapsIn(listOf(a, b, c)).map { it.course }

        assertEquals("A 和 B 互相重叠，C 独自一场", listOf("A", "B"), hit)
    }

    @Test
    fun `同一时刻的重复记录也算重叠`() {
        // 并集可能把两台设备各录的同一场拼成两条（id 不同），必须报出来
        val a = exam("数据结构", start = "09:00", end = "11:00", id = "m1")
        val b = exam("数据结构", start = "09:00", end = "11:00", id = "m2")

        assertFalse(ManualExam.overlapsIn(listOf(a, b)).isEmpty())
    }

    @Test
    fun `结束时间不晚于开始时间时不判重叠`() {
        // validate() 已经拦掉这种数据，但存量脏数据不能让检测崩或误报
        val broken = exam("Broken", start = "11:00", end = "09:00")
        val normal = exam("Normal", start = "09:00", end = "12:00")

        assertTrue(ManualExam.overlaps(broken, listOf(normal)).isEmpty())
    }
}
