package com.luolit.app.feature.schedule

import com.luolit.app.core.model.Lesson
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.Term
import com.luolit.app.core.model.TimetableData
import com.luolit.app.core.model.Week
import com.luolit.app.core.model.WeekDay
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课表页的取数与分组规则。
 *
 * 这页最会出错的地方全在「哪节课该出现在哪一天、哪个状态」：
 * 周次越界会崩、跨午休的判断会把下午算成上午、把别的日子算成「正在上课」，
 * 课程色不稳定会让人以为换了课。
 */
class ScheduleMapperTest {

    private val monday = LocalDate.of(2026, 9, 7)

    private fun day(offset: Int): String = monday.plusDays(offset.toLong()).toString()

    private fun lesson(
        offset: Int,
        course: String = "编译原理",
        start: String = "09:00",
        end: String = "10:40",
        startSection: Int = 1,
        endSection: Int = 2,
        teacher: String = "张老师",
        place: String = "XD415",
    ) = Lesson(
        date = day(offset),
        weekday = offset + 1,
        startTime = start,
        endTime = end,
        startSection = startSection,
        endSection = endSection,
        periods = endSection - startSection + 1,
        course = course,
        teacher = teacher,
        place = place,
    )

    /** 一整周（周一到周日）的骨架，[lessons] 决定哪天有课。 */
    private fun week(no: Int, lessons: List<Lesson>, offsetWeeks: Int = 0): Week {
        val base = monday.plusWeeks(offsetWeeks.toLong())
        return Week(
            no = no,
            monday = base.toString(),
            sunday = base.plusDays(6).toString(),
            days = (0..6).map { i -> WeekDay(base.plusDays(i.toLong()).toString(), i + 1) },
            lessons = lessons,
        )
    }

    private fun snapshot(
        weeks: List<Week>,
        currentWeek: Int = 2,
        termLabel: String = "2026-2027 学年第一学期",
    ) = Snapshot(
        data = TimetableData(
            term = Term(code = "202601", label = termLabel),
            currentWeek = currentWeek,
            weeks = weeks,
        ),
    )

    private fun stateOf(
        snapshot: Snapshot?,
        weekIndex: Int = 0,
        today: LocalDate = monday,
        nowMinute: Int = 8 * 60,
        readOnly: Boolean = false,
    ) = scheduleUiStateOf(
        snapshot = snapshot,
        weekIndex = weekIndex,
        readOnly = readOnly,
        today = today,
        nowMinute = nowMinute,
    )

    @Test
    fun `没有快照时不崩且给出空状态`() {
        val state = stateOf(null)
        assertTrue(state.weeks.isEmpty())
        assertTrue(state.days.isEmpty())
        assertEquals("", state.termLabel)
        assertEquals(0, state.lessonCount)
    }

    @Test
    fun `快照有学期但一周都没有时不报错`() {
        val state = stateOf(snapshot(weeks = emptyList()))
        assertTrue(state.weeks.isEmpty())
        assertEquals("2026-2027 学年第一学期", state.termLabel)
    }

    @Test
    fun `一节课落在它自己那一天`() {
        val state = stateOf(
            snapshot = snapshot(
                weeks = listOf(
                    week(2, listOf(lesson(0), lesson(2, course = "高等数学", start = "14:30", end = "16:10", startSection = 5, endSection = 6))),
                ),
            ),
        )
        assertEquals("整周都保留 7 天", 7, state.days.size)
        assertEquals(1, state.days[0].lessons.size)
        assertEquals("编译原理", state.days[0].lessons.single().course)
        assertEquals(1, state.days[2].lessons.size)
        assertTrue("其余日子是空的", state.days[1].isEmpty)
        assertEquals(2, state.lessonCount)
    }

    @Test
    fun `同一天的两节课按开始时间排`() {
        val state = stateOf(
            snapshot = snapshot(
                weeks = listOf(
                    week(
                        2,
                        listOf(
                            lesson(0, course = "下午课", start = "14:30", end = "16:10", startSection = 5, endSection = 6),
                            lesson(0, course = "早课", start = "08:00", end = "09:40"),
                        ),
                    ),
                ),
            ),
        )
        val courses = state.days[0].lessons.map { it.course }
        assertEquals(listOf("早课", "下午课"), courses)
    }

