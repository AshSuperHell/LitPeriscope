package com.luolit.app.feature.schedule

import com.luolit.app.core.model.CourseColor
import com.luolit.app.core.model.Lesson
import com.luolit.app.core.model.ScheduleWeeks
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.Week
import com.luolit.app.core.model.mdLabel
import java.time.LocalDate

fun scheduleUiStateOf(
    snapshot: Snapshot?,
    weekIndex: Int,
    viewMode: ScheduleViewMode = ScheduleViewMode.Week,
    isLoading: Boolean = false,
    isRefreshing: Boolean = false,
    readOnly: Boolean = false,
    error: String? = null,
    today: LocalDate = LocalDate.now(),
    nowMinute: Int = nowMinuteOf(),
): ScheduleUiState {
    val data = snapshot?.data
    val weeks = ScheduleWeeks.pad(data?.weeks.orEmpty())
    if (weeks.isEmpty()) {
        return ScheduleUiState(
            isLoading = isLoading,
            isRefreshing = isRefreshing,
            readOnly = readOnly,
            termLabel = data?.term?.label.orEmpty(),
            viewMode = viewMode,
            nowMinute = nowMinute,
            error = error,
        )
    }

    val currentWeekIndex = ScheduleWeeks.currentWeekIndexOf(weeks, data?.currentWeek ?: 0, today)
    val isHoliday = currentWeekIndex < 0
    val showingHoliday = isHoliday && weekIndex < 0
    val todayIso = today.toString()
    val currentNo = weeks.getOrNull(currentWeekIndex)?.no ?: 0
    val weekPages = weeks.map { w ->
        ScheduleWeekPageUi(
            no = w.no,
            monthLabel = w.monthLabel(),
            days = w.toDayUis(todayIso = todayIso, nowMinute = nowMinute),
        )
    }
    val weekUis = weeks.map { w -> w.toWeekUi(currentNo = currentNo, todayIso = todayIso) }

    if (showingHoliday) {
        return ScheduleUiState(
            isLoading = isLoading,
            isRefreshing = isRefreshing,
            readOnly = readOnly,
            termLabel = data?.term?.label.orEmpty(),
            weeks = weekUis,
            weekIndex = ScheduleWeeks.HOLIDAY_WEEK_INDEX,
            weekPages = weekPages,
            isCurrentWeek = false,
            viewMode = viewMode,
            nowMinute = nowMinute,
            error = error,
            isHoliday = true,
            showingHoliday = true,
        )
    }

    val index = if (!isHoliday && weekIndex == ScheduleWeeks.HOLIDAY_WEEK_INDEX) {
        currentWeekIndex
    } else {
        weekIndex.coerceIn(0, weeks.lastIndex)
    }
    val week = weeks[index]
    val currentPage = weekPages[index]

    return ScheduleUiState(
        isLoading = isLoading,
        isRefreshing = isRefreshing,
        readOnly = readOnly,
        termLabel = data?.term?.label.orEmpty(),
        weeks = weekUis,
        weekIndex = index,
        weekRange = week.rangeLabel(),
        monthLabel = currentPage.monthLabel,
        days = currentPage.days,
        weekPages = weekPages,
        lessonCount = week.lessons.size,
        isCurrentWeek = !isHoliday && index == currentWeekIndex,
        viewMode = viewMode,
        nowMinute = nowMinute,
        error = error,
        isHoliday = isHoliday,
        showingHoliday = false,
    )
}

fun weekdayLabel(weekday: Int): String = com.luolit.app.core.model.weekdayLabel(weekday - 1)

//同一门课在任何一周、任何一次启动都得是同一种颜色，否则用户会以为换了课。
fun courseColorIndex(course: String): Int = CourseColor.indexOf(course)

private fun Week.toDayUis(todayIso: String, nowMinute: Int): List<ScheduleDayUi> =
    days.map { day ->
        val lessons = lessonsOn(day.date)
        val isToday = day.date == todayIso
        val parsedDate = runCatching { LocalDate.parse(day.date) }.getOrNull()
        val label = weekdayLabel(day.weekday)
        ScheduleDayUi(
            date = day.date,
            weekday = day.weekday,
            weekdayLabel = label,
            dateLabel = parsedDate?.mdLabel() ?: day.date,
            isToday = isToday,
            lessons = lessons.map { lesson ->
                lesson.toLessonUi(isToday = isToday, nowMinute = nowMinute)
            },
            shortWeekday = label.removePrefix("周"),
            dayOfMonth = parsedDate?.dayOfMonth?.toString().orEmpty(),
        )
    }

private fun Week.toWeekUi(currentNo: Int, todayIso: String): ScheduleWeekUi {
    val courses = lessons.map { it.course }.distinct().size
    val badge = when {
        no == currentNo -> "本周"
        days.any { it.date == todayIso } -> "含今天"
        else -> ""
    }
    return ScheduleWeekUi(
        index = no,
        no = no,
        range = rangeLabel(),
        detail = if (lessons.isEmpty()) "没有课" else "${lessons.size} 节 · $courses 门",
        badge = badge,
    )
}

private fun Week.rangeLabel(): String {
    val from = runCatching { LocalDate.parse(monday).mdLabel() }.getOrDefault(monday)
    val to = runCatching { LocalDate.parse(sunday).mdLabel() }.getOrDefault(sunday)
    return "$from – $to"
}

private fun Week.monthLabel(): String {
    val iso = monday.ifBlank { days.firstOrNull()?.date.orEmpty() }
    val month = runCatching { LocalDate.parse(iso).monthValue }.getOrNull() ?: return ""
    return "${month}月"
}

private fun Lesson.toLessonUi(isToday: Boolean, nowMinute: Int): ScheduleLessonUi {
    val ongoing = isToday && nowMinute >= startMinute && nowMinute < endMinute
    val done = isToday && nowMinute >= endMinute
    return ScheduleLessonUi(
        course = course,
        teacher = teacher,
        place = place,
        startTime = startTime,
        endTime = endTime,
        sectionLabel = sectionLabel,
        startSection = startSection,
        ongoing = ongoing,
        done = done,
        colorIndex = courseColorIndex(course),
        startMinute = startMinute,
        endMinute = endMinute,
        shortPlace = shortPlaceOf(place),
        campus = campusOf(place),
        weekNumber = weekNumber,
    )
}

fun nowMinuteOf(now: java.time.LocalTime = java.time.LocalTime.now()): Int = now.hour * 60 + now.minute

fun emptyWeekMessage(state: ScheduleUiState): String =
    if (state.readOnly) {
        "本地缓存里这一周没有排课，也可能是还没同步过。"
    } else {
        "可能放假，或者课表还没下发。"
    }