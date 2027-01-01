package com.openlit.litkoi.feature.schedule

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
    val isHoliday: Boolean = false,
    val showingHoliday: Boolean = false,
) {
    val canSwipeToPreviousWeek: Boolean
        get() = !showingHoliday && weeks.isNotEmpty() && weekIndex > 0

    val canSwipeToNextWeek: Boolean
        get() = !showingHoliday && weeks.isNotEmpty() && weekIndex < weeks.lastIndex

    val maxSwipeWeekIndex: Int
        get() = if (weeks.isEmpty()) -1 else weeks.lastIndex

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
