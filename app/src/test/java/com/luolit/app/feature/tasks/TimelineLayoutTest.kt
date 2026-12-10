package com.luolit.app.feature.tasks

import com.luolit.app.model.DayTime
import com.luolit.app.model.DayPosition
import com.luolit.app.model.ScheduledTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineLayoutTest {
    private fun task(
        name: String,
        category: String = "学习",
        startDay: Long = 1,
        endDay: Long = startDay,
        startTime: String = "",
        endTime: String = "",
        dayTimes: List<DayTime> = emptyList(),
    ) = ScheduledTask(
        name = name,
        category = category,
        startDay = startDay,
        endDay = endDay,
        startTime = startTime,
        endTime = endTime,
        dayTimes = dayTimes,
    )

    @Test
    fun `同类型时间重叠往下叠一行 不重叠回第一行`() {
        val groups = timelineGroups(
            listOf(
                task("A", startDay = 10, startTime = "08:00", endTime = "09:00"),
                task("B", startDay = 10, startTime = "08:30", endTime = "09:30"),
                task("C", startDay = 11, startTime = "10:00", endTime = "11:00"),
            ),
        )
        val lane = layoutTimeline(groups).single()
        val rowOf = lane.bars.associate { it.segment.task.name to it.row }

        assertEquals("两条并发占两行", 2, lane.rowCount)
        assertEquals(0, rowOf.getValue("A"))
        assertEquals(1, rowOf.getValue("B"))
        assertEquals("不重叠的回到第一行", 0, rowOf.getValue("C"))
    }

    @Test
    fun `总览高度由分类和并发决定`() {
        val one = layoutTimeline(timelineGroups(listOf(task("A", startTime = "08:00", endTime = "09:00"))))
        val many = layoutTimeline(
            timelineGroups(
                listOf(
                    task("A", startTime = "08:00", endTime = "09:00"),
                    task("B", category = "生活", startTime = "08:00", endTime = "09:00"),
                    task("C", category = "阅读", startTime = "08:00", endTime = "09:00"),
                ),
            ),
        )
        assertEquals(1, one.size)
        assertEquals(3, many.size)
        assertTrue("三类各一行，高度只随分类数增长", many.last().bottom > one.last().bottom * 2)
    }

    @Test
    fun `单日改过时段就切成三段 各自落在对的横轴位置`() {
        val start = 10L
        val groups = timelineGroups(
            listOf(
                task(
                    "复习",
                    startDay = start,
                    endDay = start + 2,
                    startTime = "08:00",
                    endTime = "09:00",
                    dayTimes = listOf(DayTime(start + 1, "20:00", "22:00")),
                ),
            ),
        )
        val bars = layoutTimeline(groups).single().bars

        assertEquals("三天各一段，中间那天时段不同", 3, bars.size)
        val middle = bars.first { it.segment.fromDay == start + 1 }
        assertEquals(20 * 60 + ((start + 1) * 1440).toInt(), middle.segment.startAbs)
        assertEquals(2 * 60, middle.segment.endAbs - middle.segment.startAbs)
    }

    /*
     * 这一条是「连续时间轴」最容易搞错的地方。
     *
     * 横轴是连续时间，如果「每天 08:00–10:00、连排七天」画成一整根，
     * 就等于说这七天从早到晚一直在学 —— 白天黑夜不间断。必须每天一根，中间留空。
     */
    @Test
    fun `定时任务每天各一段 中间隔夜留空`() {
        val start = 10L
        val groups = timelineGroups(
            listOf(
                task("早读", startDay = start, endDay = start + 6, startTime = "08:00", endTime = "10:00"),
            ),
        )
        val bars = layoutTimeline(groups).single().bars

        assertEquals("七天就该有七根，不是一整根", 7, bars.size)
        bars.forEach { bar ->
            assertEquals(bar.segment.fromDay, bar.segment.toDay)
            assertEquals("每根都是两小时", 2 * 60, bar.segment.endAbs - bar.segment.startAbs)
        }
        val first = bars.first().segment
        val second = bars[1].segment
        assertTrue(
            "两段之间必须隔 22 小时（10:00 到次日 08:00）",
            second.startAbs - first.endAbs == 22 * 60,
        )
    }

    @Test
    fun `全天任务连续几天合成一段`() {
        val groups = timelineGroups(
            listOf(task("读书", startDay = 10, endDay = 13)),
        )
        val bars = layoutTimeline(groups).single().bars

        assertEquals("整天任务是「这几天的整天」，不用逐天拆", 1, bars.size)
        assertEquals(10L, bars.single().segment.fromDay)
        assertEquals(13L, bars.single().segment.toDay)
    }

    @Test
    fun `全天任务排在最上面几行 不和定时的抢行`() {
        val groups = timelineGroups(
            listOf(
                task("读书", startDay = 10, endDay = 12),
                task("背单词", startDay = 10, startTime = "08:00", endTime = "09:00"),
            ),
        )
        val lane = layoutTimeline(groups).single()
        val rowOf = lane.bars.associate { it.segment.task.name to it.row }

        assertEquals(1, lane.allDayRows)
        assertEquals(0, rowOf.getValue("读书"))
        assertEquals(1, rowOf.getValue("背单词"))
    }

    @Test
    fun `全天任务共享一行时定时任务仍在原分类内`() {
        val groups = timelineGroups(
            listOf(
                task("全天一", startDay = 10),
                task("全天二", startDay = 11),
                task("定时", startDay = 10, startTime = "08:00", endTime = "09:00"),
            ),
        )
        val lane = layoutTimeline(groups).single()
        val timed = lane.bars.single { !it.segment.allDay }

        assertEquals(1, lane.allDayRows)
        assertEquals(1, timed.row)
        assertTrue(lane.barTop(timed) + timed.height <= lane.bottom)
    }

    @Test
    fun `放大细视图可以展开时刻轴且以同一个时刻为锚点`() {
        val groups = timelineGroups(
            listOf(
                task("早读", startTime = "08:00", endTime = "09:00"),
                task("晚自习", startTime = "20:00", endTime = "23:00"),
            ),
        )
        val before = layoutTimeline(groups, zoom = 2f)
        val after = layoutTimeline(groups, zoom = 8f)
        val first = before.single()
        val expanded = after.single()
        val evening = expanded.bars.single { it.segment.task.name == "晚自习" }

        assertTrue(expanded.timedHeight > first.timedHeight)
        assertTrue(timelineVerticalTickMinutes(expanded.timedHeight) < timelineVerticalTickMinutes(first.timedHeight))
        assertEquals(expanded.timeAt(1200), expanded.barTop(evening), .001f)
        assertEquals(expanded.timeAt(1200), timelineAnchorY(before, after, first.timeAt(1200)), .001f)
        assertTrue(expanded.barTop(evening) + evening.height <= expanded.bottom)
    }

    @Test
    fun `放大后同一个日期有更宽的列`() {
        val weekDayWidth = timelineDayWidth(1200f, 1f)
        val dayDayWidth = timelineDayWidth(1200f, MaximumTimelineZoom)

        assertTrue(dayDayWidth > weekDayWidth)
    }

    @Test
    fun `同日重叠的定时卡片并排且保持各自的纵向起点`() {
        val groups = timelineGroups(
            listOf(
                task("A", startTime = "08:00", endTime = "10:00"),
                task("B", startTime = "09:00", endTime = "11:00"),
                task("C", startTime = "13:00", endTime = "15:00"),
                task("D", startDay = 2, startTime = "09:00", endTime = "11:00"),
            ),
        )
        val lane = layoutTimeline(groups, zoom = 8f).single()
        val bars = lane.bars.associateBy { it.segment.task.name }

        assertEquals(listOf(0, 1), listOf("A", "B").map { bars.getValue(it).column })
        assertEquals(listOf(2, 2, 1, 1), listOf("A", "B", "C", "D").map { bars.getValue(it).columnCount })
        assertEquals(lane.timeAt(480), lane.barTop(bars.getValue("A")), .001f)
        assertEquals(lane.timeAt(540), lane.barTop(bars.getValue("B")), .001f)
    }

    @Test
    fun `共享时间轴让不同类型按同一时刻对齐并支持重排`() {
        val learning = task("学习", category = "复习", startTime = "08:00", endTime = "10:00")
            .copy(dayPositions = mapOf(1L to DayPosition(.1f, 2)))
        val sport = task("晨跑", category = "生活", startTime = "08:00", endTime = "09:00")
            .copy(dayPositions = mapOf(1L to DayPosition(.1f, 1)))
        val shared = layoutTimeline(timelineGroups(listOf(learning, sport), shared = true), zoom = 7f).single()
        val bars = shared.bars.associateBy { it.segment.task.name }
        assertEquals(0, bars.getValue("学习").column)
        assertEquals(1, bars.getValue("晨跑").column)
        assertEquals(shared.barTop(bars.getValue("学习")), shared.barTop(bars.getValue("晨跑")), .001f)
    }

    @Test
    fun `粗视图下同一天的定时任务要叠成两行`() {
        val groups = timelineGroups(
            listOf(
                task("早读", startDay = 10, startTime = "08:00", endTime = "09:00"),
                task("晚自习", startDay = 10, startTime = "19:00", endTime = "21:00"),
            ),
        )
        val fine = layoutTimeline(groups, coarse = false).single()
        val coarse = layoutTimeline(groups, coarse = true).single()

        assertEquals("按真实时刻不重叠，可以并在一行", 1, fine.rowCount)
        assertEquals(
            "粗视图两条都占满整天，必须叠成两行，否则画面上整格重叠",
            2,
            coarse.rowCount,
        )
    }

    @Test
    fun `粗视图下定时任务占满整天 放大后按真实时刻`() {
        val groups = timelineGroups(
            listOf(task("早读", startDay = 10, startTime = "08:00", endTime = "10:00")),
        )
        val bar = layoutTimeline(groups, coarse = true).single().bars.single()
        val coarseSpan = bar.spanAbs(coarse = true)
        val fineSpan = bar.spanAbs(coarse = false)

        assertEquals("粗视图占满整天", 1440, coarseSpan.last - coarseSpan.first)
        assertEquals("细视图只有两小时", 120, fineSpan.last - fineSpan.first)
    }

    @Test
    fun `拖动连续条的中间一天时两侧仍在原位`() {
        val slices = timelineDragSlices(10L..14L, 12L, 20f, 430f, 185f, 100f)
        assertEquals(
            listOf(
                TimelineDragSlice(10L..11L, 20f, 165f),
                TimelineDragSlice(12L..12L, 185f, 100f, moving = true),
                TimelineDragSlice(13L..14L, 285f, 165f),
            ),
            slices,
        )
        val clipped = timelineDragSlices(10L..14L, 10L, 20f, 230f, -60f, 100f)
        assertEquals(TimelineDragSlice(10L..10L, 20f, 20f, moving = true), clipped.first())
        assertEquals(TimelineDragSlice(11L..14L, 40f, 210f), clipped.last())
    }

    @Test
    fun `周览占满宽度 放大后才为共享时间轴留出空间`() {
        val week = TimelineViewport(1600f, 1f, labelWidth = 56f)
        assertTrue(week.coarse)
        assertEquals(0f, week.axisWidth, .001f)
        assertEquals(1600f, week.chartWidth, .001f)
        assertEquals(210f, week.chartX(210f), .001f)

        val nearThreshold = TimelineViewport(900f, 1.6f, labelWidth = 56f)
        assertTrue(nearThreshold.dayWidth >= CoarseDayWidth)
        assertTrue(nearThreshold.coarse)
        assertEquals(900f, nearThreshold.chartWidth, .001f)

        val detail = TimelineViewport(900f, 1.8f, labelWidth = 56f)
        assertFalse(detail.coarse)
        assertEquals(56f, detail.axisWidth, .001f)
        assertEquals(844f, detail.chartWidth, .001f)
        assertEquals(154f, detail.chartX(210f), .001f)
    }

    @Test
    fun `一天窄于阈值就进粗视图`() {
        val weekWidth = timelineDayWidth(1200f, 1f)
        val dayWidth = timelineDayWidth(1200f, MaximumTimelineZoom)

        assertTrue("周视图下一天只有一百多 dp，按真实时刻画是看不清的小方块", weekWidth < CoarseDayWidth)
        assertTrue("放大到一天一屏后按真实时刻画", dayWidth >= CoarseDayWidth)
    }
}
