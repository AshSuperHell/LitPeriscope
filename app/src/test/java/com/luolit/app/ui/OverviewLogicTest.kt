package com.luolit.app.ui

import com.luolit.app.data.Lesson
import com.luolit.app.data.Week
import com.luolit.app.data.WeekDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 概览页逻辑的单元测试。
 *
 * 覆盖三块：课时状态判定、学期进度计算、以及进度条触点 → 周下标的换算。
 * 这些是不依赖 Android 的纯函数，跑在 JVM 上，改 UI 时能第一时间发现算错。
 */
class OverviewLogicTest {

    private fun lesson(
        start: String,
        end: String,
        course: String = "高等数学",
        place: String = "教学楼 A101",
        startSection: Int = 1,
        endSection: Int = 2,
        date: String = "2026-11-06",
    ) = Lesson(
        date = date,
        weekday = 5,
        startTime = start,
        endTime = end,
        startSection = startSection,
        endSection = endSection,
        periods = endSection - startSection + 1,
        course = course,
        teacher = "张老师",
        place = place,
        week = 10,
    )

    private fun minute(hh: Int, mm: Int) = hh * 60 + mm

    // -- 课时状态 --------------------------------------------------------- //

    @Test
    fun `未开始是 Upcoming`() {
        val l = lesson("14:30", "16:10")
        assertEquals(LessonPhase.Upcoming, phaseOf(l, minute(13, 0)))
    }

    @Test
    fun `开始时刻算 Ongoing`() {
        val l = lesson("14:30", "16:10")
        assertEquals(LessonPhase.Ongoing, phaseOf(l, minute(14, 30)))
    }

    @Test
    fun `结束时刻仍算 Ongoing`() {
        val l = lesson("14:30", "16:10")
        assertEquals(LessonPhase.Ongoing, phaseOf(l, minute(16, 10)))
    }

    @Test
    fun `结束之后是 Done`() {
        val l = lesson("14:30", "16:10")
        assertEquals(LessonPhase.Done, phaseOf(l, minute(16, 11)))
    }

    @Test
    fun `相邻两节的边界互不重叠`() {
        val first = lesson("08:00", "09:40", course = "线代")
        val second = lesson("10:00", "11:40", course = "大物")
        // 09:40 属于第一节，09:41 到 09:59 两节都不算
        assertEquals(LessonPhase.Ongoing, phaseOf(first, minute(9, 40)))
        assertEquals(LessonPhase.Done, phaseOf(first, minute(9, 41)))
        assertEquals(LessonPhase.Upcoming, phaseOf(second, minute(9, 41)))
    }

    // -- 时间轴排序与标记 -------------------------------------------------- //

    @Test
    fun `时间轴按开始时间升序`() {
        val list = listOf(
            lesson("14:30", "16:10", course = "C"),
            lesson("08:00", "09:40", course = "A"),
            lesson("10:00", "11:40", course = "B"),
        )
        val names = timelineOf(list, minute(9, 0)).map { it.lesson.course }
        assertEquals(listOf("A", "B", "C"), names)
    }

    @Test
    fun `时间轴标记各节状态`() {
        val list = listOf(
            lesson("08:00", "09:40", course = "A"),
            lesson("10:00", "11:40", course = "B"),
            lesson("14:30", "16:10", course = "C"),
        )
        val entries = timelineOf(list, minute(10, 30))
        assertEquals(
            listOf(LessonPhase.Done, LessonPhase.Ongoing, LessonPhase.Upcoming),
            entries.map { it.phase },
        )
    }

    @Test
    fun `没课时时间轴为空且没有正在上的课`() {
        assertTrue(timelineOf(emptyList(), minute(10, 0)).isEmpty())
        assertNull(ongoingLesson(emptyList(), minute(10, 0)))
        assertNull(nextLesson(emptyList(), minute(10, 0)))
    }

    @Test
    fun `下一节取的是还没开始的第一节`() {
        val list = listOf(
            lesson("08:00", "09:40", course = "A"),
            lesson("10:00", "11:40", course = "B"),
        )
        assertEquals("B", nextLesson(list, minute(9, 50))?.course)
        assertNull(nextLesson(list, minute(12, 0)))
    }

    // -- 相对时间文案 ------------------------------------------------------- //

    @Test
    fun `相对时间分钟与小时分流`() {
        assertEquals("25 分钟后", deltaLabel(minute(14, 0), minute(13, 35)))
        assertEquals("1 小时后", deltaLabel(minute(14, 0), minute(13, 0)))
        assertEquals("1 小时 30 分后", deltaLabel(minute(14, 30), minute(13, 0)))
        assertEquals("即将开始", deltaLabel(minute(13, 0), minute(13, 0)))
        assertEquals("即将开始", deltaLabel(minute(12, 0), minute(13, 0)))
    }

    // -- 顶部结论 ----------------------------------------------------------- //

