package com.luolit.app.feature.overview

import com.luolit.app.core.model.Lesson
import com.luolit.app.core.model.Week
import com.luolit.app.core.model.WeekDay
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
        // 剩余时间放在右侧徽标里，不再拼在第二行末尾（那样会被省略号吃掉）
        assertEquals("还剩 40 分", head.badge)
        // 第二行只留时间与地点
        assertTrue(head.detail.contains("14:30–16:10"))
        assertTrue(head.detail.contains("九都 B203"))
    }

    @Test
    fun `剩余时间跨过一小时换一种说法`() {
        assertEquals("还剩 40 分", remainingLabel(40))
        assertEquals("还剩 1 小时 5 分", remainingLabel(65))
        assertEquals("还剩 2 小时", remainingLabel(120))
        assertEquals("即将下课", remainingLabel(0))
        assertEquals("即将下课", remainingLabel(-3))
    }

    @Test
    fun `下一节时结论给出相对时间`() {
        val list = listOf(lesson("14:30", "16:10", course = "操作系统"))
        val head = headlineOf(list, minute(13, 50))
        assertTrue(head.title.contains("下一节"))
        assertEquals("40 分钟后", head.badge)
        assertTrue(head.detail.contains("14:30–16:10"))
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
    fun `按今天日期优先定位当前周`() {
        val weeks = sampleWeeks(20)
        // 教务在周六就提前把 currentNo 切到下一周（10），但今天 11-06（周五）
        // 实际还在第 9 周（周一 11-02 ~ 周日 11-08）。必须按日期定位，不能跳变。
        val p = semesterProgress(weeks, 10, LocalDate.parse("2026-11-06"))!!
        assertEquals(8, p.index)
        assertEquals("周末还没过完，周次不能跳到第 10 周", 9, p.currentNo)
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
        // 按日期定位：学期第一天 → 第 1 周；最后一天 → 第 20 周
        val first = semesterProgress(weeks, 1, LocalDate.parse("2026-09-07"))!!
        val last = semesterProgress(weeks, 1, LocalDate.parse("2027-01-24"))!!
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

    // -- 每周课量 → 竖条高度 -------------------------------------------------- //

    /** 按给定课量造几周，用来验证高度比例的折算。 */
    private fun loadsOf(vararg counts: Int): List<WeekLoad> {
        val start = LocalDate.parse("2026-09-07")
        val weeks = counts.mapIndexed { i, n ->
            val monday = start.plusWeeks(i.toLong()).toString()
            week(i + 1, monday).copy(
                lessons = List(n) { lesson("08:00", "09:40", date = monday) },
            )
        }
        return weekLoads(weeks)
    }

    @Test
    fun `空课表没有周课量`() {
        assertTrue(weekLoads(emptyList()).isEmpty())
    }

    @Test
    fun `最忙的一周占满高度 最闲的一周留一小截`() {
        val loads = loadsOf(22, 26, 24)
        assertEquals(22, loads[0].lessons)
        assertEquals(0.18f, loads[0].ratio, 1e-4f)
        assertEquals(1f, loads[1].ratio, 1e-4f)
    }

    @Test
    fun `中间课量按比例插值`() {
        // 课量 20 / 25 / 30 → 0.18 / 0.59 / 1.00
        val loads = loadsOf(20, 25, 30)
        assertEquals(0.18f, loads[0].ratio, 1e-4f)
        assertEquals(0.59f, loads[1].ratio, 1e-4f)
        assertEquals(1f, loads[2].ratio, 1e-4f)
    }

    @Test
    fun `没课的那周也留刻度不消失`() {
        val loads = loadsOf(0, 24)
        assertEquals(0, loads[0].lessons)
        assertTrue("没课的一周仍需可见的一小截", loads[0].ratio > 0f)
        assertEquals(1f, loads[1].ratio, 1e-4f)
    }

    @Test
    fun `全学期课量一致时竖条等高`() {
        val loads = loadsOf(24, 24, 24, 24)
        assertTrue(loads.all { it.ratio == 1f })
    }

    @Test
    fun `单周课表也能给出高度`() {
        val loads = loadsOf(18)
        assertEquals(1, loads.size)
        assertEquals(1f, loads[0].ratio, 1e-4f)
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

    // -- 课表时间范围（不能硬裁 8:00–18:00）--------------------------------- //

    @Test
    fun `没课时使用默认作息范围`() {
        val b = dayBoundsOf(emptyList())
        assertEquals(minute(8, 0), b.startMinute)
        assertEquals(minute(18, 10), b.endMinute)
    }

    @Test
    fun `晚于 18 点的课不会被裁掉`() {
        val night = lesson("19:00", "20:40", course = "夜间实验")
        val b = dayBoundsOf(listOf(night))
        assertTrue("结束时间必须覆盖到 20:40 之后", b.endMinute > minute(20, 40))
        // 该课完整落在范围内，且占满整段课程时长
        val span = b.fractionOf(night.endMinute) - b.fractionOf(night.startMinute)
        val expected = (night.endMinute - night.startMinute).toFloat() / b.totalMinutes
        assertEquals(expected, span, 1e-4f)
        assertTrue(b.fractionOf(night.startMinute) > 0f)
        assertTrue(b.fractionOf(night.endMinute) < 1f)
    }

    @Test
    fun `早于 8 点的课不会被裁掉`() {
        val early = lesson("07:00", "08:40", course = "晨读")
        val b = dayBoundsOf(listOf(early))
        assertTrue("开始时间必须早于 07:00", b.startMinute < minute(7, 0))
        // 课程起点落在范围内部而不是被夹到 0
        assertTrue(b.fractionOf(early.startMinute) > 0f)
        val span = b.fractionOf(early.endMinute) - b.fractionOf(early.startMinute)
        val expected = (early.endMinute - early.startMinute).toFloat() / b.totalMinutes
        assertEquals(expected, span, 1e-4f)
    }

    @Test
    fun `22 点的晚课同样能完整落入范围`() {
        val late = lesson("22:00", "23:30", course = "深夜课")
        val b = dayBoundsOf(listOf(late))
        assertTrue(b.endMinute >= minute(23, 30))
        // 不能被裁到边界上
        assertTrue(b.fractionOf(late.startMinute) > 0f)
        assertTrue(b.fractionOf(late.endMinute) < 1f)
    }

    @Test
    fun `刻度只列出范围内的整点`() {
        val b = DayBounds(minute(7, 40), minute(19, 20))
        val marks = b.hourMarks()
        assertEquals(minute(8, 0), marks.first())
        assertEquals(minute(19, 0), marks.last())
        assertTrue(marks.none { it < b.startMinute || it > b.endMinute })
    }

    @Test
    fun `极窄范围不会产生除零`() {
        val zero = DayBounds(minute(8, 0), minute(8, 0))
        assertEquals(0f, zero.fractionOf(minute(8, 0)))
        assertEquals(0f, zero.fractionOf(minute(12, 0)))
        // 范围为零时只有起点这一刻有效，不应死循环或抛异常
        assertTrue(zero.hourMarks().size <= 1)

        val inverted = DayBounds(minute(10, 0), minute(9, 0))
        assertEquals(0f, inverted.fractionOf(minute(9, 30)))
        assertTrue(inverted.hourMarks().isEmpty())
    }

    // -- 空档压缩：午休不能撑出大片空白 ------------------------------------- //

    @Test
    fun `午休大空档被标记为折叠`() {
        val bounds = DayBounds(minute(8, 0), minute(18, 0))
        val lessons = listOf(
            lesson("08:00", "09:40", course = "A"),
            lesson("10:00", "11:30", course = "B"),
            lesson("14:30", "16:10", course = "C"),
        )
        val slots = timeSlotsOf(bounds, lessons)
        val noon = slots.firstOrNull { it.from == minute(11, 30) && it.to == minute(14, 30) }
        assertTrue("应该切出 11:30–14:30 这一段", noon != null)
        assertTrue("午休超过 40 分钟，应被折叠", noon!!.collapsed)
    }

    @Test
    fun `短空档不折叠`() {
        val bounds = DayBounds(minute(8, 0), minute(12, 0))
        val lessons = listOf(
            lesson("08:00", "09:40", course = "A"),
            lesson("09:50", "11:30", course = "B"),
        )
        val slots = timeSlotsOf(bounds, lessons)
        val gap = slots.firstOrNull { it.from == minute(9, 40) && it.to == minute(9, 50) }
        assertTrue("10 分钟空档不该折叠", gap != null && !gap.collapsed)
    }

    @Test
    fun `重叠课程不会切出负数空档`() {
        val bounds = DayBounds(minute(8, 0), minute(12, 0))
        val lessons = listOf(
            lesson("08:00", "10:00", course = "A"),
            lesson("09:00", "11:00", course = "B"),
        )
        val slots = timeSlotsOf(bounds, lessons)
        assertTrue(slots.all { it.to > it.from })
        // 两节课重叠应合并成一段
        assertEquals(1, slots.count { !it.collapsed && it.from < minute(11, 0) && it.to > minute(9, 0) })
    }

    @Test
    fun `折叠后时间轴长度显著缩短`() {
        val bounds = DayBounds(minute(8, 0), minute(18, 0))
        val lessons = listOf(
            lesson("08:00", "11:30", course = "A"),
            lesson("14:30", "18:00", course = "B"),
        )
        val slots = timeSlotsOf(bounds, lessons)
        val layout = TimelineLayout(slots)
        // 上午 3.5h + 下午 3.5h = 420 分钟有课，真空间是 180 分钟；折叠后应接近「只有课时长」
        assertTrue(
            "折叠后有效长度应接近只算课时，实际 ${layout.effectiveMinutes}",
            layout.effectiveMinutes < 460,
        )
        assertTrue("折叠必须真的缩短，实际 ${layout.effectiveMinutes}", layout.effectiveMinutes < bounds.totalMinutes)
        // 但仍要覆盖全部课程，不能把课吃掉
        assertTrue(layout.fractionOf(minute(8, 0)) < 0.01f)
        assertTrue(layout.fractionOf(minute(18, 0)) > 0.99f)
    }

    @Test
    fun `折叠区内不画刻度`() {
        val bounds = DayBounds(minute(8, 0), minute(18, 0))
        val lessons = listOf(
            lesson("08:00", "11:30", course = "A"),
            lesson("14:30", "18:00", course = "B"),
        )
        val layout = TimelineLayout(timeSlotsOf(bounds, lessons))
        assertTrue("12 点落在午休里，不该画刻度", layout.isCollapsedAt(minute(12, 0)))
        assertTrue("下午有课，15 点应该画刻度", !layout.isCollapsedAt(minute(15, 0)))
    }

    @Test
    fun `空课表时布局不崩`() {
        val bounds = DayBounds(minute(8, 0), minute(18, 0))
        val layout = TimelineLayout(timeSlotsOf(bounds, emptyList()))
        assertEquals(0f, layout.fractionOf(minute(8, 0)))
        assertTrue(layout.effectiveMinutes > 0)
    }

    // -- 今日课程导航轴：空档不占行，FREE 跟着「现在」走 --------------------- //

    private fun axisLesson(start: String, end: String, course: String = "课") =
        lesson(start, end, course = course)

    @Test
    fun `轴上的节点永远只有课程和现在两类`() {
        val lessons = listOf(
            axisLesson("08:00", "09:40", "A"),
            axisLesson("10:00", "11:40", "B"),
            axisLesson("14:30", "16:10", "C"),
        )
        val axis = todayAxis(lessons, minute(12, 30))
        // 午休（11:40–14:30）不该单独成行，所以节点数 = 3 节课 + 1 个现在
        assertEquals(4, axis.size)
        assertEquals(1, axis.count { it is AxisNode.NowNode })
        assertEquals(3, axis.count { it is AxisNode.LessonNode })
    }

    @Test
    fun `午休时现在插在午休之后那节课之前`() {
        val lessons = listOf(
            axisLesson("08:00", "09:40", "A"),
            axisLesson("14:30", "16:10", "C"),
        )
        val axis = todayAxis(lessons, minute(12, 30))
        // 顺序应为：A 课 → 现在 → C 课
        assertTrue(axis[0] is AxisNode.LessonNode)
        assertTrue(axis[1] is AxisNode.NowNode)
        assertTrue(axis[2] is AxisNode.LessonNode)
    }

    @Test
    fun `午休时现在标记为空闲`() {
        val lessons = listOf(
            axisLesson("08:00", "09:40", "A"),
            axisLesson("14:30", "16:10", "C"),
        )
        val axis = todayAxis(lessons, minute(12, 30))
        val now = axis.filterIsInstance<AxisNode.NowNode>().single()
        assertTrue("12:30 没课，应标记为 FREE", now.free)
    }

    @Test
    fun `正在上课时不再单独插一行现在`() {
        val lessons = listOf(
            axisLesson("10:00", "11:40", "B"),
            axisLesson("14:30", "16:10", "C"),
        )
        val axis = todayAxis(lessons, minute(10, 35))
        // 之前「现在」按时间顺序插在这节课之后，看起来像「这节课已经下课了」。
        // 上课中只保留课程节点，此刻由那节课自身承载。
        assertEquals(2, axis.size)
        assertEquals(0, axis.count { it is AxisNode.NowNode })
        val ongoing = axis.first() as AxisNode.LessonNode
        assertEquals(LessonPhase.Ongoing, ongoing.entry.phase)
    }

    @Test
    fun `课间仍保留一行现在`() {
        val lessons = listOf(
            axisLesson("10:00", "11:40", "B"),
            axisLesson("14:30", "16:10", "C"),
        )
        val axis = todayAxis(lessons, minute(12, 0))
        val now = axis.filterIsInstance<AxisNode.NowNode>().single()
        assertTrue(now.free)
        // A 课已结束 → 现在 → C 课
        assertEquals(1, axis.indexOfFirst { it is AxisNode.NowNode })
    }

    @Test
    fun `课上完之后现在在最后且标记空闲`() {
        val lessons = listOf(
            axisLesson("08:00", "09:40", "A"),
            axisLesson("14:30", "16:10", "C"),
        )
        val axis = todayAxis(lessons, minute(18, 0))
        // 现在应为最后一个节点
        assertTrue(axis.last() is AxisNode.NowNode)
        assertTrue((axis.last() as AxisNode.NowNode).free)
        // 且中间没有额外的空档节点
        assertEquals(3, axis.size)
    }

    @Test
    fun `上课前现在在最前且标记空闲`() {
        val lessons = listOf(axisLesson("14:30", "16:10", "C"))
        val axis = todayAxis(lessons, minute(9, 0))
        assertTrue(axis.first() is AxisNode.NowNode)
        assertTrue((axis.first() as AxisNode.NowNode).free)
    }

    @Test
    fun `今天没课时只有现在一个节点`() {
        val axis = todayAxis(emptyList(), minute(12, 0))
        assertEquals(1, axis.size)
        val now = axis.single() as AxisNode.NowNode
        assertTrue(now.free)
    }

    @Test
    fun `紧挨着的两节课之间不产生空档节点`() {
        val lessons = listOf(
            axisLesson("08:00", "09:40", "A"),
            axisLesson("09:50", "11:30", "B"),
        )
        val axis = todayAxis(lessons, minute(9, 45))
        // A 课、现在、B 课，没有额外的空档行
        assertEquals(3, axis.size)
        assertTrue(axis[1] is AxisNode.NowNode)
        assertTrue((axis[1] as AxisNode.NowNode).free)
    }

    @Test
    fun `轴上的时刻按时间升序`() {
        val lessons = listOf(
            axisLesson("08:00", "09:40", "A"),
            axisLesson("14:30", "16:10", "C"),
        )
        val axis = todayAxis(lessons, minute(12, 30))
        val minutes = axis.map { node ->
            when (node) {
                is AxisNode.LessonNode -> node.entry.lesson.startMinute
                is AxisNode.NowNode -> node.atMinute
            }
        }
        assertEquals(minutes.sorted(), minutes)
    }

    // -- 课表纵向缩放：按文字行数自动决定高度 ------------------------------ //

    @Test
    fun `课程卡高度按课程名加地点两行计算`() {
        val withPlace = lesson("08:00", "09:40", place = "开元校区 XD415")
        val withoutPlace = lesson("08:00", "09:40", place = "")
        assertTrue(
            "有地点时卡片要更高",
            cardHeightFor(withPlace) > cardHeightFor(withoutPlace),
        )
    }

    @Test
    fun `最短的课也能装下两行文字`() {
        // 1 大节 100 分钟是最短常见课时
        val shortest = lesson("08:00", "09:40", place = "开元校区 XD415")
        val scale = autoScale(listOf(shortest))
        val slotHeight = (shortest.endMinute - shortest.startMinute) * scale
        assertTrue(
            "时间槽高度 ${slotHeight}dp 必须装得下卡片 ${cardHeightFor(shortest)}dp",
            slotHeight >= cardHeightFor(shortest),
        )
    }

    @Test
    fun `缩放系数随最短课时自动放大`() {
        val normal = listOf(lesson("08:00", "09:40", place = "开元校区 XD415"))
        val veryShort = listOf(lesson("08:00", "08:45", place = "开元校区 XD415"))
        assertTrue(
            "课时越短，需要的缩放系数越大",
            autoScale(veryShort) > autoScale(normal),
        )
    }

    @Test
    fun `缩放系数有上下限`() {
        // 极端短的课不会把整张表拉成无限长
        val tiny = listOf(lesson("08:00", "08:10", place = "开元校区 XD415"))
        assertTrue(autoScale(tiny) <= 2.6f)
        // 没有课时至少保持基准比例
        assertEquals(1.0f, autoScale(emptyList()), 1e-4f)
    }

    @Test
    fun `所有课程在自动缩放下都能装下文字`() {
        val lessons = listOf(
            lesson("08:00", "09:40", course = "A", place = "开元校区 XD415"),
            lesson("10:00", "11:40", course = "B", place = "开元校区 XC207"),
            lesson("14:30", "16:10", course = "C", place = "开元校区 XA1"),
            lesson("16:30", "18:10", course = "D", place = "开元校区 XB517"),
        )
        val scale = autoScale(lessons)
        lessons.forEach { l ->
            val slotHeight = (l.endMinute - l.startMinute) * scale
            assertTrue(
                "${l.course} 的槽高 ${slotHeight} 应不小于卡片需求 ${cardHeightFor(l)}",
                slotHeight >= cardHeightFor(l) - 0.01f,
            )
        }
    }

    // -- 地点统一两行渲染 --------------------------------------------------- //

    @Test
    fun `地点按校区和教室号拆成两行`() {
        assertEquals(listOf("开元校区", "XD415"), placePartsOf("开元校区 XD415").lines)
        assertEquals(listOf("开元校区", "XA1"), placePartsOf("开元校区 XA1").lines)
        assertEquals(listOf("开元校区", "XB517"), placePartsOf("开元校区 XB517").lines)
    }

    @Test
    fun `短教室号与长教室号行数一致`() {
        // 之前交给 Text 自动换行：XA1 一行装得下，XD415 要折行，导致卡片参差不齐
        val short = placePartsOf("开元校区 XA1").lines
        val long = placePartsOf("开元校区 XD415").lines
        assertEquals(
            "无论教室号长短，行数必须一致",
            long.size,
            short.size,
        )
        assertEquals(2, short.size)
    }

    @Test
    fun `没有空格的地点保持单行`() {
        assertEquals(listOf("地点待定"), placePartsOf("地点待定").lines)
        assertEquals(listOf("XG201"), placePartsOf("XG201").lines)
    }

    @Test
    fun `空地点返回空列表`() {
        assertTrue(placePartsOf("").lines.isEmpty())
        assertTrue(placePartsOf("   ").lines.isEmpty())
    }

    @Test
    fun `所有带校区的课程卡片文字块高度一致`() {
        val places = listOf(
            "开元校区 XD415",
            "开元校区 XA1",
            "开元校区 XC207",
            "开元校区 XB517",
        )
        val heights = places.map { cardHeightFor(lesson("08:00", "09:40", place = it)) }
        assertEquals(1, heights.distinct().size)
    }

    // -- 地点拆分的兜底策略 ------------------------------------------------- //

    @Test
    fun `按第一个空格拆校区与教室`() {
        val p = placePartsOf("开元校区 XD415")
        assertEquals("开元校区", p.campus)
        assertEquals("XD415", p.room)
    }

    @Test
    fun `教室名自身含空格时仍能正确拆出校区`() {
        // 取第一个空格，保证「校区 教室 编号」这类写法也能拆对
        val p = placePartsOf("开元校区 实验楼 XD415")
        assertEquals("开元校区", p.campus)
        assertEquals("实验楼 XD415", p.room)
    }

    @Test
    fun `没有空格时按校区后缀词兜底拆分`() {
        val p = placePartsOf("开元校区XD415")
        assertEquals("开元校区", p.campus)
        assertEquals("XD415", p.room)
    }

    @Test
    fun `学院后缀同样能识别`() {
        val p = placePartsOf("机械学院B203")
        assertEquals("机械学院", p.campus)
        assertEquals("B203", p.room)
    }

    @Test
    fun `完全识别不出时整串当教室不丢信息`() {
        val p = placePartsOf("XG201")
        assertEquals("", p.campus)
        assertEquals("XG201", p.room)
        assertEquals(listOf("XG201"), p.lines)
    }

    @Test
    fun `只有校区时也能显示`() {
        val p = placePartsOf("开元校区")
        assertEquals("开元校区", p.campus)
        assertEquals("", p.room)
        assertEquals(listOf("开元校区"), p.lines)
    }

    @Test
    fun `空地点不产生任何行`() {
        assertTrue(placePartsOf("").lines.isEmpty())
        assertTrue(placePartsOf("   ").lines.isEmpty())
    }

    @Test
    fun `带校区的各种写法都能拆成两行`() {
        listOf(
            "开元校区 XD415",
            "开元校区 XA1",
            "开元校区XD507",
            "开元校区 XB517",
        ).forEach { place ->
            val lines = placePartsOf(place).lines
            assertEquals("$place 应拆成两行", 2, lines.size)
        }
    }

    // -- 学期标签简写：学年必须是「起-止」两年 ----------------------------- //

    @Test
    fun `学期简写保留完整学年区间`() {
        // 2026-2027 学年第一学期 → 2026-2027-S1
        assertEquals("2026-2027-S1", shortTermLabel("2026-2027 学年第一学期"))
        assertEquals("2026-2027-S2", shortTermLabel("2026-2027 学年第二学期"))
    }

    @Test
    fun `学期简写不能只显示单个年份`() {
        val label = shortTermLabel("2026-2027 学年第一学期")
        // 必须同时含起始年与结束年
        assertTrue("必须保留 2026", label.contains("2026"))
        assertTrue("必须保留 2027", label.contains("2027"))
    }

    @Test
    fun `各种学年分隔符都能识别`() {
        assertEquals("2025-2026-S1", shortTermLabel("2025-2026学年第一学期"))
        assertEquals("2025-2026-S2", shortTermLabel("2025–2026 学年第二学期"))
    }

    @Test
    fun `上学期下学期写法也能识别`() {
        assertEquals("2026-2027-S1", shortTermLabel("2026-2027 学年上学期"))
        assertEquals("2026-2027-S2", shortTermLabel("2026-2027 学年下学期"))
    }

    @Test
    fun `识别不出的学期原样返回不丢信息`() {
        assertEquals("未知学期", shortTermLabel("未知学期"))
        assertEquals("", shortTermLabel(""))
    }

    // -- 下次上课：FREE 状态下要展示的内容 ---------------------------------- //

    private fun weekWith(no: Int, monday: String, lessons: List<Lesson>): Week {
        val start = LocalDate.parse(monday)
        return Week(
            no = no,
            monday = monday,
            sunday = start.plusDays(6).toString(),
            days = (0 until 7).map { i -> WeekDay(start.plusDays(i.toLong()).toString(), i + 1) },
            lessons = lessons,
        )
    }

    @Test
    fun `今天的课上完后下次落在明天`() {
        // 2026-11-10 是周二
        val today = LocalDate.parse("2026-11-10")
        val weeks = listOf(
            weekWith(
                11, "2026-11-09",
                listOf(
                    lesson("08:00", "09:40", date = "2026-11-10"),
                    lesson("10:00", "11:40", course = "线代", date = "2026-11-11"),
                ),
            ),
        )
        val next = nextClassDay(weeks, today, minute(18, 0))!!
        assertEquals("2026-11-11", next.date.toString())
        assertEquals(1, next.daysAhead)
        assertEquals("线代", next.first.course)
    }

    @Test
    fun `今天没课时下次是最近有课的那天`() {
        val today = LocalDate.parse("2026-11-10")
        val weeks = listOf(
            weekWith(
                11, "2026-11-09",
                listOf(
                    lesson("08:00", "09:40", course = "线代", date = "2026-11-12"),
                    lesson("14:30", "16:10", course = "大物", date = "2026-11-13"),
                ),
            ),
        )
        val next = nextClassDay(weeks, today, minute(9, 0))!!
        assertEquals("2026-11-12", next.date.toString())
        assertEquals(2, next.daysAhead)
        assertEquals(listOf("线代"), next.lessons.map { it.course })
    }

    @Test
    fun `越过整周空档找到下一周的课`() {
        // 周五晚上：本周已上完，下次是下周一
        val today = LocalDate.parse("2026-11-13")
        val weeks = listOf(
            weekWith(11, "2026-11-09", listOf(lesson("08:00", "09:40", course = "A", date = "2026-11-13"))),
            weekWith(12, "2026-11-16", listOf(lesson("08:00", "09:40", course = "B", date = "2026-11-16"))),
        )
        val next = nextClassDay(weeks, today, minute(20, 0))!!
        assertEquals("B", next.first.course)
        assertEquals(3, next.daysAhead)
    }

    @Test
    fun `今天还有没开始的课时下次就是今天`() {
        val today = LocalDate.parse("2026-11-10")
        val weeks = listOf(
            weekWith(11, "2026-11-09", listOf(lesson("14:30", "16:10", course = "C", date = "2026-11-10"))),
        )
        val next = nextClassDay(weeks, today, minute(9, 0))!!
        assertEquals(0, next.daysAhead)
        assertEquals(minute(14, 30), next.first.startMinute)
    }

    @Test
    fun `那天有多节课时按开始时间排好`() {
        val today = LocalDate.parse("2026-11-13")
        val weeks = listOf(
            weekWith(
                12, "2026-11-16",
                listOf(
                    lesson("14:30", "16:10", course = "下午的课", date = "2026-11-16"),
                    lesson("08:00", "09:40", course = "早上的课", date = "2026-11-16"),
                ),
            ),
        )
        val next = nextClassDay(weeks, today, minute(20, 0))!!
        assertEquals(listOf("早上的课", "下午的课"), next.lessons.map { it.course })
        assertEquals(3, next.daysAhead)
    }

    @Test
    fun `学期课表走完返回 null`() {
        val today = LocalDate.parse("2026-11-20")
        val weeks = listOf(
            weekWith(12, "2026-11-16", listOf(lesson("08:00", "09:40", date = "2026-11-16"))),
        )
        assertNull(nextClassDay(weeks, today, minute(9, 0)))
        assertNull(nextClassDay(emptyList(), today, minute(9, 0)))
    }

    @Test
    fun `下次日期标签用今天明天后天与周几`() {
        val today = LocalDate.parse("2026-11-10")
        assertEquals("今天 11月10日", nextDayLabel(today, today))
        assertEquals("明天 11月11日", nextDayLabel(today.plusDays(1), today))
        assertEquals("后天 11月12日", nextDayLabel(today.plusDays(2), today))
        // 三天以后不再用「N 天后」这种要心算的说法，直接给周几 + 日期
        assertEquals("周五 11月13日", nextDayLabel(today.plusDays(3), today))
    }

    @Test
    fun `折叠态的提示语含日期时间与课名`() {
        val today = LocalDate.parse("2026-11-10")
        val day = NextClassDay(
            date = today.plusDays(1),
            lessons = listOf(lesson("08:00", "09:40", course = "线代", date = "2026-11-11")),
            daysAhead = 1,
        )
        val hint = nextHint(day, today)
        assertTrue(hint.contains("明天"))
        assertTrue(hint.contains("08:00"))
        assertTrue(hint.contains("线代"))
        assertTrue(nextHint(null, today).contains("没有更晚"))
    }
}
