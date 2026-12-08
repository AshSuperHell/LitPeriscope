package com.luolit.app.core.data.core

import com.luolit.app.core.model.Exam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.luolit.app.core.data.jw.ManualExam

/**
 * 手动添加考试的纯逻辑。
 *
 * 这一组守的是「用户手敲的数据必须能存下去」：教务只有公共课考试，
 * 专业课考次全靠这里录入，校验太松会存进一条打不开的脏数据，
 * 太严又会在格式上反复卡人。
 */
class ManualExamTest {

    // -- 校验 -------------------------------------------------------------- //

    @Test
    fun `完整填写时可以保存`() {
        assertNull(ManualExam.validate("数据结构", "2026-01-08", "09:00", "11:00"))
    }

    @Test
    fun `课程名为空不能保存`() {
        assertEquals("课程名不能为空", ManualExam.validate("  ", "2026-01-08", "09:00", "11:00"))
    }

    @Test
    fun `日期不合格给出格式提示`() {
        val msg = ManualExam.validate("数据结构", "2026/01/08", "09:00", "11:00")
        assertNotNull(msg)
        assertTrue(msg!!.contains("日期"))
    }

    @Test
    fun `时间不合格指出是哪一端`() {
        assertTrue(ManualExam.validate("课", "2026-01-08", "25:00", "11:00")!!.contains("开始"))
        assertTrue(ManualExam.validate("课", "2026-01-08", "09:00", "11:70")!!.contains("结束"))
    }

    @Test
    fun `结束时间必须晚于开始时间`() {
        assertNotNull(ManualExam.validate("课", "2026-01-08", "11:00", "09:00"))
        // 相等也不行：一场零分钟的考试没有意义
        assertNotNull(ManualExam.validate("课", "2026-01-08", "09:00", "09:00"))
    }

    @Test
    fun `开始和结束都可以待定`() {
        assertNull(ManualExam.validate("课", "2026-01-08", "", ""))
        assertNull(ManualExam.validate("课", "2026-01-08", "09:00", ""))
        assertNull(ManualExam.validate("课", "2026-01-08", "", "11:00"))
    }

    // -- 时间归一 ---------------------------------------------------------- //

    @Test
    fun `常见时间写法都能归一`() {
        assertEquals("09:00", ManualExam.normalizeTime("09:00"))
        assertEquals("09:00", ManualExam.normalizeTime("9:00"))
        assertEquals("09:00", ManualExam.normalizeTime("0900"))
        assertEquals("09:00", ManualExam.normalizeTime("900"))
        assertEquals("14:30", ManualExam.normalizeTime("14：30"))
        assertEquals("08:05", ManualExam.normalizeTime(" 8:5 "))
    }

    @Test
    fun `非法时间返回 null`() {
        assertNull(ManualExam.normalizeTime(""))
        assertNull(ManualExam.normalizeTime("24:00"))
        assertNull(ManualExam.normalizeTime("09:60"))
        assertNull(ManualExam.normalizeTime("9"))
        assertNull(ManualExam.normalizeTime("morning"))
        assertNull(ManualExam.normalizeTime("09:00:00"))
    }

    // -- 草稿 → 存储模型 ---------------------------------------------------- //

    @Test
    fun `保存时把随手输入的时间收成标准写法`() {
        val exam = ManualExam.toExam(
            course = " 数据结构 ",
            date = "2026-01-08",
            startTime = "900",
            endTime = "11:00",
            place = "",
            seat = "12",
        )
        assertEquals("数据结构", exam.course)
        assertEquals("09:00", exam.startTime)
        assertEquals("11:00", exam.endTime)
        assertEquals("待定", exam.place)
        assertEquals("座位 12", exam.seat)
        assertTrue(exam.manual)
        assertTrue(exam.id.isNotBlank())
    }

    @Test
    fun `座位号已经带前缀时不会重复拼`() {
        val exam = ManualExam.toExam("课", "2026-01-08", "09:00", "11:00", seat = "座位 8")
        assertEquals("座位 8", exam.seat)
    }

    @Test
    fun `编辑已有记录时保留原 id`() {
        val first = ManualExam.toExam("课", "2026-01-08", "09:00", "11:00")
        val edited = ManualExam.toExam("课", "2026-01-09", "10:00", "12:00", id = first.id)
        assertEquals(first.id, edited.id)
    }

