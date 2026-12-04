package com.luolit.app.feature.overview

import com.luolit.app.core.model.mdLabel
import com.luolit.app.core.model.weekdayLabel
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 折叠态提示语：下次上什么课、什么时候。
 *
 * **课名在前、时间在后**。这一行只有一行宽度，真机上「周一 12月7日 10:00 · 算法设计与分析」
 * 会把课名截成「算法设计与分…」—— 日期占了大半行，最要紧的那个信息反而读不到。
 * 反过来写就总是先看到课名，时间被截掉也不影响判断。
 */
internal fun nextHint(nextDay: NextClassDay?, today: LocalDate): String {
    if (nextDay == null) return "本学期没有更晚的课了"
    val lesson = nextDay.first
    val more = if (nextDay.lessons.size > 1) " 等 ${nextDay.lessons.size} 节" else ""
    return "${lesson.course}$more · ${shortDayLabel(nextDay.date, today)} ${lesson.startTime}"
}

/**
 * 更短的日期说法：一周内只用「明天」/「周三」，超过一周才带月日。
 *
 * [nextDayLabel] 给的是「周一 12月7日」，塞进这行太长；这里去掉月日 ——
 * 「明天」「后天」本身就够清楚，而「周三」在一周内不会歧义。
 */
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