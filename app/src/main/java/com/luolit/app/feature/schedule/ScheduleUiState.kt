package com.luolit.app.feature.schedule

enum class ScheduleViewMode(val key: String) {
    Week("week"),
    Day("day"),
    ;

    companion object {
        fun of(key: String?): ScheduleViewMode = when (key?.trim()?.lowercase()) {
            "day" -> Day
            else -> Week
        }
    }
}

data class ScheduleUiState(
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val readOnly: Boolean = false,
    val termLabel: String = "",
    val weeks: List<ScheduleWeekUi> = emptyList(),
    val weekIndex: Int = 0,
    val weekRange: String = "",
    val monthLabel: String = "",
    val days: List<ScheduleDayUi> = emptyList(),
    val weekPages: List<ScheduleWeekPageUi> = emptyList(),
    val lessonCount: Int = 0,
    val isCurrentWeek: Boolean = false,
    val viewMode: ScheduleViewMode = ScheduleViewMode.Week,
    val nowMinute: Int = -1,
    val error: String? = null,
    //课表区域左右滑切周时，往后翻到这一周为止，教务给的周次常常比实际上课多出几周空周，滑进去只会看到一页页「没有排课」。
    val lastLessonWeekIndex: Int = -1,
) {
    val canSwipeToPreviousWeek: Boolean
        get() = weeks.isNotEmpty() && weekIndex > 0

    val canSwipeToNextWeek: Boolean
        get() = weeks.isNotEmpty() && weekIndex < lastLessonWeekIndex

    //周视图内部横轴右界：正常在有课区间内停在最后一个有课的周； 若从下拉手动选到了尾部空周，则停在当前周（不能继续往后滑，但能往回滑到有课周）。
    val maxSwipeWeekIndex: Int
        get() = if (weeks.isEmpty()) -1 else maxOf(lastLessonWeekIndex, weekIndex).coerceAtLeast(0)

    val visibleGridDays: List<ScheduleDayUi>
        get() {
            if (days.size <= 5) return days
            val hasWeekendLessons = days.any { it.weekday >= 6 && it.lessons.isNotEmpty() }
            return if (hasWeekendLessons) days else days.take(5)
        }
}

data class ScheduleWeekUi(
    val index: Int,
    val no: Int,
    val range: String,
    val detail: String,
    val badge: String,
)

data class ScheduleWeekPageUi(
    val no: Int,
    val monthLabel: String,
    val days: List<ScheduleDayUi>,
) {
    val isEmpty: Boolean get() = days.all { it.isEmpty }

    val visibleGridDays: List<ScheduleDayUi>
        get() {
            if (days.size <= 5) return days
            val hasWeekendLessons = days.any { it.weekday >= 6 && it.lessons.isNotEmpty() }
            return if (hasWeekendLessons) days else days.take(5)
        }
}

data class ScheduleDayUi(
    val date: String,
    val weekday: Int,
    val weekdayLabel: String,
    val dateLabel: String,
    val isToday: Boolean,
    val lessons: List<ScheduleLessonUi>,
    val shortWeekday: String = weekdayLabel.removePrefix("周"),
    val dayOfMonth: String = "",
) {
    val isEmpty: Boolean get() = lessons.isEmpty()
}

data class ScheduleLessonUi(
    val course: String,
    val teacher: String,
    val place: String,
    val startTime: String,
    val endTime: String,
    val sectionLabel: String,
    val startSection: Int,
    val ongoing: Boolean,
    val done: Boolean,
    val colorIndex: Int,
    val startMinute: Int = 0,
    val endMinute: Int = 0,
    val shortPlace: String = "",
    val campus: String = "",
    val weekNumber: Int = 0,
)