    @Test
    fun `学期代码两种写法都归一后再存`() {
        // 教务里 `202601` 与 `2026-2027-1` 是同一个学期，存成两种写法会分到两组去
        assertEquals(
            "2026-2027-S1",
            ManualExam.toExam("课", "2026-11-20", "09:00", "11:00", term = "202601").term,
        )
        assertEquals(
            "2026-2027-S1",
            ManualExam.toExam("课", "2026-11-20", "09:00", "11:00", term = "2026-2027-1").term,
        )
    }

    // -- 与教务考次合并 ----------------------------------------------------- //

    private fun fetched(course: String, date: String, start: String, place: String = "XA101") = Exam(
        date = date,
        startTime = start,
        endTime = "11:00",
        course = course,
        place = place,
        seat = "座位 3",
        term = "2026-2027-S1",
    )

    @Test
    fun `手动记录与教务考次合并后按时间排序`() {
        val merged = ManualExam.merge(
            fetched = listOf(fetched("大学英语", "2026-01-12", "14:30")),
            manual = listOf(ManualExam.toExam("数据结构", "2026-01-08", "09:00", "11:00")),
        )
        assertEquals(2, merged.size)
        assertEquals(listOf("数据结构", "大学英语"), merged.map { it.course })
    }

    @Test
    fun `同一场考试以教务为准不留两条`() {
        val school = fetched("高等数学", "2026-01-05", "09:00")
        val mine = ManualExam.toExam("高等数学", "2026-01-05", "0900", "11:00")
        val merged = ManualExam.merge(listOf(school), listOf(mine))
        assertEquals(1, merged.size)
        assertFalse("冲突时应保留教务那条（带考场与座位）", merged.single().manual)
        assertEquals("XA101", merged.single().place)
    }

    @Test
    fun `同一天不同时刻的同一门课是两个考次`() {
        val merged = ManualExam.merge(
            fetched = listOf(fetched("高等数学", "2026-01-05", "09:00")),
            manual = listOf(ManualExam.toExam("高等数学", "2026-01-05", "14:30", "16:10")),
        )
        assertEquals(2, merged.size)
    }

    @Test
    fun `同一门课的两场手写考试都要留下`() {
        // 教务只发一条；用户自己记的期中与补考是同一天同一时刻（补考名单常这样排），
        // 这是两条独立记录，不能被对方吞掉
        val school = fetched("高等数学", "2026-01-05", "09:00")
        val mid = ManualExam.toExam("高等数学", "2026-02-20", "09:00", "11:00", note = "补考")
        val retake = ManualExam.toExam("高等数学", "2026-02-20", "09:00", "11:00", note = "重修")
        val merged = ManualExam.merge(listOf(school), listOf(mid, retake))
        assertEquals(3, merged.size)
        assertEquals(listOf("补考", "重修"), merged.filter { it.manual }.map { it.note })
    }

    @Test
    fun `两场课程时间完全相同的手写记录也不会互相覆盖`() {
        val a = ManualExam.toExam("Python核心编程", "2026-11-17", "09:00", "11:00", note = "理论")
        val b = ManualExam.toExam("Python核心编程", "2026-11-17", "09:00", "11:00", note = "上机")
        val merged = ManualExam.merge(emptyList(), listOf(a, b))
        assertEquals(2, merged.size)
        assertTrue(merged.map { it.id }.toSet().size == 2)
    }

    @Test
    fun `备注随记录一起存下并限制长度`() {
        val exam = ManualExam.toExam("数据结构", "2026-01-08", "09:00", "11:00", note = "  期末  ")
        assertEquals("期末", exam.note)
        assertEquals(8, ManualExam.toExam("课", "2026-01-08", "09:00", "11:00", note = "一二三四五六七八九十").note.length)
    }

    @Test
    fun `两边都为空时合并结果为空`() {
        assertTrue(ManualExam.merge(emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun `纯手动记录也能正常合并`() {
        val merged = ManualExam.merge(
            fetched = emptyList(),
            manual = listOf(
                ManualExam.toExam("编译原理", "2026-01-20", "14:30", "16:10"),
                ManualExam.toExam("操作系统", "2026-01-15", "09:00", "11:00"),
            ),
        )
        assertEquals(listOf("操作系统", "编译原理"), merged.map { it.course })
        assertTrue(merged.all { it.manual })
    }
}