    @Test
    fun `正在上课时结论给出剩余分钟`() {
        val list = listOf(lesson("14:30", "16:10", course = "编译原理", place = "九都 B203"))
        val head = headlineOf(list, minute(15, 30))
        assertTrue(head.title.contains("正在上课"))
        assertTrue(head.title.contains("编译原理"))
        assertTrue(head.detail.contains("还有 40 分钟下课"))
    }

    @Test
    fun `下一节时结论给出相对时间`() {
        val list = listOf(lesson("14:30", "16:10", course = "操作系统"))
        val head = headlineOf(list, minute(13, 50))
        assertTrue(head.title.contains("下一节"))
        assertTrue(head.detail.contains("40 分钟后"))
    }

    @Test
    fun `全部上完与整天没课是两种结论`() {
        val done = headlineOf(listOf(lesson("08:00", "09:40")), minute(18, 0))
        assertEquals("今天的课已上完", done.title)
        assertEquals(1, done.tone)

        val none = headlineOf(emptyList(), minute(10, 0))
        assertEquals("今天没有课", none.title)
        assertEquals(2, none.tone)
    }

    // -- 学期进度 ----------------------------------------------------------- //

    private fun week(no: Int, monday: String) = Week(
        no = no,
        monday = monday,
        sunday = LocalDate.parse(monday).plusDays(6).toString(),
        days = (0 until 7).map { i ->
            WeekDay(LocalDate.parse(monday).plusDays(i.toLong()).toString(), i + 1)
        },
        lessons = emptyList(),
    )

    private fun sampleWeeks(count: Int = 20, firstMonday: String = "2026-09-07"): List<Week> {
        val start = LocalDate.parse(firstMonday)
        return (1..count).map { week(it, start.plusWeeks((it - 1).toLong()).toString()) }
    }

    @Test
    fun `空课表没有学期进度`() {
        assertNull(semesterProgress(emptyList(), 1, LocalDate.parse("2026-11-06")))
    }

    @Test
    fun `按教务周序号定位当前周`() {
        val weeks = sampleWeeks(20)
        val p = semesterProgress(weeks, 9, LocalDate.parse("2026-11-06"))!!
        assertEquals(8, p.index)
        assertEquals(9, p.currentNo)
        assertEquals(20, p.total)
        assertEquals(45, p.percent)
        assertEquals(9, p.elapsedWeeks)
    }

    @Test
    fun `周序号失配时退回按今天日期匹配`() {
        val weeks = sampleWeeks(20)
        // 2026-10-05 落在第 5 周（周一 2026-09-07 + 4 周）
        val p = semesterProgress(weeks, 0, LocalDate.parse("2026-10-05"))!!
        assertEquals(4, p.index)
        assertEquals(5, p.currentNo)
    }

    @Test
    fun `完全对不上时落到第一周`() {
        val weeks = sampleWeeks(20)
        val p = semesterProgress(weeks, 0, LocalDate.parse("2030-01-01"))!!
        assertEquals(0, p.index)
        assertEquals(5, p.percent)
    }

    @Test
    fun `进度百分比落在 1 到 100 之间`() {
        val weeks = sampleWeeks(20)
        val first = semesterProgress(weeks, 1, LocalDate.parse("2026-09-07"))!!
        val last = semesterProgress(weeks, 20, LocalDate.parse("2026-09-07"))!!
        assertEquals(5, first.percent)
        assertEquals(100, last.percent)
    }

    @Test
    fun `进度首尾日期取整学期的首尾`() {
        val weeks = sampleWeeks(20)
        val p = semesterProgress(weeks, 3, LocalDate.parse("2026-09-07"))!!
        assertEquals("2026-09-07", p.firstDate)
        // 第 20 周周日 = 2026-09-07 + 19 周 + 6 天
        assertEquals("2027-01-24", p.lastDate)
    }

    @Test
    fun `进度文案含学期名与百分比`() {
        assertEquals("2026-2027 学年第一学期 · 已过 45%", progressLabel("2026-2027 学年第一学期", 45))
        assertEquals("本学期 · 已过 10%", progressLabel("", 10))
    }

    // -- 进度条触点换算 ------------------------------------------------------ //

    @Test
    fun `触点换算到合法周下标`() {
        assertEquals(0, indexAt(0f, 700f, 20))
        assertEquals(0, indexAt(17f, 700f, 20))
        assertEquals(10, indexAt(368f, 700f, 20))
        assertEquals(19, indexAt(699f, 700f, 20))
    }

    @Test
    fun `触点越界时夹紧`() {
        assertEquals(0, indexAt(-50f, 700f, 20))
        assertEquals(19, indexAt(5000f, 700f, 20))
    }

    @Test
    fun `宽度或周数非法时返回 null`() {
        assertNull(indexAt(10f, 0f, 20))
        assertNull(indexAt(10f, 700f, 0))
    }

    // -- 时钟文案 ----------------------------------------------------------- //

    @Test
    fun `时钟文案补零`() {
        assertEquals("8:05", clockLabel(minute(8, 5)))
        assertEquals("14:30", clockLabel(minute(14, 30)))
        assertEquals("0:00", clockLabel(0))
    }
}
