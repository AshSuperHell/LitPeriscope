package com.openlit.litkoi.feature.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.openlit.litkoi.core.designsystem.component.LitCardTitle
import com.openlit.litkoi.core.designsystem.component.LitStatusPill
import com.openlit.litkoi.core.designsystem.component.emph
import com.openlit.litkoi.core.designsystem.component.litCardPadding
import com.openlit.litkoi.core.designsystem.theme.LitTheme
import com.openlit.litkoi.core.model.weekdayLabelOfIso
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

private val WeekdayHeaders = listOf("一", "二", "三", "四", "五", "六", "日")
private val WeekColumnWidth = 32.dp
private val WeekGridSpacing = 4.dp
private val DayCellShape = RoundedCornerShape(8.dp)

@Composable
fun SchoolCalendarScreen(
    modifier: Modifier = Modifier,
    today: LocalDate = remember { LocalDate.now() },
    term: SchoolCalendarTerm = SchoolCalendarData.Term2026Autumn,
) {
    val state = remember(today, term) { SchoolCalendarMapper.build(today, term) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var selectedDate by remember { mutableStateOf<LocalDate?>(null) }

    val monthStartIndex = 2
    val scheduleStartIndex = monthStartIndex + state.months.size

    val activeChipKey by remember(state.months, listState) {
        derivedStateOf {
            val firstVisible = listState.firstVisibleItemIndex
            when {
                firstVisible >= scheduleStartIndex -> "milestones"
                firstVisible >= monthStartIndex -> {
                    state.months.getOrNull(firstVisible - monthStartIndex)?.key
                }

                else -> state.currentMonthKey ?: state.months.firstOrNull()?.key
            }
        }
    }

    MochiLazyCompactTitleScaffold(
        title = "校历",
        modifier = modifier,
        listState = listState,
        navigationIcon = { MochiBackButton() },
    ) {
        item(key = "summary") {
            CalendarSummaryCard(state = state)
        }

        item(key = "month-jump") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.months.forEachIndexed { index, month ->
                    MochiChip(
                        label = month.shortLabel,
                        selected = activeChipKey == month.key,
                        onClick = {
                            scope.launch {
                                listState.animateScrollToItem(monthStartIndex + index)
                            }
                        },
                    )
                }
                if (state.milestoneGroups.isNotEmpty()) {
                    MochiChip(
                        label = "日程",
                        selected = activeChipKey == "milestones",
                        onClick = {
                            scope.launch {
                                listState.animateScrollToItem(scheduleStartIndex)
                            }
                        },
                    )
                }
            }
        }

        state.months.forEach { month ->
            item(key = "month-${month.key}") {
                val monthSelected = selectedDate?.takeIf { YearMonth.from(it).toString() == month.key }
                CalendarMonthCard(
                    month = month,
                    selectedDate = monthSelected,
                    onSelectDate = { date ->
                        selectedDate = if (selectedDate == date) null else date
                    },
                )
            }
        }

        state.milestoneGroups.forEach { group ->
            item(key = "milestone-${group.key}") {
                MochiListSection(header = group.header) {
                    group.items.forEach { item ->
                        MochiListRow(
                            title = item.title,
                            subtitle = item.subtitle,
                            value = item.value,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarSummaryCard(state: SchoolCalendarUiState) {
    val scheme = MochiTheme.colorScheme
    val examAccent = examAccentColor(scheme.isDark)
    val restColor = restContainerColor(scheme.primary, scheme.isDark, holiday = true)

    MochiListSection(footer = state.sourceNote) {
        Column(Modifier.litCardPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LitCardTitle(
                    text = state.termTitle,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.weight(1f))
                if (state.statusHighlighted) {
                    LitStatusPill(text = state.statusLabel, color = scheme.primary)
                } else {
                    LitStatusPill(
                        text = state.statusLabel,
                        color = scheme.onSurfaceVariant,
                        container = scheme.surfaceContainerHigh,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = state.rangeLabel,
                    style = emph(MochiTheme.textStyles.body, FontWeight.SemiBold),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = state.weekCountLabel,
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LegendItem(color = restColor, label = "放假 / 周末")
                LegendItem(color = examContainerColor(examAccent, scheme.isDark), label = "停课考试")
                LegendItem(color = scheme.primary, label = "今天")
            }
        }
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun CalendarMonthCard(
    month: CalendarMonthUi,
    selectedDate: LocalDate?,
    onSelectDate: (LocalDate) -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val examAccent = examAccentColor(scheme.isDark)

    MochiListSection(header = month.title, footer = month.footer) {
        Column(
            modifier = Modifier.litCardPadding(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        val x = (WeekColumnWidth + WeekGridSpacing / 2).toPx()
                        drawLine(
                            color = scheme.outlineVariant,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 1.dp.toPx(),
                        )
                    },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(WeekGridSpacing),
                    ) {
                        Text(
                            text = "周",
                            style = MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.width(WeekColumnWidth),
                        )
                        WeekdayHeaders.forEachIndexed { index, label ->
                            Text(
                                text = label,
                                style = emph(
                                    MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
                                    if (index >= 5) FontWeight.Medium else FontWeight.Normal,
                                ),
                                color = if (index >= 5) scheme.primary else scheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(scheme.outlineVariant),
                    )

                    month.rows.forEach { row ->
                        CalendarWeekRow(
                            row = row,
                            selectedDate = selectedDate,
                            examAccent = examAccent,
                            onSelectDate = onSelectDate,
                        )
                    }
                }
            }

            selectedDate?.let { date ->
                val hit = month.rows.firstNotNullOfOrNull { row ->
                    row.days.firstOrNull { it.date == date }?.let { cell -> row to cell }
                }
                if (hit != null) {
                    val (row, cell) = hit
                    val label = buildSelectedDateLabel(date, row, cell)
                    Spacer(Modifier.height(2.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(scheme.surfaceContainerHigh)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = label,
                            style = emph(MochiTheme.textStyles.footnote, FontWeight.Medium),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarWeekRow(
    row: CalendarWeekRowUi,
    selectedDate: LocalDate?,
    examAccent: Color,
    onSelectDate: (LocalDate) -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WeekGridSpacing),
    ) {
        Text(
            text = row.weekNo.toString(),
            style = emph(
                MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
                if (row.isCurrentWeek || row.isExamWeek) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = when {
                row.isCurrentWeek -> scheme.primary
                row.isExamWeek -> examAccent
                else -> scheme.onSurfaceVariant
            },
            maxLines = 1,
            modifier = Modifier.width(WeekColumnWidth),
        )
        row.days.forEach { cell ->
            val date = cell.date
            if (date == null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 34.dp),
                )
            } else {
                val isSelected = selectedDate == date
                val bgColor = when {
                    cell.isToday -> scheme.primary
                    cell.kind == CalendarDayKind.Holiday ->
                        restContainerColor(scheme.primary, scheme.isDark, holiday = true)

                    cell.kind == CalendarDayKind.Weekend ->
                        restContainerColor(scheme.primary, scheme.isDark, holiday = false)

                    cell.kind == CalendarDayKind.ExamWeek ->
                        examContainerColor(examAccent, scheme.isDark)

                    else -> Color.Transparent
                }
                val textColor = when {
                    cell.isToday -> scheme.onPrimary
                    cell.kind == CalendarDayKind.Holiday -> scheme.primary
                    cell.kind == CalendarDayKind.Weekend -> scheme.primary
                    cell.kind == CalendarDayKind.ExamWeek -> examAccent
                    else -> scheme.onSurface
                }
                val weight = when {
                    cell.isToday || cell.kind == CalendarDayKind.Holiday -> FontWeight.SemiBold
                    cell.kind == CalendarDayKind.ExamWeek -> FontWeight.Medium
                    else -> FontWeight.Normal
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 34.dp)
                        .clip(DayCellShape)
                        .background(bgColor)
                        .then(
                            if (isSelected) {
                                Modifier.border(
                                    width = 1.5.dp,
                                    color = if (cell.isToday) scheme.onPrimary.copy(alpha = 0.7f) else scheme.primary,
                                    shape = DayCellShape,
                                )
                            } else {
                                Modifier
                            },
                        )
                        .clickable { onSelectDate(date) }
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = cell.dayText,
                        style = emph(
                            MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
                            weight,
                        ),
                        color = textColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun buildSelectedDateLabel(
    date: LocalDate,
    row: CalendarWeekRowUi,
    cell: CalendarDayCellUi,
): String {
    val parts = buildList {
        add("${date.monthValue}月${date.dayOfMonth}日 ${weekdayLabelOfIso(date.dayOfWeek.value)}")
        add("第${row.weekNo}周")
        when {
            cell.holidayName != null -> add(cell.holidayName)
            cell.kind == CalendarDayKind.ExamWeek -> add("停课考试")
            cell.kind == CalendarDayKind.Weekend -> add("周末")
        }
        if (cell.isToday) add("今天")
    }
    return parts.joinToString(" · ")
}

private fun examAccentColor(isDark: Boolean): Color =
    if (isDark) Color(0xFFFF9F0A) else Color(0xFFD97706)

private fun examContainerColor(accent: Color, isDark: Boolean): Color =
    accent.copy(alpha = if (isDark) 0.20f else 0.12f)

private fun restContainerColor(primary: Color, isDark: Boolean, holiday: Boolean): Color =
    when {
        holiday && isDark -> primary.copy(alpha = 0.28f)
        holiday -> primary.copy(alpha = 0.16f)
        isDark -> primary.copy(alpha = 0.16f)
        else -> primary.copy(alpha = 0.09f)
    }

@Preview(name = "校历 · 浅色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun SchoolCalendarLightPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        SchoolCalendarScreen(today = LocalDate.of(2026, 10, 1))
    }
}

@Preview(name = "校历 · 深色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun SchoolCalendarDarkPreview() {
    LitTheme(darkTheme = true, dynamicColor = false) {
        SchoolCalendarScreen(today = LocalDate.of(2027, 1, 13))
    }
}

@Preview(name = "校历 · 大字号", showBackground = true, widthDp = 411, heightDp = 891, fontScale = 1.6f)
@Composable
private fun SchoolCalendarLargeFontPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        SchoolCalendarScreen(today = LocalDate.of(2026, 9, 25))
    }
}
