package com.openlit.litkoi.feature.calendar

import java.time.LocalDate

enum class CalendarDayKind {
    Normal,
    Weekend,
    Holiday,
    ExamWeek,
}

data class CalendarDayCellUi(
    val date: LocalDate?,
    val dayText: String,
    val kind: CalendarDayKind,
    val isToday: Boolean,
    val holidayName: String? = null,
)

data class CalendarWeekRowUi(
    val weekNo: Int,
    val isCurrentWeek: Boolean,
    val isExamWeek: Boolean,
    val days: List<CalendarDayCellUi>,
)

data class CalendarMonthUi(
    val key: String,
    val year: Int,
    val month: Int,
    val title: String,
    val shortLabel: String,
    val footer: String?,
    val isCurrentMonth: Boolean,
    val rows: List<CalendarWeekRowUi>,
)

data class CalendarMilestoneUi(
    val title: String,
    val value: String,
    val subtitle: String? = null,
)

data class CalendarMilestoneGroupUi(
    val key: String,
    val header: String,
    val items: List<CalendarMilestoneUi>,
)

data class SchoolCalendarUiState(
    val schoolName: String,
    val termTitle: String,
    val rangeLabel: String,
    val weekCountLabel: String,
    val statusLabel: String,
    val statusHighlighted: Boolean,
    val currentWeekNo: Int?,
    val currentMonthKey: String?,
    val months: List<CalendarMonthUi>,
    val milestoneGroups: List<CalendarMilestoneGroupUi>,
    val sourceNote: String = "数据来源于学校教务处",
)
