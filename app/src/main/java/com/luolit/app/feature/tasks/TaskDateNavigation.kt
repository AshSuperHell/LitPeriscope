package com.luolit.app.feature.tasks

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toPersistentList
import ui.feice.mochi.basic.MochiAlign
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiPopoverButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.picker.MochiDate
import ui.feice.mochi.picker.MochiDateFieldDefaults
import ui.feice.mochi.picker.MochiDatePicker
import ui.feice.mochi.picker.MochiWheelPicker
import ui.feice.mochi.picker.MochiWheelPickerGroup
import ui.feice.mochi.picker.toLocalDate
import java.time.LocalDate
import java.time.YearMonth

internal val TaskFirstDate = LocalDate.of(1900, 1, 1)
internal val TaskLastDate = LocalDate.of(2100, 12, 31)

@Composable
internal fun TaskDateField(
    day: Long,
    modifier: Modifier = Modifier,
    minDay: Long = TaskFirstDate.toEpochDay(),
    format: (MochiDate) -> String = { "${it.year}/${it.month}/${it.day}" },
    onDayChange: (Long) -> Unit,
) {
    val first = LocalDate.ofEpochDay(minDay).coerceIn(TaskFirstDate, TaskLastDate)
    val date = MochiDate.fromLocalDate(LocalDate.ofEpochDay(day).coerceIn(first, TaskLastDate))
    TaskDatePopover(format(date), modifier) {
        // 日期滚筒直接更新选中日期；日历的年月滚筒只翻页。
        MochiDatePicker(
            date = date,
            onDateChange = { onDayChange(it.toLocalDate().toEpochDay()) },
            min = MochiDate.fromLocalDate(first),
            max = MochiDate.fromLocalDate(TaskLastDate),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun TaskMonthField(month: YearMonth, modifier: Modifier = Modifier, onChange: (YearMonth) -> Unit) {
    TaskDatePopover("${month.year}年${month.monthValue}月", modifier) {
        MochiWheelPickerGroup(Modifier.fillMaxWidth()) {
            MochiWheelPicker(
                YearLabels, month.year - TaskFirstDate.year,
                { onChange(month.withYear(TaskFirstDate.year + it)) },
                Modifier.weight(1f),
            )
            MochiWheelPicker(
                MonthLabels, month.monthValue - 1,
                { onChange(month.withMonth(it + 1)) },
                Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun TaskDatePopover(label: String, modifier: Modifier, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val fieldColors = MochiDateFieldDefaults.colors()
    MochiPopoverButton(
        expanded = open,
        onExpandedChange = { open = it },
        modifier = modifier,
        width = 300.dp,
        contentPadding = PaddingValues(10.dp),
        buttonPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        buttonMinHeight = 36.dp,
        colors = MochiDropdownDefaults.dropdownColors(
            buttonColor = fieldColors.container,
            buttonContentColor = fieldColors.content,
        ),
        behavior = MochiDropdownDefaults.behavior(align = MochiAlign.Center),
        popover = { content() },
    ) {
        Text(label, maxLines = 1, minFontScale = .82f)
    }
}

private val YearLabels = (TaskFirstDate.year..TaskLastDate.year).map { "${it}年" }.toPersistentList()
private val MonthLabels = (1..12).map { "${it}月" }.toPersistentList()