    @Test
    fun `周次越界的下标会被拉回来`() {
        val snap = snapshot(weeks = listOf(week(1, emptyList()), week(2, emptyList())))
        assertEquals(1, stateOf(snap, weekIndex = 99).weekIndex)
        assertEquals(0, stateOf(snap, weekIndex = -3).weekIndex)
    }

    @Test
    fun `本周按教学周序号判定而不是下标`() {
        // 学期中途拉的数据：第一周的 no 是 8，下标 0 不是「本周」
        val snap = snapshot(
            weeks = listOf(week(8, emptyList()), week(9, emptyList()), week(10, emptyList())),
            currentWeek = 9,
        )
        assertEquals(1, stateOf(snap, weekIndex = 1).let { state ->
            state.weeks.indexOfFirst { it.badge == "本周" }
        })
        assertTrue(stateOf(snap, weekIndex = 1).isCurrentWeek)
        assertFalse(stateOf(snap, weekIndex = 0).isCurrentWeek)
    }

    @Test
    fun `不在本周的周次靠含今天来标注`() {
        // 教务的 currentWeek 落后了，但日期上「今天」就在这一周里
        val snap = snapshot(
            weeks = listOf(week(1, emptyList()), week(2, emptyList(), offsetWeeks = 1)),
            currentWeek = 2,
        )
        val state = stateOf(snap, weekIndex = 0)
        assertEquals("含今天", state.weeks[0].badge)
        assertEquals("本周", state.weeks[1].badge)
    }

    @Test
    fun `正在上课只有今天且落在起止时间内才成立`() {
        val snap = snapshot(weeks = listOf(week(2, listOf(lesson(0)))))
        val ongoing = stateOf(snap, nowMinute = 9 * 60 + 30).days[0].lessons.single()
        assertTrue(ongoing.ongoing)
        assertFalse(ongoing.done)
    }

    @Test
    fun `下课后变成已上完`() {
        val snap = snapshot(weeks = listOf(week(2, listOf(lesson(0)))))
        val done = stateOf(snap, nowMinute = 11 * 60).days[0].lessons.single()
        assertFalse(done.ongoing)
        assertTrue(done.done)
    }

    @Test
    fun `上课前一秒既不是进行中也不是已上完`() {
        val snap = snapshot(weeks = listOf(week(2, listOf(lesson(0)))))
        val before = stateOf(snap, nowMinute = 9 * 60 - 1).days[0].lessons.single()
        assertFalse(before.ongoing)
        assertFalse(before.done)
    }

    @Test
    fun `别的日子不会因为时间过了就标成已上完`() {
        // 今天是周一，周三那节课在过去的时间点上；不能显示成「已上完」
        val snap = snapshot(weeks = listOf(week(2, listOf(lesson(2)))))
        val other = stateOf(snap, nowMinute = 23 * 60).days[2].lessons.single()
        assertFalse(other.ongoing)
        assertFalse(other.done)
    }

    @Test
    fun `整周没课时仍然给出 7 天`() {
        val state = stateOf(snapshot(weeks = listOf(week(2, emptyList()))))
        assertEquals("放假也要看清是放了一整周", 7, state.days.size)
        assertTrue(state.days.all { it.isEmpty })
        assertEquals(0, state.lessonCount)
    }

    @Test
    fun `同一门课在任何一周都是同一种颜色`() {
        assertEquals(courseColorIndex("编译原理"), courseColorIndex("编译原理"))
        val a = stateOf(
            snapshot = snapshot(weeks = listOf(week(1, listOf(lesson(0, course = "编译原理"))), week(2, emptyList()))),
            weekIndex = 0,
        )
        val b = stateOf(
            snapshot = snapshot(
                weeks = listOf(
                    week(1, emptyList()),
                    week(2, listOf(lesson(7, course = "编译原理")), offsetWeeks = 1),
                ),
            ),
            weekIndex = 1,
        )
        assertEquals(
            a.days[0].lessons.single().colorIndex,
            b.days[0].lessons.single().colorIndex,
        )
    }

    @Test
    fun `不同课程尽量分到不同颜色`() {
        val colors = listOf("编译原理", "高等数学", "大学英语", "大学物理").map(::courseColorIndex)
        assertEquals("四门课不该挤成一个颜色", 4, colors.distinct().size)
    }

