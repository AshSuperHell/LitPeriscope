package com.luolit.app.feature.overview

import java.time.LocalDate

/** 折叠态提示语：下次什么时候、上什么。 */
internal fun nextHint(nextDay: NextClassDay?, today: LocalDate): String {
    if (nextDay == null) return "本学期没有更晚的课了"
    val lesson = nextDay.first
    val more = if (nextDay.lessons.size > 1) " 等 ${nextDay.lessons.size} 节" else ""
    return "${nextDayLabel(nextDay.date, today)} ${lesson.startTime} · ${lesson.course}$more"
}
