package com.openlit.litkoi.feature.overview

import com.openlit.litkoi.core.model.mdLabel
import com.openlit.litkoi.core.model.weekdayLabel
import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal fun nextHint(nextDay: NextClassDay?, today: LocalDate): String {
    if (nextDay == null) return "本学期没有更晚的课了"
    val lesson = nextDay.first
    val more = if (nextDay.lessons.size > 1) " 等 ${nextDay.lessons.size} 节" else ""
    return "${lesson.course}$more · ${shortDayLabel(nextDay.date, today)} ${lesson.startTime}"
}

internal fun shortDayLabel(date: LocalDate, today: LocalDate): String {
    val days = ChronoUnit.DAYS.between(today, date).toInt()
    return when (days) {
        0 -> "今天"
        1 -> "明天"
        2 -> "后天"
        in 3..6 -> weekdayLabel(date.dayOfWeek.value - 1)
        else -> date.mdLabel()
    }
}