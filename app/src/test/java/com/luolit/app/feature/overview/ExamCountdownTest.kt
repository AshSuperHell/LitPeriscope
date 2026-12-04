package com.luolit.app.feature.overview

import com.luolit.app.core.model.Exam
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 概览页考试倒计时的取数规则。
 *
 * 这张卡的价值全在「还剩几天」上，选错一条比不显示更糟：
 * 考完的场次还挂着、今天的考完了不说、或者顺序乱了，都会让人误判。
 */
class ExamCountdownTest {

    private val today = LocalDate.of(2026, 11, 10)

    private fun exam(
        date: String,
        start: String = "09:00",
        end: String = "11:00",
        course: String = "数据结构",
        note: String = "",
    ) = Exam(
        date = date,
        startTime = start,
        endTime = end,
        course = course,
        place = "XD415",
        note = note,
    )

    @Test
    fun `一场考试都没有时返回空`() {
        assertTrue(upcomingExams(emptyList(), today, now = 8 * 60).isEmpty())
    }

    @Test
    fun `已经过去的考试不再倒计时`() {
        val out = upcomingExams(listOf(exam("2026-11-09")), today, now = 8 * 60)
        assertTrue(out.isEmpty())
    }

    @Test
    fun `今天已经考完的那场不出现`() {
        // 11:00 结束，此刻 20:00 —— 考完了就该消失，而不是显示「今天」
        val out = upcomingExams(listOf(exam("2026-11-10")), today, now = 20 * 60)
        assertTrue(out.isEmpty())
    }

    @Test
    fun `今天还没开考的那场算今天`() {
        val out = upcomingExams(listOf(exam("2026-11-10")), today, now = 7 * 60)
        assertEquals(1, out.size)
        assertEquals(0, out.single().daysAhead)
        assertFalse(out.single().running(7 * 60))
    }

    @Test
    fun `今天正在考的那场标记为进行中`() {
        val out = upcomingExams(listOf(exam("2026-11-10")), today, now = 10 * 60)
        assertTrue(out.single().running(10 * 60))
    }

    @Test
    fun `天数按自然日计算`() {
        val out = upcomingExams(listOf(exam("2026-12-20")), today, now = 8 * 60)
        assertEquals(40, out.single().daysAhead)
    }

    @Test
    fun `跨年的考试也算得对`() {
        val out = upcomingExams(listOf(exam("2027-01-05")), today, now = 8 * 60)
        assertEquals(56, out.single().daysAhead)
    }

    @Test
    fun `按日期与开始时刻排序`() {
        val out = upcomingExams(
            listOf(
                exam("2026-12-20", start = "14:00", course = "概率论"),
                exam("2026-11-12", start = "14:00", course = "大学英语"),
                exam("2026-11-12", start = "09:00", course = "高等数学"),
            ),
            today,
            now = 8 * 60,
        )
        assertEquals(listOf("高等数学", "大学英语", "概率论"), out.map { it.exam.course })
    }

    @Test
    fun `默认只取最近三场`() {
        val exams = (11..18).map { day -> exam("2026-11-%02d".format(day), course = "课$day") }
        assertEquals(3, upcomingExams(exams, today, now = 8 * 60).size)
    }

    @Test
    fun `日期解析不了的脏记录被跳过且不影响其他`() {
        val out = upcomingExams(
            listOf(exam(""), exam("日期未知"), exam("2026-11-12")),
            today,
            now = 8 * 60,
        )
        assertEquals(1, out.size)
        assertEquals("2026-11-12", out.single().exam.date)
    }

    @Test
    fun `备注不影响倒计时取数`() {
        val out = upcomingExams(listOf(exam("2026-11-12", note = "补考")), today, now = 8 * 60)
        assertEquals("补考", out.single().exam.note)
    }
}
