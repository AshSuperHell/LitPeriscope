package com.luolit.app.data

import com.luolit.app.model.ScheduledTask
import com.luolit.app.model.TaskMonthPattern
import com.luolit.app.model.TaskRepeatKind
import com.luolit.app.model.TaskRepeatRule
import com.luolit.app.model.TaskRepeatUnit
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TaskRepeatRuleTest {
    @Test
    fun `隔周多个星期按开始日期所在周对齐`() {
        val rule = TaskRepeatRule(
            fromDay = day("2026-12-09"), untilDay = day("2026-12-31"),
            kind = TaskRepeatKind.Custom, unit = TaskRepeatUnit.Week, interval = 2, weekdays = setOf(1, 5),
        )
        assertEquals(dates("2026-12-11", "2026-12-21", "2026-12-25"), rule.days())
    }

    @Test
    fun `每月三十一号跳过短月 自定义可选月末与最后一个星期`() {
        val rule = TaskRepeatRule(
            fromDay = day("2026-01-01"), untilDay = day("2026-03-31"),
            kind = TaskRepeatKind.Monthly, monthDay = 31,
        )
        assertEquals(dates("2026-01-31", "2026-03-31"), rule.days())
        val custom = rule.copy(kind = TaskRepeatKind.Custom, unit = TaskRepeatUnit.Month)
        assertEquals(dates("2026-01-02", "2026-01-31", "2026-02-02", "2026-03-02", "2026-03-31"),
            custom.copy(customMonthDays = setOf(2, 31)).days())
        assertEquals(dates("2026-01-31", "2026-02-28", "2026-03-31"), custom.copy(monthPattern = TaskMonthPattern.LastDay).days())
        assertEquals(dates("2026-01-30", "2026-02-27", "2026-03-27"),
            custom.copy(monthPattern = TaskMonthPattern.Ordinal, ordinal = -1, ordinalWeekday = 5).days())
    }

    @Test
    fun `阳历闰日和农历正月初一按各自历法排期`() {
        val rule = TaskRepeatRule(
            fromDay = day("2025-01-01"), untilDay = day("2028-12-31"),
            kind = TaskRepeatKind.SolarYearly, month = 2, monthDay = 29,
        )
        assertEquals(dates("2028-02-29"), rule.days())
        val lunar = rule.copy(kind = TaskRepeatKind.LunarYearly, month = 1, monthDay = 1, untilDay = day("2026-12-31"))
        assertEquals(dates("2025-01-29", "2026-02-17"), lunar.days())
    }

    @Test
    fun `延长规则不会补回删除日期并保留移动后的日期`() {
        val rule = TaskRepeatRule(
            fromDay = day("2026-12-07"), untilDay = day("2026-12-11"), kind = TaskRepeatKind.Workdays,
        )
        val task = ScheduledTask(startDay = rule.fromDay).withRepeatRule(rule)
            .withoutOccurrence(day("2026-12-08"))
            .moveDay(day("2026-12-11"), day("2026-12-12"), .5f, 1)
        val updated = task.withRepeatRule(rule.copy(untilDay = day("2026-12-14")))
        assertEquals(dates("2026-12-07", "2026-12-09", "2026-12-10", "2026-12-12", "2026-12-14"),
            updated.occurrenceDays().toSet())
    }

    private fun day(value: String) = LocalDate.parse(value).toEpochDay()
    private fun dates(vararg values: String) = values.map(::day).toSet()
}
