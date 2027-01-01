package com.openlit.litkoi.feature.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SchoolCalendarMapperTest {

    @Test
    fun `19 周全部日期无遗漏无重复`() {
        val state = SchoolCalendarMapper.build(today = LocalDate.of(2026, 9, 7))
        val allDates = state.months
            .flatMap { it.rows }
            .flatMap { it.days }
            .mapNotNull { it.date }

        val expectedCount = ChronoUnit.DAYS.between(
            LocalDate.of(2026, 9, 7),
            LocalDate.of(2027, 1, 17),
        ).toInt() + 1

        assertEquals(expectedCount, allDates.size)
        assertEquals(allDates.distinct().size, allDates.size)
        assertEquals(LocalDate.of(2026, 9, 7), allDates.first())
        assertEquals(LocalDate.of(2027, 1, 17), allDates.last())

        val weekNos = state.months.flatMap { it.rows }.map { it.weekNo }.distinct()
        assertEquals((1..19).toList(), weekNos)
        assertEquals("共 19 周", state.weekCountLabel)
    }

    @Test
    fun `跨月周按月拆分并保持每行 7 列`() {
        val state = SchoolCalendarMapper.build(today = LocalDate.of(2026, 10, 1))
        assertEquals(listOf("2026-09", "2026-10", "2026-11", "2026-12", "2027-01"), state.months.map { it.key })
        assertTrue(state.months.flatMap { it.rows }.all { it.days.size == 7 })

        fun datesIn(monthKey: String, weekNo: Int): List<Int> = state.months
            .first { it.key == monthKey }
            .rows
            .first { it.weekNo == weekNo }
            .days
            .mapNotNull { it.date?.dayOfMonth }

        assertEquals(listOf(28, 29, 30), datesIn("2026-09", 4))
        assertEquals(listOf(1, 2, 3, 4), datesIn("2026-10", 4))

        assertEquals(listOf(26, 27, 28, 29, 30, 31), datesIn("2026-10", 8))
        assertEquals(listOf(1), datesIn("2026-11", 8))

        assertEquals(listOf(30), datesIn("2026-11", 13))
        assertEquals(listOf(1, 2, 3, 4, 5, 6), datesIn("2026-12", 13))

        assertEquals(listOf(28, 29, 30, 31), datesIn("2026-12", 17))
        assertEquals(listOf(1, 2, 3), datesIn("2027-01", 17))
    }

    @Test
    fun `节假日周末与停课考试周分类准确`() {
        val state = SchoolCalendarMapper.build(today = LocalDate.of(2026, 9, 10))
        val cellsByDate = state.months
            .flatMap { it.rows }
            .flatMap { it.days }
            .filter { it.date != null }
            .associateBy { it.date!! }

        val expectedHolidays = mapOf(
            LocalDate.of(2026, 9, 25) to "中秋节",
            LocalDate.of(2026, 10, 1) to "国庆节",
            LocalDate.of(2026, 10, 2) to "国庆节",
            LocalDate.of(2026, 10, 5) to "国庆节",
            LocalDate.of(2026, 10, 6) to "国庆节",
            LocalDate.of(2026, 10, 7) to "国庆节",
            LocalDate.of(2027, 1, 1) to "元旦",
        )

        expectedHolidays.forEach { (date, name) ->
            val cell = cellsByDate.getValue(date)
            assertEquals("日期 $date 应为 Holiday", CalendarDayKind.Holiday, cell.kind)
            assertEquals(name, cell.holidayName)
        }

        val weekendDates = cellsByDate.keys.filter {
            it.dayOfWeek == DayOfWeek.SATURDAY || it.dayOfWeek == DayOfWeek.SUNDAY
        }
        assertTrue(weekendDates.all { cellsByDate.getValue(it).kind == CalendarDayKind.Weekend })

        (11..15).forEach { day ->
            val date = LocalDate.of(2027, 1, day)
            assertEquals(CalendarDayKind.ExamWeek, cellsByDate.getValue(date).kind)
        }
        (16..17).forEach { day ->
            val date = LocalDate.of(2027, 1, day)
            assertEquals(CalendarDayKind.Weekend, cellsByDate.getValue(date).kind)
        }

        //普通工作日如 10 月 8 日新生上课日必须为 Normal。
        assertEquals(CalendarDayKind.Normal, cellsByDate.getValue(LocalDate.of(2026, 10, 8)).kind)
        assertEquals(CalendarDayKind.Normal, cellsByDate.getValue(LocalDate.of(2026, 9, 7)).kind)
    }

    @Test
    fun `不同日期下的状态文案与当周当天高亮`() {
        val before = SchoolCalendarMapper.build(today = LocalDate.of(2026, 9, 1))
        assertEquals("距开学 6 天", before.statusLabel)
        assertFalse(before.statusHighlighted)
        assertNull(before.currentWeekNo)
        assertNull(before.currentMonthKey)

        val midTerm = SchoolCalendarMapper.build(today = LocalDate.of(2026, 10, 1))
        assertEquals("第 4 周", midTerm.statusLabel)
        assertTrue(midTerm.statusHighlighted)
        assertEquals(4, midTerm.currentWeekNo)
        assertEquals("2026-10", midTerm.currentMonthKey)
        val todayCells = midTerm.months.flatMap { it.rows }.flatMap { it.days }.filter { it.isToday }
        assertEquals(listOf(LocalDate.of(2026, 10, 1)), todayCells.map { it.date })
        val currentRows = midTerm.months.flatMap { it.rows }.filter { it.isCurrentWeek }
        assertTrue(currentRows.all { it.weekNo == 4 })
        assertEquals(2, currentRows.size)

        val examWeek = SchoolCalendarMapper.build(today = LocalDate.of(2027, 1, 13))
        assertEquals("第 19 周 · 停课考试", examWeek.statusLabel)
        assertTrue(examWeek.statusHighlighted)
        assertEquals(19, examWeek.currentWeekNo)
        assertEquals("2027-01", examWeek.currentMonthKey)

        val after = SchoolCalendarMapper.build(today = LocalDate.of(2027, 1, 18))
        assertEquals("已放假", after.statusLabel)
        assertFalse(after.statusHighlighted)
        assertNull(after.currentWeekNo)
        assertNull(after.currentMonthKey)
    }

    @Test
    fun `重要安排完整包含原图全部 8 条记录`() {
        val state = SchoolCalendarMapper.build(today = LocalDate.of(2026, 9, 7))
        assertEquals(listOf("开学与军训", "考试与放假"), state.milestoneGroups.map { it.header })
        val allItems = state.milestoneGroups.flatMap { it.items }
        assertEquals(8, allItems.size)
        assertEquals("2026年9月5日、9月6日", allItems.first { it.title == "2023–2025级学生报到" }.value)
        assertEquals("2026年9月7日", allItems.first { it.title == "2023–2025级学生上课" }.value)
        assertEquals("2026年9月11日、9月12日", allItems.first { it.title == "2026级新生报到" }.value)
        assertEquals("2026年9月14日", allItems.first { it.title == "2026级专升本学生上课" }.value)
        assertEquals("2026年9月14日–9月30日", allItems.first { it.title == "2026级新生军训" }.value)
        assertEquals("2026年10月8日", allItems.first { it.title == "2026级新生上课" }.value)
        val exam = allItems.first { it.title == "停课考试" }
        assertEquals("第19周", exam.subtitle)
        assertEquals("2027年1月11日–1月17日", exam.value)
        assertEquals("2027年1月18日起", allItems.first { it.title == "学生放假" }.value)
        assertEquals("数据来源于学校教务处", state.sourceNote)
    }
}
