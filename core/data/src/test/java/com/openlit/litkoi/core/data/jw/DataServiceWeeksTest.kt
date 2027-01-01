package com.openlit.litkoi.core.data.jw

import com.openlit.litkoi.core.model.Lesson
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DataServiceWeeksTest {

    private val firstMonday = LocalDate.of(2026, 9, 7)

    private fun lessonInWeek(weekNo: Int): Lesson {
        val date = firstMonday.plusWeeks((weekNo - 1).toLong())
        return Lesson(
            date = date.toString(),
            weekday = 1,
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
    }

    @Test
    fun `16 周之后没课时默认生成 19 周`() {
        val weeks = DataService.buildWeeks((1..16).map(::lessonInWeek), firstMonday, weekNo = 1)
        assertEquals(19, weeks.size)
        assertEquals((1..19).toList(), weeks.map { it.no })
        assertTrue(weeks[16].lessons.isEmpty())
        assertTrue(weeks[17].lessons.isEmpty())
        assertTrue(weeks[18].lessons.isEmpty())
        assertEquals(firstMonday.plusWeeks(18).toString(), weeks[18].monday)
    }

    @Test
    fun `17 和 18 周没课但 19 周有课时保留全部 19 周`() {
        val lessons = (1..16).map(::lessonInWeek) + lessonInWeek(19)
        val weeks = DataService.buildWeeks(lessons, firstMonday, weekNo = 1)
        assertEquals(19, weeks.size)
        assertTrue(weeks[16].lessons.isEmpty())
        assertTrue(weeks[17].lessons.isEmpty())
        assertEquals(1, weeks[18].lessons.size)
    }

    @Test
    fun `第 20 周有课时保留到第 20 周`() {
        val lessons = (1..16).map(::lessonInWeek) + lessonInWeek(20)
        val weeks = DataService.buildWeeks(lessons, firstMonday, weekNo = 1)
        assertEquals(20, weeks.size)
        assertEquals(20, weeks.last().no)
        assertEquals(1, weeks[19].lessons.size)
    }

    @Test
    fun `假期中刷新仍按真实课程日期推算空周日期`() {
        val vacationMonday = firstMonday.plusWeeks(25)
        val weeks = DataService.buildWeeks((2..16).map(::lessonInWeek), vacationMonday, weekNo = 0)
        assertEquals(19, weeks.size)
        assertEquals(firstMonday.toString(), weeks[0].monday)
        assertTrue(weeks[0].lessons.isEmpty())
        assertEquals(firstMonday.plusWeeks(18).toString(), weeks[18].monday)
        assertEquals(firstMonday.plusWeeks(18).plusDays(6).toString(), weeks[18].sunday)
    }
}