    @Test
    fun `色号永远非负`() {
        // 负数下标取模在 Kotlin 里还是负数，配色会直接 Crash
        listOf("", "a", "编译原理", "🙂", "x".repeat(200)).forEach { course ->
            assertTrue("「$course」的色号是负数", courseColorIndex(course) >= 0)
        }
    }

    @Test
    fun `日期是脏数据时整页不崩`() {
        val snap = snapshot(
            weeks = listOf(
                Week(
                    no = 2,
                    monday = "不是日期",
                    sunday = "",
                    days = listOf(WeekDay("不是日期", 1), WeekDay("2026-09-08", 2)),
                    lessons = emptyList(),
                ),
            ),
        )
        val state = stateOf(snap)
        assertEquals("原样给出而不是抛异常", "不是日期", state.days[0].dateLabel)
        assertEquals("9月8日", state.days[1].dateLabel)
        assertEquals("不是日期 – ", state.weekRange)
    }

    @Test
    fun `周几是脏数据时给空串`() {
        assertEquals("周一", weekdayLabel(1))
        assertEquals("周日", weekdayLabel(7))
        assertEquals("", weekdayLabel(0))
        assertEquals("", weekdayLabel(9))
    }

    @Test
    fun `副标题给出当前周与节数`() {
        val snap = snapshot(
            weeks = listOf(week(1, emptyList()), week(2, listOf(lesson(0), lesson(0, course = "高等数学", start = "14:30", end = "16:10", startSection = 5, endSection = 6)))),
        )
        assertEquals("第 2 周 · 2 节", scheduleSubtitleOf(stateOf(snap, weekIndex = 1)))
        assertEquals("第 1 周 · 没有课", scheduleSubtitleOf(stateOf(snap, weekIndex = 0)))
    }

    @Test
    fun `没有课表时副标题退到学期名`() {
        assertEquals("还没有课表数据", scheduleSubtitleOf(stateOf(null)))
    }

    @Test
    fun `空周文案区分只读与在线`() {
        val online = stateOf(snapshot(weeks = listOf(week(2, emptyList()))))
        val cached = stateOf(snapshot(weeks = listOf(week(2, emptyList()))), readOnly = true)
        assertTrue("在线时该怀疑放假", emptyWeekMessage(online).contains("放假"))
        assertTrue("只读时该怀疑没同步", emptyWeekMessage(cached).contains("同步"))
    }

    @Test
    fun `加载中透传到状态里`() {
        val state = scheduleUiStateOf(snapshot = null, weekIndex = 0, isLoading = true, isRefreshing = true)
        assertTrue(state.isLoading)
        assertTrue(state.isRefreshing)
    }

    @Test
    fun `周视图智能 5 或 7 列按周末是否有课决定`() {
        val weekdayOnly = stateOf(snapshot(weeks = listOf(week(2, listOf(lesson(0), lesson(4))))))
        assertEquals("周末无课时收起为 5 列", 5, weekdayOnly.visibleGridDays.size)
        assertEquals(listOf(1, 2, 3, 4, 5), weekdayOnly.visibleGridDays.map { it.weekday })

        val withWeekend = stateOf(snapshot(weeks = listOf(week(2, listOf(lesson(0), lesson(5))))))
        assertEquals("周六有课时展开为 7 列", 7, withWeekend.visibleGridDays.size)
    }

    @Test
    fun `视图模式解析与状态透传`() {
        assertEquals(ScheduleViewMode.Week, ScheduleViewMode.of("week"))
        assertEquals(ScheduleViewMode.Day, ScheduleViewMode.of("day"))
        assertEquals(ScheduleViewMode.Week, ScheduleViewMode.of("unknown"))

        val dayState = scheduleUiStateOf(
            snapshot = snapshot(weeks = listOf(week(2, listOf(lesson(0))))),
            weekIndex = 0,
            viewMode = ScheduleViewMode.Day,
            today = monday,
            nowMinute = 9 * 60,
        )
        assertEquals(ScheduleViewMode.Day, dayState.viewMode)
        assertEquals("9月", dayState.monthLabel)
        assertEquals("一", dayState.days[0].shortWeekday)
        assertEquals("7", dayState.days[0].dayOfMonth)
    }

