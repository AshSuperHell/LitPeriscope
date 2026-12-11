package com.luolit.app.feature.tasks

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@Composable
internal fun TaskDatePicker(
    days: Set<Long>,
    anchorDay: Long,
    onDaysChange: (Set<Long>) -> Unit,
    grouped: Boolean = true,
) {
    val today = LocalDate.now().toEpochDay()
    var month by remember { mutableStateOf(YearMonth.from(LocalDate.ofEpochDay(anchorDay))) }
    var preview by remember(month) { mutableStateOf<LongRange?>(null) }
    val selectedDays by rememberUpdatedState(days)
    val changeDays by rememberUpdatedState(onDaysChange)
    val scheme = MochiTheme.colorScheme
    val offset = month.atDay(1).dayOfWeek.value - 1
    val weeks = (offset + month.lengthOfMonth() + 6) / 7

    val calendar: @Composable () -> Unit = {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TaskMonthField(month, Modifier.weight(1f)) { month = it }
                MochiButton(
                    onClick = { month = month.minusMonths(1) },
                    enabled = month > EarliestMonth,
                    modifier = Modifier.semantics { contentDescription = "上个月" },
                    style = MochiButtonStyle.Text,
                ) { Text("‹") }
                MochiButton(
                    onClick = { month = month.plusMonths(1) },
                    enabled = month < LatestMonth,
                    modifier = Modifier.semantics { contentDescription = "下个月" },
                    style = MochiButtonStyle.Text,
                ) { Text("›") }
            }
            Row(Modifier.fillMaxWidth()) {
                "一二三四五六日".forEach {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text("周$it", style = MochiTheme.textStyles.labelSmall, color = scheme.onSurfaceVariant)
                    }
                }
            }
            Column(
                modifier = Modifier.pointerInput(month) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        fun dayAt(position: Offset): Long? {
                            if (position.x !in 0f..<size.width.toFloat() || position.y !in 0f..<size.height.toFloat()) return null
                            val row = (position.y / (DateCellHeight.roundToPx() + DateRowSpacing.roundToPx())).toInt()
                            val column = (position.x * 7 / size.width).toInt()
                            val number = row * 7 + column - offset + 1
                            return if (number in 1..month.lengthOfMonth()) month.atDay(number).toEpochDay() else null
                        }
                        val start = dayAt(down.position) ?: return@awaitEachGesture
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.size != 1) break
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed) break
                                if (!change.pressed) {
                                    preview?.let { range ->
                                        change.consume()
                                        changeDays(selectedDays + range)
                                    }
                                    break
                                }
                                if (preview == null && (change.position - down.position).getDistance() <= viewConfiguration.touchSlop) continue
                                change.consume()
                                dayAt(change.position)?.let { day ->
                                    preview = minOf(start, day)..maxOf(start, day)
                                }
                            }
                        } finally {
                            preview = null
                        }
                    }
                },
                verticalArrangement = Arrangement.spacedBy(DateRowSpacing),
            ) {
                repeat(weeks) { row ->
                    Row(Modifier.fillMaxWidth()) {
                        repeat(7) { column ->
                            val number = row * 7 + column - offset + 1
                            if (number !in 1..month.lengthOfMonth()) {
                                Box(Modifier.weight(1f).height(DateCellHeight))
                            } else {
                                val date = month.atDay(number)
                                val day = date.toEpochDay()
                                fun isSelected(date: Long) = date in days || preview?.contains(date) == true
                                val selected = isSelected(day)
                                val left = if (column > 0 && number > 1 && isSelected(day - 1)) 0.dp else 10.dp
                                val right = if (column < 6 && number < month.lengthOfMonth() && isSelected(day + 1)) 0.dp else 10.dp
                                val fill by animateColorAsState(
                                    if (selected) scheme.primary.copy(alpha = .16f) else Color.Transparent,
                                    animationSpec = tween(160),
                                    label = "日期选中色",
                                )
                                Box(
                                    Modifier.weight(1f).height(DateCellHeight)
                                        .background(fill, RoundedCornerShape(left, right, right, left))
                                        .toggleable(day in days, role = Role.Checkbox, onValueChange = { checked ->
                                            onDaysChange(if (checked) days + day else days - day)
                                        })
                                        .semantics { contentDescription = date.format(CalendarDateLabel) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val color = if (selected || day == today) scheme.primary else scheme.onSurface
                                    Text(number.toString(), style = MochiTheme.textStyles.labelMedium, color = color)
                                }
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val count = days.size + (preview?.count { it !in days } ?: 0)
                Text("已选 $count 天", style = MochiTheme.textStyles.labelSmall, color = scheme.primary)
                MochiButton(
                    onClick = { onDaysChange(emptySet()) },
                    enabled = days.isNotEmpty(),
                    style = MochiButtonStyle.Text,
                    modifier = Modifier.semantics { contentDescription = "清空所选日期" },
                ) { Text("清空") }
            }
        }
    }
    if (grouped) MochiListSection(content = calendar) else calendar()
}

internal val CalendarDateLabel = DateTimeFormatter.ofPattern("yyyy年M月d日")
private val DateCellHeight = 36.dp
private val DateRowSpacing = 3.dp
private val EarliestMonth = YearMonth.from(TaskFirstDate)
private val LatestMonth = YearMonth.from(TaskLastDate)
