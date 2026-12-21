package com.luolit.app.feature.schedule

import com.luolit.app.core.model.CourseColor
import com.luolit.app.core.model.Lesson
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.Week
import com.luolit.app.core.model.mdLabel
import java.time.LocalDate

/**
 * 快照 + 周次选择 + 此刻 → 课表页 UI 状态。
 *
 * 只算「这一周要显示什么」，不碰网络也不碰磁盘。
 *
 * @param today / [nowMinute] 抽成参数是为了单测能固定「现在」：
 *   进行中、已结束、含今天标记全都依赖此刻，写死 `LocalDate.now()` 就没法断言。
 */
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
    val weeks = data?.weeks.orEmpty()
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

    val index = weekIndex.coerceIn(0, weeks.lastIndex)
    val week = weeks[index]
    val todayIso = today.toString()
    // 「本周」用教务给的 currentWeek（教学周序号），不是下标：
    // 学期中途拉的数据，第一周的 no 可能是 8
    val currentNo = data?.currentWeek ?: 0
    val weekPages = weeks.map { w ->
        ScheduleWeekPageUi(
            no = w.no,
            monthLabel = w.monthLabel(),
            days = w.toDayUis(todayIso = todayIso, nowMinute = nowMinute),
        )
    }
    val currentPage = weekPages[index]

    return ScheduleUiState(
        isLoading = isLoading,
        isRefreshing = isRefreshing,
        readOnly = readOnly,
        termLabel = data?.term?.label.orEmpty(),
        weeks = weeks.map { w -> w.toWeekUi(currentNo = currentNo, todayIso = todayIso) },
        weekIndex = index,
        weekRange = week.rangeLabel(),
        monthLabel = currentPage.monthLabel,
        days = currentPage.days,
        weekPages = weekPages,
        lessonCount = week.lessons.size,
        isCurrentWeek = week.no == currentNo,
        viewMode = viewMode,
        nowMinute = nowMinute,
        error = error,
        lastLessonWeekIndex = weeks.indexOfLast { it.lessons.isNotEmpty() },
    )
}

/**
 * 「周一」。
 *
 * 实现在 [com.luolit.app.core.model.weekdayLabel]（`core:model`），课表 / 考试 / 概览
 * 三个页面共用一份文案。这里保留同名入口是因为教务的 `weekday` 就是 1..7，
 * 调用方按 `weekday - 1` 换算成下标，语义和 core 里那个函数完全一致。
 */
fun weekdayLabel(weekday: Int): String = com.luolit.app.core.model.weekdayLabel(weekday - 1)

/**
 * 课程色的稳定下标。
 *
 * 同一门课在任何一周、任何一次启动都得是同一种颜色，否则用户会以为换了课。
 * 算法在 [com.luolit.app.core.model.CourseColor] —— 桌面小组件也要用同一份，
 * 两边各算一遍就会出现「课表紫色、桌面蓝色」。
 */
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

/** 当前时刻的分钟数（0..1439）。抽出来是为了单测好注入。 */
fun nowMinuteOf(now: java.time.LocalTime = java.time.LocalTime.now()): Int = now.hour * 60 + now.minute

/** 这一周整周没课时，空状态该说什么 —— 放假和「数据没到」是两件事。 */
fun emptyWeekMessage(state: ScheduleUiState): String =
    if (state.readOnly) {
        "本地缓存里这一周没有排课，也可能是还没同步过。"
    } else {
        "可能放假，或者课表还没下发。"
    }