package com.luolit.app.feature.tasks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luolit.app.model.ScheduledTask
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme
import java.time.YearMonth

@Composable
internal fun TaskYearPreview(
    year: Int,
    tasks: List<ScheduledTask>,
    selectedDay: Long,
    today: Long,
    onSelectDay: (Long) -> Unit,
) {
    val months = remember(year) { (1..12).map { YearMonth.of(year, it) } }
    val firstDay = months.first().atDay(1).toEpochDay()
    val lastDay = months.last().atEndOfMonth().toEpochDay()
    val (planned, completed) = remember(year, tasks) {
        val days = (lastDay - firstDay + 1).toInt()
        val planned = IntArray(days)
        val completed = IntArray(days)
        tasks.forEach { task ->
            task.occurrenceDays(firstDay, lastDay).forEach { day ->
                val index = (day - firstDay).toInt()
                planned[index]++
                if (day in task.completedDays) completed[index]++
            }
        }
        planned to completed
    }
    val scheme = MochiTheme.colorScheme
    val selectDay by rememberUpdatedState(onSelectDay)
    val measurer = rememberTextMeasurer(cacheSize = 31)
    val dayStyle = MochiTheme.textStyles.labelSmall.copy(fontSize = 8.sp, lineHeight = 10.sp)
    val dayLabels = remember(measurer, dayStyle) { (1..31).map { measurer.measure(it.toString(), style = dayStyle) } }
    val cardColors = MochiButtonDefaults.colors(MochiButtonStyle.Tonal).copy(
        container = scheme.surfaceContainerLowest,
        content = scheme.onSurface,
    )

    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        val columns = if (maxWidth >= 560.dp) 4 else 3
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            months.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { month ->
                        val start = month.atDay(1)
                        val weekdayOffset = start.dayOfWeek.value - 1
                        val startDay = start.toEpochDay()
                        val endDay = month.atEndOfMonth().toEpochDay()
                        val startIndex = (startDay - firstDay).toInt()
                        val endIndex = (endDay - firstDay).toInt()
                        val count = (startIndex..endIndex).sumOf { planned[it] }
                        val done = (startIndex..endIndex).sumOf { completed[it] }
                        val isCurrentMonth = today in startDay..endDay
                        MochiButton(
                            onClick = {
                                val firstPlanned = (startIndex..endIndex).firstOrNull { planned[it] > 0 }
                                selectDay(
                                    if (selectedDay in startDay..endDay) selectedDay
                                    else firstPlanned?.let { firstDay + it } ?: startDay,
                                )
                            },
                            modifier = Modifier.weight(1f).semantics {
                                contentDescription = "${year}年${month.monthValue}月，${count}项排期，${done}项完成"
                            },
                            style = MochiButtonStyle.Tonal,
                            colors = cardColors,
                            cornerRadius = 14.dp,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp),
                        ) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(
                                        "${month.monthValue}月",
                                        style = MochiTheme.textStyles.labelMedium.let {
                                            if (isCurrentMonth) it.copy(fontWeight = FontWeight.Bold) else it
                                        },
                                        maxLines = 1,
                                    )
                                    if (count > 0) {
                                        Text(
                                            count.toString(),
                                            style = MochiTheme.textStyles.labelSmall,
                                            color = scheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                Canvas(
                                    Modifier.fillMaxWidth().height(66.dp)
                                        .pointerInput(startDay, endDay, weekdayOffset) {
                                            detectTapGestures { tap ->
                                                val column = (tap.x * 7 / size.width).toInt().coerceIn(0, 6)
                                                val row = (tap.y * 6 / size.height).toInt().coerceIn(0, 5)
                                                val day = startDay + row * 7 + column - weekdayOffset
                                                if (day in startDay..endDay) selectDay(day)
                                            }
                                        },
                                ) {
                                    val cellWidth = size.width / 7
                                    val cellHeight = size.height / 6
                                    val markWidth = (cellWidth - 2.dp.toPx()).coerceAtLeast(1f)
                                    val markHeight = (cellHeight - 2.dp.toPx()).coerceAtLeast(1f)
                                    for (index in startIndex..endIndex) {
                                        val cell = weekdayOffset + index - startIndex
                                        val color = when {
                                            planned[index] == 0 -> scheme.onSurface.copy(alpha = .11f)
                                            planned[index] == completed[index] -> scheme.tertiary
                                            else -> scheme.primary
                                        }
                                        drawRoundRect(
                                            color,
                                            topLeft = Offset((cell % 7) * cellWidth, (cell / 7) * cellHeight),
                                            size = Size(markWidth, markHeight),
                                            cornerRadius = CornerRadius(2.dp.toPx()),
                                        )
                                        val text = dayLabels[index - startIndex]
                                        val textColor = when {
                                            planned[index] == 0 -> scheme.onSurfaceVariant
                                            planned[index] == completed[index] -> scheme.onTertiary
                                            else -> scheme.onPrimary
                                        }
                                        drawText(
                                            text,
                                            color = textColor,
                                            topLeft = Offset(
                                                (cell % 7) * cellWidth + (markWidth - text.size.width) / 2,
                                                (cell / 7) * cellHeight + (markHeight - text.size.height) / 2,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
