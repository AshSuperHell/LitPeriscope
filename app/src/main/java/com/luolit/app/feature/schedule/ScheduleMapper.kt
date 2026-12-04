package com.luolit.app.feature.schedule

import com.luolit.app.core.model.CourseColor
import com.luolit.app.core.model.Lesson
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.Week
import java.time.LocalDate

private val WEEKDAYS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private val MONTH_DAY = java.time.format.DateTimeFormatter.ofPattern("M月d日")

private fun LocalDate.mdLabel(): String = format(MONTH_DAY)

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
            error = error,
        )
    }

    val index = weekIndex.coerceIn(0, weeks.lastIndex)
    val week = weeks[index]
    val todayIso = today.toString()
    // 「本周」用教务给的 currentWeek（教学周序号），不是下标：
    // 学期中途拉的数据，第一周的 no 可能是 8
    val currentNo = data?.currentWeek ?: 0

    return ScheduleUiState(
        isLoading = isLoading,
        isRefreshing = isRefreshing,
        readOnly = readOnly,
        termLabel = data?.term?.label.orEmpty(),
        weeks = weeks.map { w -> w.toWeekUi(currentNo = currentNo, todayIso = todayIso) },
        weekIndex = index,
        weekRange = week.rangeLabel(),
        days = week.days.map { day ->
            val lessons = week.lessonsOn(day.date)
            val isToday = day.date == todayIso
            ScheduleDayUi(
                date = day.date,
                weekday = day.weekday,
                weekdayLabel = weekdayLabel(day.weekday),
                dateLabel = runCatching { LocalDate.parse(day.date).mdLabel() }.getOrDefault(day.date),
                isToday = isToday,
                lessons = lessons.map { lesson ->
                    lesson.toLessonUi(isToday = isToday, nowMinute = nowMinute)
                },
            )
        },
        lessonCount = week.lessons.size,
        isCurrentWeek = week.no == currentNo,
        error = error,
    )
}

/** 「周一」；超出 1..7 的脏数据原样给个空串，不抛异常。 */
fun weekdayLabel(weekday: Int): String = WEEKDAYS.getOrElse(weekday - 1) { "" }

/**
 * 课程色的稳定下标。
 *
 * 同一门课在任何一周、任何一次启动都得是同一种颜色，否则用户会以为换了课。
 * 算法在 [com.luolit.app.core.model.CourseColor] —— 桌面小组件也要用同一份，
 * 两边各算一遍就会出现「课表紫色、桌面蓝色」。
 */
fun courseColorIndex(course: String): Int = CourseColor.indexOf(course)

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