package com.openlit.litkoi.feature.calendar

import java.time.LocalDate
import java.time.YearMonth

data class SchoolCalendarTerm(
    val schoolName: String,
    val termTitle: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val examWeekNos: Set<Int>,
    val weekdayHolidays: Map<LocalDate, String>,
    val monthNotes: Map<YearMonth, String>,
    val milestoneGroups: List<SchoolCalendarMilestoneGroup>,
    val sourceNote: String = "数据来源于学校教务处",
)

data class SchoolCalendarMilestone(
    val title: String,
    val value: String,
    val subtitle: String? = null,
)

data class SchoolCalendarMilestoneGroup(
    val key: String,
    val header: String,
    val items: List<SchoolCalendarMilestone>,
)

object SchoolCalendarData {
    val Term2026Autumn = SchoolCalendarTerm(
        schoolName = "洛阳理工学院",
        termTitle = "2026-2027 学年第一学期",
        startDate = LocalDate.of(2026, 9, 7),
        endDate = LocalDate.of(2027, 1, 17),
        examWeekNos = setOf(19),
        weekdayHolidays = mapOf(
            LocalDate.of(2026, 9, 25) to "中秋节",
            LocalDate.of(2026, 10, 1) to "国庆节",
            LocalDate.of(2026, 10, 2) to "国庆节",
            LocalDate.of(2026, 10, 5) to "国庆节",
            LocalDate.of(2026, 10, 6) to "国庆节",
            LocalDate.of(2026, 10, 7) to "国庆节",
            LocalDate.of(2027, 1, 1) to "元旦",
        ),
        monthNotes = mapOf(
            YearMonth.of(2026, 9) to "9月25日–27日 中秋放假",
            YearMonth.of(2026, 10) to "10月1日–7日 国庆放假",
            YearMonth.of(2027, 1) to "1月1日–3日 元旦放假 · 第19周停课考试",
        ),
        milestoneGroups = listOf(
            SchoolCalendarMilestoneGroup(
                key = "opening",
                header = "开学与军训",
                items = listOf(
                    SchoolCalendarMilestone(
                        title = "2023–2025级学生报到",
                        value = "2026年9月5日、9月6日",
                    ),
                    SchoolCalendarMilestone(
                        title = "2023–2025级学生上课",
                        value = "2026年9月7日",
                    ),
                    SchoolCalendarMilestone(
                        title = "2026级新生报到",
                        value = "2026年9月11日、9月12日",
                    ),
                    SchoolCalendarMilestone(
                        title = "2026级专升本学生上课",
                        value = "2026年9月14日",
                    ),
                    SchoolCalendarMilestone(
                        title = "2026级新生军训",
                        value = "2026年9月14日–9月30日",
                    ),
                    SchoolCalendarMilestone(
                        title = "2026级新生上课",
                        value = "2026年10月8日",
                    ),
                ),
            ),
            SchoolCalendarMilestoneGroup(
                key = "exam-holiday",
                header = "考试与放假",
                items = listOf(
                    SchoolCalendarMilestone(
                        title = "停课考试",
                        subtitle = "第19周",
                        value = "2027年1月11日–1月17日",
                    ),
                    SchoolCalendarMilestone(
                        title = "学生放假",
                        value = "2027年1月18日起",
                    ),
                ),
            ),
        ),
    )
}
