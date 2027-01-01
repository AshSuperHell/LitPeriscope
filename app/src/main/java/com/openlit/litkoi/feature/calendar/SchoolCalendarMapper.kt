package com.openlit.litkoi.feature.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

object SchoolCalendarMapper {
    private val FullDateFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日")

    fun build(
        today: LocalDate,
        term: SchoolCalendarTerm = SchoolCalendarData.Term2026Autumn,
    ): SchoolCalendarUiState {
        val totalDays = ChronoUnit.DAYS.between(term.startDate, term.endDate)
        val totalWeeks = (totalDays / 7L).toInt() + 1

        val currentWeekNo = if (!today.isBefore(term.startDate) && !today.isAfter(term.endDate)) {
            (ChronoUnit.DAYS.between(term.startDate, today) / 7L).toInt() + 1
        } else {
            null
        }

        val statusLabel: String
        val statusHighlighted: Boolean
        when {
            currentWeekNo != null && currentWeekNo in term.examWeekNos -> {
                statusLabel = "第 ${currentWeekNo} 周 · 停课考试"
                statusHighlighted = true
            }

            currentWeekNo != null -> {
                statusLabel = "第 ${currentWeekNo} 周"
                statusHighlighted = true
            }

            today.isBefore(term.startDate) -> {
                statusLabel = "距开学 ${ChronoUnit.DAYS.between(today, term.startDate)} 天"
                statusHighlighted = false
            }

            else -> {
                statusLabel = "已放假"
                statusHighlighted = false
            }
        }

        //按月再按周拆分，跨月周在两个月卡片中各呈现所属日期，空位补空单元格。
        val daysByMonth = LinkedHashMap<YearMonth, MutableList<LocalDate>>()
        var cursor = term.startDate
        while (!cursor.isAfter(term.endDate)) {
            val ym = YearMonth.from(cursor)
            daysByMonth.getOrPut(ym) { mutableListOf() }.add(cursor)
            cursor = cursor.plusDays(1)
        }

        val months = daysByMonth.map { (ym, monthDates) ->
            val rowsByWeek = LinkedHashMap<Int, Array<CalendarDayCellUi?>>()
            monthDates.forEach { date ->
                val weekNo = (ChronoUnit.DAYS.between(term.startDate, date) / 7L).toInt() + 1
                val cells = rowsByWeek.getOrPut(weekNo) { arrayOfNulls(7) }
                val colIndex = date.dayOfWeek.value - 1
                val holidayName = term.weekdayHolidays[date]
                val isWeekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
                val isExamWeek = weekNo in term.examWeekNos
                val kind = when {
                    holidayName != null -> CalendarDayKind.Holiday
                    isWeekend -> CalendarDayKind.Weekend
                    isExamWeek -> CalendarDayKind.ExamWeek
                    else -> CalendarDayKind.Normal
                }
                cells[colIndex] = CalendarDayCellUi(
                    date = date,
                    dayText = date.dayOfMonth.toString(),
                    kind = kind,
                    isToday = date == today,
                    holidayName = holidayName,
                )
            }

            val rows = rowsByWeek.map { (weekNo, cells) ->
                CalendarWeekRowUi(
                    weekNo = weekNo,
                    isCurrentWeek = currentWeekNo == weekNo,
                    isExamWeek = weekNo in term.examWeekNos,
                    days = cells.map { cell ->
                        cell ?: CalendarDayCellUi(
                            date = null,
                            dayText = "",
                            kind = CalendarDayKind.Normal,
                            isToday = false,
                        )
                    },
                )
            }

            val isCurrentMonth = currentWeekNo != null && YearMonth.from(today) == ym
            CalendarMonthUi(
                key = ym.toString(),
                year = ym.year,
                month = ym.monthValue,
                title = "${ym.year}年${ym.monthValue}月",
                shortLabel = "${ym.monthValue}月",
                footer = term.monthNotes[ym],
                isCurrentMonth = isCurrentMonth,
                rows = rows,
            )
        }

        val currentMonthKey = months.firstOrNull { it.isCurrentMonth }?.key
        val milestoneGroups = term.milestoneGroups.map { group ->
            CalendarMilestoneGroupUi(
                key = group.key,
                header = group.header,
                items = group.items.map { item ->
                    CalendarMilestoneUi(
                        title = item.title,
                        value = item.value,
                        subtitle = item.subtitle,
                    )
                },
            )
        }

        return SchoolCalendarUiState(
            schoolName = term.schoolName,
            termTitle = term.termTitle,
            rangeLabel = "${term.startDate.format(FullDateFormatter)} – ${term.endDate.format(FullDateFormatter)}",
            weekCountLabel = "共 $totalWeeks 周",
            statusLabel = statusLabel,
            statusHighlighted = statusHighlighted,
            currentWeekNo = currentWeekNo,
            currentMonthKey = currentMonthKey,
            months = months,
            milestoneGroups = milestoneGroups,
            sourceNote = term.sourceNote,
        )
    }
}
