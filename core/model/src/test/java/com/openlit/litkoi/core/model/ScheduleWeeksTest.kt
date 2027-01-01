package com.openlit.litkoi.core.model

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleWeeksTest {

    private val firstMonday = LocalDate.of(2026, 9, 7)

    private fun lessonOn(date: LocalDate, weekNo: Int) = Lesson(
        date = date.toString(),
        weekday = date.dayOfWeek.value,
        startTime = "08:00",
        endTime = "09:40",
        startSection = 1,
        endSection = 2,
        periods = 2,
        course = "高等数学",
        teacher = "张老师",
        place = "A101",
        week = weekNo,
    )

    private fun weekOf(no: Int, withLesson: Boolean = false): Week {
        val monday = firstMonday.plusWeeks((no - 1).toLong())
        val days = (0 until 7).map { offset ->
            WeekDay(monday.plusDays(offset.toLong()).toString(), offset + 1)
        }
        return Week(
            no = no,
            monday = monday.toString(),
            sunday = monday.plusDays(6).toString(),
            days = days,
            lessons = if (withLesson) listOf(lessonOn(monday, no)) else emptyList(),
        )
    }

    @Test
    fun `空列表补齐仍返回空`() {
        assertTrue(ScheduleWeeks.pad(emptyList()).isEmpty())
    }

    @Test
    fun `仅到第 16 周时补齐为 19 周且日期连续`() {
        val padded = ScheduleWeeks.pad((1..16).map { weekOf(it, withLesson = true) })
        assertEquals(19, padded.size)
        assertEquals((1..19).toList(), padded.map { it.no })
        assertEquals(firstMonday.plusWeeks(16).toString(), padded[16].monday)
        assertEquals(firstMonday.plusWeeks(18).plusDays(6).toString(), padded[18].sunday)
        assertTrue(padded[16].lessons.isEmpty())
        assertTrue(padded[17].lessons.isEmpty())
        assertTrue(padded[18].lessons.isEmpty())
        assertEquals(1, padded[15].lessons.size)
    }

    @Test
    fun `缺少首尾周时同时补齐第 1 周与 16 至 19 周`() {
        val padded = ScheduleWeeks.pad((2..15).map { weekOf(it, withLesson = true) })
        assertEquals(19, padded.size)
        assertEquals(firstMonday.toString(), padded[0].monday)
        assertTrue(padded[0].lessons.isEmpty())
        assertEquals(1, padded[1].lessons.size)
        assertTrue(padded[15].lessons.isEmpty())
        assertEquals(firstMonday.plusWeeks(18).toString(), padded[18].monday)
    }

    @Test
    fun `17 和 18 周没课但 19 周有课时保留全部 19 周`() {
        val raw = (1..16).map { weekOf(it, withLesson = true) } + weekOf(19, withLesson = true)
        val padded = ScheduleWeeks.pad(raw)
        assertEquals(19, padded.size)
        assertTrue(padded[16].lessons.isEmpty())
        assertTrue(padded[17].lessons.isEmpty())
        assertEquals(1, padded[18].lessons.size)
    }

    @Test
    fun `超过 19 周有课时保留到实际最大周`() {
        val raw = (1..20).map { weekOf(it, withLesson = true) }
        val padded = ScheduleWeeks.pad(raw)
        assertEquals(20, padded.size)
        assertEquals(20, padded.last().no)
    }

    @Test
    fun `日期全都非法时原样返回不崩溃`() {
        val dirty = listOf(
            Week(no = 2, monday = "不是日期", sunday = "", days = emptyList(), lessons = emptyList()),
        )
        assertEquals(dirty, ScheduleWeeks.pad(dirty))
    }

    @Test
    fun `monday 缺失时从 days 或 lessons 推算并补齐 19 周`() {
        val week2Monday = firstMonday.plusWeeks(1)
        val fromDays = listOf(
            Week(
                no = 2,
                monday = "",
                sunday = "",
                days = listOf(WeekDay(week2Monday.plusDays(2).toString(), 3)),
                lessons = emptyList(),
            ),
        )
        val paddedFromDays = ScheduleWeeks.pad(fromDays)
        assertEquals(19, paddedFromDays.size)
        assertEquals(firstMonday.toString(), paddedFromDays[0].monday)
        assertEquals(week2Monday.toString(), paddedFromDays[1].monday)
        assertEquals(week2Monday.plusDays(6).toString(), paddedFromDays[1].sunday)
        assertEquals(firstMonday.plusWeeks(18).toString(), paddedFromDays[18].monday)

        val fromLessons = listOf(
            Week(
                no = 2,
                monday = "",
                sunday = "",
                days = emptyList(),
                lessons = listOf(lessonOn(week2Monday.plusDays(4), weekNo = 2)),
            ),
        )
        val paddedFromLessons = ScheduleWeeks.pad(fromLessons)
        assertEquals(19, paddedFromLessons.size)
        assertEquals(firstMonday.toString(), paddedFromLessons[0].monday)
        assertEquals(week2Monday.toString(), paddedFromLessons[1].monday)
        assertEquals(7, paddedFromLessons[1].days.size)
        assertEquals(1, paddedFromLessons[1].lessons.size)
        assertEquals(firstMonday.plusWeeks(18).toString(), paddedFromLessons[18].monday)
    }

    @Test
    fun `学期内按真实日期定位周次且周末不提前跳周`() {
        val weeks = ScheduleWeeks.pad((1..16).map { weekOf(it, withLesson = true) })
        val sundayOfWeek2 = firstMonday.plusWeeks(1).plusDays(6)
        assertEquals(1, ScheduleWeeks.currentWeekIndexOf(weeks, currentWeekNo = 3, today = sundayOfWeek2))
    }

    @Test
    fun `旧缓存周序号落后时按今日日期推进到正确周`() {
        val weeks = ScheduleWeeks.pad((1..16).map { weekOf(it, withLesson = true) })
        val mondayOfWeek18 = firstMonday.plusWeeks(17)
        assertEquals(17, ScheduleWeeks.currentWeekIndexOf(weeks, currentWeekNo = 10, today = mondayOfWeek18))
    }

    @Test
    fun `早于第 1 周或晚于第 19 周均判定为放假`() {
        val weeks = ScheduleWeeks.pad((1..16).map { weekOf(it, withLesson = true) })
        assertEquals(
            ScheduleWeeks.HOLIDAY_WEEK_INDEX,
            ScheduleWeeks.currentWeekIndexOf(weeks, currentWeekNo = 1, today = firstMonday.minusDays(1)),
        )
        assertEquals(
            ScheduleWeeks.HOLIDAY_WEEK_INDEX,
            ScheduleWeeks.currentWeekIndexOf(weeks, currentWeekNo = 19, today = firstMonday.plusWeeks(19)),
        )
    }

    @Test
    fun `脏日期兜底退回教务周序号匹配`() {
        val dirty = listOf(
            Week(no = 1, monday = "bad", sunday = "bad", days = emptyList(), lessons = emptyList()),
            Week(no = 2, monday = "bad", sunday = "bad", days = emptyList(), lessons = emptyList()),
        )
        assertEquals(1, ScheduleWeeks.currentWeekIndexOf(dirty, currentWeekNo = 2, today = firstMonday))
        assertEquals(
            ScheduleWeeks.HOLIDAY_WEEK_INDEX,
            ScheduleWeeks.currentWeekIndexOf(dirty, currentWeekNo = 99, today = firstMonday),
        )
    }
}
