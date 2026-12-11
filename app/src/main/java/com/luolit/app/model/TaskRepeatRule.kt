package com.luolit.app.model

import android.icu.util.Calendar
import android.icu.util.ChineseCalendar
import android.icu.util.TimeZone
import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
enum class TaskRepeatKind(val label: String) {
    Once("一次性"), Daily("每天"), Workdays("工作日"), Weekly("每周"),
    Monthly("每月"), SolarYearly("阳历每年"), LunarYearly("农历每年"), Custom("自定义"),
}

@Serializable
enum class TaskRepeatUnit(val label: String) { Day("天"), Week("周"), Month("月"), Year("年") }

@Serializable
enum class TaskMonthPattern(val label: String) {
    Date("指定日期"), Ordinal("第几个星期"), LastDay("月末"),
}

/** 规则与实际排期分别保存，拖动、删除或完成单日不会改写规则。 */
@Serializable
data class TaskRepeatRule(
    val fromDay: Long,
    val untilDay: Long,
    val kind: TaskRepeatKind = TaskRepeatKind.Once,
    val interval: Int = 1,
    val unit: TaskRepeatUnit = TaskRepeatUnit.Day,
    val weekdays: Set<Int> = setOf(1),
    val month: Int = 1,
    val monthDay: Int = 1,
    val customMonthDays: Set<Int> = emptySet(),
    val monthPattern: TaskMonthPattern = TaskMonthPattern.Date,
    val ordinal: Int = 1,
    val ordinalWeekday: Int = 1,
    val leapMonth: Boolean = false,
) {
    val lastDay: Long get() = if (kind == TaskRepeatKind.Once) fromDay else untilDay

    fun days(): Set<Long> {
        if (kind == TaskRepeatKind.Once) return setOf(fromDay)
        if (untilDay < fromDay) return emptySet()
        val start = LocalDate.ofEpochDay(fromDay)
        if (kind == TaskRepeatKind.LunarYearly) return lunarDays(start, LocalDate.ofEpochDay(untilDay))
        val weekStart = fromDay - (start.dayOfWeek.value - 1)
        val step = interval.coerceAtLeast(1)
        return (fromDay..untilDay).asSequence().filter { epoch ->
            val date = LocalDate.ofEpochDay(epoch)
            when (kind) {
                TaskRepeatKind.Daily -> true
                TaskRepeatKind.Workdays -> date.dayOfWeek.value <= 5
                TaskRepeatKind.Weekly -> date.dayOfWeek.value in weekdays
                TaskRepeatKind.Monthly -> date.dayOfMonth == monthDay
                TaskRepeatKind.SolarYearly -> date.monthValue == month && date.dayOfMonth == monthDay
                TaskRepeatKind.Custom -> when (unit) {
                    TaskRepeatUnit.Day -> (epoch - fromDay) % step == 0L
                    TaskRepeatUnit.Week -> ((epoch - weekStart) / 7) % step == 0L && date.dayOfWeek.value in weekdays
                    TaskRepeatUnit.Month ->
                        ((date.year - start.year) * 12 + date.monthValue - start.monthValue) % step == 0 &&
                            matchesMonth(date)
                    TaskRepeatUnit.Year -> (date.year - start.year) % step == 0 &&
                        date.monthValue == month && matchesMonth(date)
                }
                TaskRepeatKind.Once, TaskRepeatKind.LunarYearly -> false
            }
        }.toSet()
    }

    private fun matchesMonth(date: LocalDate): Boolean = when (monthPattern) {
        TaskMonthPattern.Date ->
            if (customMonthDays.isEmpty()) date.dayOfMonth == monthDay else date.dayOfMonth in customMonthDays
        TaskMonthPattern.LastDay -> date.dayOfMonth == date.lengthOfMonth()
        TaskMonthPattern.Ordinal -> date.dayOfWeek.value == ordinalWeekday && if (ordinal == -1) {
            date.dayOfMonth + 7 > date.lengthOfMonth()
        } else (date.dayOfMonth - 1) / 7 + 1 == ordinal
    }

    private fun lunarDays(start: LocalDate, end: LocalDate): Set<Long> {
        val calendar = ChineseCalendar(TimeZone.GMT_ZONE)
        val leap = if (leapMonth) 1 else 0
        return buildSet {
            for (year in start.year - 1..end.year) {
                // 公历七月一定已进入当年的农历年。上一年也要查，覆盖落在年初的腊月。
                calendar.timeInMillis = LocalDate.of(year, 7, 1).toEpochDay() * DayMillis
                val lunarYear = calendar.get(Calendar.EXTENDED_YEAR)
                calendar.clear()
                calendar.set(Calendar.EXTENDED_YEAR, lunarYear)
                calendar.set(Calendar.MONTH, month - 1)
                calendar.set(Calendar.IS_LEAP_MONTH, leap)
                calendar.set(Calendar.DAY_OF_MONTH, monthDay)
                val day = Math.floorDiv(calendar.timeInMillis, DayMillis)
                if (day in fromDay..untilDay && calendar.get(Calendar.EXTENDED_YEAR) == lunarYear &&
                    calendar.get(Calendar.MONTH) == month - 1 && calendar.get(Calendar.IS_LEAP_MONTH) == leap &&
                    calendar.get(Calendar.DAY_OF_MONTH) == monthDay
                ) add(day)
            }
        }
    }

    companion object {
        private const val DayMillis = 86_400_000L

        fun starting(day: Long, years: Long = 1): TaskRepeatRule {
            val date = LocalDate.ofEpochDay(day)
            return TaskRepeatRule(
                fromDay = day,
                untilDay = minOf(date.plusYears(years), LocalDate.of(2100, 12, 31)).toEpochDay(),
                weekdays = setOf(date.dayOfWeek.value),
                month = date.monthValue,
                monthDay = date.dayOfMonth,
                ordinalWeekday = date.dayOfWeek.value,
            )
        }
    }
}
