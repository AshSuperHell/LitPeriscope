package com.openlit.litkoi.core.model

import java.time.LocalDate

object ScheduleWeeks {

    const val DEFAULT_COUNT: Int = 19
    const val HOLIDAY_WEEK_INDEX: Int = -1

    fun pad(weeks: List<Week>, minWeeks: Int = DEFAULT_COUNT): List<Week> {
        if (weeks.isEmpty()) return emptyList()
        val anchor = weeks.firstNotNullOfOrNull { week ->
            inferMonday(week)?.let { week.no to it }
        } ?: return weeks
        val (anchorNo, anchorMonday) = anchor
        val byNo = weeks.associateBy { it.no }
        val high = maxOf(minWeeks, byNo.keys.maxOrNull() ?: minWeeks)
        return (1..high).map { no ->
            val fallbackMonday = anchorMonday.plusWeeks((no - anchorNo).toLong())
            val existing = byNo[no]
            if (existing == null) buildEmptyWeek(no, fallbackMonday) else normalizeWeek(existing, fallbackMonday)
        }
    }

    private fun inferMonday(week: Week): LocalDate? {
        if (week.monday.isNotBlank()) return parseIsoDate(week.monday)
        parseIsoDate(week.sunday)?.let { return it.minusDays(6) }
        week.days.firstNotNullOfOrNull { day ->
            parseIsoDate(day.date)?.let { date ->
                val offset = if (day.weekday in 1..7) day.weekday - 1 else date.dayOfWeek.value - 1
                date.minusDays(offset.toLong())
            }
        }?.let { return it }
        return week.lessons.firstNotNullOfOrNull { lesson ->
            parseIsoDate(lesson.date)?.let { date ->
                date.minusDays((date.dayOfWeek.value - 1).toLong())
            }
        }
    }

    private fun normalizeWeek(week: Week, fallbackMonday: LocalDate): Week {
        if (week.monday.isNotBlank() && week.sunday.isNotBlank() && week.days.isNotEmpty()) {
            return week
        }
        val monday = week.monday.ifBlank { fallbackMonday.toString() }
        val baseMonday = parseIsoDate(monday) ?: fallbackMonday
        val sunday = week.sunday.ifBlank { baseMonday.plusDays(6).toString() }
        val days = week.days.ifEmpty {
            (0 until 7).map { offset ->
                WeekDay(baseMonday.plusDays(offset.toLong()).toString(), offset + 1)
            }
        }
        return week.copy(monday = monday, sunday = sunday, days = days)
    }

    fun buildEmptyWeek(no: Int, monday: LocalDate): Week {
        val days = (0 until 7).map { offset ->
            WeekDay(monday.plusDays(offset.toLong()).toString(), offset + 1)
        }
        return Week(
            no = no,
            monday = monday.toString(),
            sunday = monday.plusDays(6).toString(),
            days = days,
            lessons = emptyList(),
        )
    }

    //优先按真实日期定位周次，避免旧缓存停在过去或周末提前跳到下一周。
    fun currentWeekIndexOf(
        weeks: List<Week>,
        currentWeekNo: Int,
        today: LocalDate = LocalDate.now(),
    ): Int {
        if (weeks.isEmpty()) return HOLIDAY_WEEK_INDEX
        val todayIso = today.toString()
        val byCurrent = weeks.indexOfFirst { it.no == currentWeekNo }
        if (byCurrent >= 0 && weeks[byCurrent].days.any { it.date == todayIso }) {
            return byCurrent
        }
        val byDate = weeks.indexOfFirst { week -> week.days.any { it.date == todayIso } }
        if (byDate >= 0) return byDate

        val datedRanges = weeks.mapIndexedNotNull { index, week ->
            val start = parseIsoDate(week.monday) ?: return@mapIndexedNotNull null
            val end = parseIsoDate(week.sunday) ?: start.plusDays(6)
            Triple(index, start, end)
        }
        if (datedRanges.isNotEmpty()) {
            val firstStart = datedRanges.minOf { it.second }
            val lastEnd = datedRanges.maxOf { it.third }
            if (today.isBefore(firstStart) || today.isAfter(lastEnd)) {
                return HOLIDAY_WEEK_INDEX
            }
            val inRange = datedRanges.firstOrNull { (_, start, end) ->
                !today.isBefore(start) && !today.isAfter(end)
            }
            if (inRange != null) return inRange.first
        }
        return byCurrent
    }

    private fun parseIsoDate(value: String): LocalDate? =
        runCatching { LocalDate.parse(value) }.getOrNull()
}