    @Test
    fun `周网格时间轴压缩午休大空档并正确精简教室名`() {
        val state = stateOf(
            snapshot = snapshot(
                weeks = listOf(
                    week(
                        2,
                        listOf(
                            lesson(0, course = "早课", start = "08:00", end = "09:40", place = "开元校区 XC207"),
                            lesson(0, course = "下午课", start = "14:30", end = "16:10", startSection = 5, endSection = 6, place = "王城校区XA101"),
                        ),
                    ),
                ),
            ),
        )
        val lessons = state.days.flatMap { it.lessons }
        assertEquals("@XC207", lessons[0].shortPlace)
        assertEquals("开元校区", lessons[0].campus)
        assertEquals("@XA101", lessons[1].shortPlace)
        assertEquals("王城校区", lessons[1].campus)
        assertEquals("", campusOf("地点待定"))
        assertEquals("", campusOf("XC207"))
        assertEquals("九都校区", campusOf("九都校区"))

        val bounds = dayBoundsOf(lessons)
        val slots = timeSlotsOf(bounds, lessons)
        assertTrue("上午与下午之间超过 40 分钟的空档应被压缩", slots.any { it.collapsed })

        val timeline = ScheduleGridTimeline(slots)
        assertTrue(timeline.fractionOf(lessons[0].startMinute) < timeline.fractionOf(lessons[1].startMinute))

        val marks = timeMarksOf(lessons, timeline, totalHeightDp = 500f)
        assertEquals(2, marks.size)
        assertEquals("08:00", marks[0].startTime)
        assertEquals("14:30", marks[1].startTime)
    }

    @Test
    fun `左右滑切周往后最多到最后一个有课的周`() {
        // 第 1、2 周有课，第 3、4 周是教务多给的空周
        val snap = snapshot(
            weeks = listOf(
                week(1, listOf(lesson(0))),
                week(2, listOf(lesson(1)), offsetWeeks = 1),
                week(3, emptyList(), offsetWeeks = 2),
                week(4, emptyList(), offsetWeeks = 3),
            ),
        )
        val first = stateOf(snap, weekIndex = 0)
        assertEquals(1, first.lastLessonWeekIndex)
        assertEquals(1, first.maxSwipeWeekIndex)
        assertEquals(4, first.weekPages.size)
        assertEquals(first.days, first.weekPages[0].days)
        assertEquals(first.monthLabel, first.weekPages[0].monthLabel)
        assertFalse("第一周不能再往前", first.canSwipeToPreviousWeek)
        assertTrue(first.canSwipeToNextWeek)

        val last = stateOf(snap, weekIndex = 1)
        assertEquals(1, last.maxSwipeWeekIndex)
        assertEquals(last.days, last.weekPages[1].days)
        assertEquals(last.monthLabel, last.weekPages[1].monthLabel)
        assertTrue(last.canSwipeToPreviousWeek)
        assertFalse("最后一个有课的周不能再滑进空周", last.canSwipeToNextWeek)

        // 从下拉选到了后面的空周：能滑回去，不能继续往后
        val beyond = stateOf(snap, weekIndex = 3)
        assertEquals(3, beyond.maxSwipeWeekIndex)
        assertTrue(beyond.canSwipeToPreviousWeek)
        assertFalse(beyond.canSwipeToNextWeek)
    }

    @Test
    fun `整学期没课或没有课表时哪边都滑不动`() {
        val empty = stateOf(snapshot(weeks = listOf(week(1, emptyList()), week(2, emptyList(), offsetWeeks = 1))))
        assertEquals(-1, empty.lastLessonWeekIndex)
        assertEquals(0, empty.maxSwipeWeekIndex)
        assertEquals(2, empty.weekPages.size)
        assertFalse(empty.canSwipeToNextWeek)
        assertFalse(empty.canSwipeToPreviousWeek)

        val none = stateOf(null)
        assertEquals(-1, none.maxSwipeWeekIndex)
        assertTrue(none.weekPages.isEmpty())
        assertFalse(none.canSwipeToNextWeek)
        assertFalse(none.canSwipeToPreviousWeek)
    }
}
