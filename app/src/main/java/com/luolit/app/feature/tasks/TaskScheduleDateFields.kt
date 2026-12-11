package com.luolit.app.feature.tasks

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.model.TaskMonthPattern
import com.luolit.app.model.TaskRepeatKind
import com.luolit.app.model.TaskRepeatRule
import com.luolit.app.model.TaskRepeatUnit
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import ui.feice.mochi.basic.MochiAlign
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiPopoverButton
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.picker.MochiDateFieldDefaults
import ui.feice.mochi.picker.MochiWheelPicker
import ui.feice.mochi.theme.MochiTheme
import java.time.Month

@Composable
internal fun TaskScheduleDateFields(
    dates: Set<Long>,
    anchor: Long,
    rule: TaskRepeatRule?,
    onRuleChange: (TaskRepeatRule?) -> Unit,
    onDatesChange: (Set<Long>) -> Unit,
) {
    var showExceptions by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MochiSegmentedControl(
            selectedIndex = if (rule != null) 0 else 1,
            onSelect = { index ->
                if (index == 0 && rule == null) onRuleChange(TaskRepeatRule.starting(anchor))
                if (index == 1 && rule != null) {
                    showExceptions = false
                    onRuleChange(null)
                }
            },
            items = DateModes,
            modifier = Modifier.fillMaxWidth(),
        )
        if (rule == null) {
            TaskDatePicker(dates, anchor, onDatesChange)
        } else {
            MochiListSection(animateHeight = false) {
                RepeatRuleFields(rule, onRuleChange)
                if (rule.kind != TaskRepeatKind.Once) {
                    MochiListRow(
                        title = "增减日期",
                        onClick = { showExceptions = !showExceptions },
                        trailing = {
                            LitIcon(
                                if (showExceptions) LitIcons.ChevronUp else LitIcons.ChevronDown,
                                size = 16.dp,
                                tint = MochiTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                    AnimatedVisibility(
                        visible = showExceptions,
                        enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                        exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                    ) {
                        TaskDatePicker(dates, rule.fromDay, onDatesChange, grouped = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun RepeatRuleFields(rule: TaskRepeatRule, change: (TaskRepeatRule) -> Unit) {
    val custom = rule.kind == TaskRepeatKind.Custom
    val lunar = rule.kind == TaskRepeatKind.LunarYearly
    val once = rule.kind == TaskRepeatKind.Once
    val customMonthly = custom && rule.unit in setOf(TaskRepeatUnit.Month, TaskRepeatUnit.Year)
    val showsMonth = lunar || rule.kind == TaskRepeatKind.SolarYearly || custom && rule.unit == TaskRepeatUnit.Year
    val maxDay = when {
        lunar -> 30
        showsMonth -> Month.of(rule.month).maxLength()
        else -> 31
    }

    RepeatKindRow(rule.kind) { kind ->
        if (kind != rule.kind) {
            val monthDay = when {
                kind == TaskRepeatKind.LunarYearly -> minOf(rule.monthDay, 30)
                kind == TaskRepeatKind.SolarYearly ||
                    kind == TaskRepeatKind.Custom && rule.unit == TaskRepeatUnit.Year ->
                    minOf(rule.monthDay, Month.of(rule.month).maxLength())
                else -> rule.monthDay
            }
            val yearly = kind == TaskRepeatKind.SolarYearly || kind == TaskRepeatKind.LunarYearly
            val end = if (once && yearly) {
                maxOf(rule.untilDay, TaskRepeatRule.starting(rule.fromDay, years = 5).untilDay)
            } else rule.untilDay
            change(rule.copy(kind = kind, monthDay = monthDay, untilDay = end))
        }
    }
    if (once) {
        MochiListRow(title = "日期", trailing = {
            TaskDateField(rule.fromDay) { day ->
                change(rule.copy(fromDay = day, untilDay = TaskRepeatRule.starting(day).untilDay))
            }
        })
    } else {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TaskDateField(
                rule.fromDay,
                modifier = Modifier.weight(1f, fill = false).semantics { contentDescription = "开始日期" },
            ) { day -> change(rule.copy(fromDay = day, untilDay = maxOf(day, rule.untilDay))) }
            LitIcon(LitIcons.ArrowForward, size = 16.dp, tint = MochiTheme.colorScheme.onSurfaceVariant)
            TaskDateField(
                rule.untilDay,
                minDay = rule.fromDay,
                modifier = Modifier.weight(1f, fill = false).semantics { contentDescription = "结束日期" },
            ) { day -> change(rule.copy(untilDay = day)) }
        }
    }
    if (custom) {
        RuleNumberRow("间隔", rule.interval, 1..999) { change(rule.copy(interval = it)) }
        RepeatChips {
            TaskRepeatUnit.entries.forEach { unit ->
                MochiChip(unit.label, selected = rule.unit == unit, onClick = {
                    val day = if (unit == TaskRepeatUnit.Year) {
                        minOf(rule.monthDay, Month.of(rule.month).maxLength())
                    } else rule.monthDay
                    change(rule.copy(unit = unit, monthDay = day))
                })
            }
        }
    }
    if (rule.kind == TaskRepeatKind.Weekly || custom && rule.unit == TaskRepeatUnit.Week) {
        WeekdayChips(rule.weekdays) { day ->
            if (day !in rule.weekdays) change(rule.copy(weekdays = rule.weekdays + day))
            else if (rule.weekdays.size > 1) change(rule.copy(weekdays = rule.weekdays - day))
        }
    }
    if (showsMonth) {
        val formatMonth = if (lunar) LunarMonths::get else ::solarMonth
        RulePickerRow("月份", rule.month, 1..12, formatMonth) { month ->
            val day = if (lunar) rule.monthDay else minOf(rule.monthDay, Month.of(month).maxLength())
            change(rule.copy(month = month, monthDay = day))
        }
    }
    if (customMonthly) {
        RepeatChips {
            TaskMonthPattern.entries.forEach { pattern ->
                MochiChip(pattern.label, selected = rule.monthPattern == pattern, onClick = {
                    change(rule.copy(monthPattern = pattern))
                })
            }
        }
    }
    if (rule.kind == TaskRepeatKind.Monthly || showsMonth && !custom) {
        val formatDay = if (lunar) LunarDays::get else ::solarDay
        RulePickerRow("日期", rule.monthDay, 1..maxDay, formatDay) {
            change(rule.copy(monthDay = it))
        }
    }
    if (customMonthly && rule.monthPattern == TaskMonthPattern.Date) {
        val days = rule.customMonthDays.ifEmpty { setOf(rule.monthDay) }
        MonthDaysRow(days) { change(rule.copy(customMonthDays = it)) }
    }
    if (customMonthly && rule.monthPattern == TaskMonthPattern.Ordinal) {
        RepeatChips {
            Ordinals.forEach { (ordinal, label) ->
                MochiChip(label, selected = rule.ordinal == ordinal, onClick = { change(rule.copy(ordinal = ordinal)) })
            }
        }
        WeekdayChips(setOf(rule.ordinalWeekday)) { change(rule.copy(ordinalWeekday = it)) }
    }
    if (lunar) {
        MochiListRow(
            title = "仅闰月",
            onClick = { change(rule.copy(leapMonth = !rule.leapMonth)) },
            trailing = { MochiCheckbox(checked = rule.leapMonth, onCheckedChange = null) },
        )
    }
}

@Composable
private fun RepeatKindRow(kind: TaskRepeatKind, change: (TaskRepeatKind) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val fieldColors = MochiDateFieldDefaults.colors()
    MochiListRow(title = "重复方式", trailing = {
        MochiDropdown(
            expanded = expanded,
            onExpandedChange = { expanded = it },
            items = RepeatKinds,
            selectedIndex = kind.ordinal,
            onItemClick = { index ->
                expanded = false
                change(TaskRepeatKind.entries[index])
            },
            behavior = MochiDropdownDefaults.behavior(align = MochiAlign.End),
            colors = MochiDropdownDefaults.dropdownColors(
                buttonColor = fieldColors.container,
                buttonContentColor = fieldColors.content,
            ),
            buttonPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            buttonMinHeight = 36.dp,
        ) {
            Text(kind.label, maxLines = 1)
            LitIcon(LitIcons.ChevronDown, modifier = Modifier.padding(start = 6.dp), size = 14.dp)
        }
    })
}

@Composable
private fun MonthDaysRow(days: Set<Int>, change: (Set<Int>) -> Unit) {
    val label = if (days.size > 4) "已选 ${days.size} 天" else days.sorted().joinToString("、") + "日"
    RulePickerPopover("日期", label, 300.dp) {
        MochiChipGroup(wrap = true, contentPadding = PaddingValues(0.dp)) {
            for (day in 1..31) {
                MochiChip("$day", selected = day in days, onClick = {
                    if (day !in days) change(days + day)
                    else if (days.size > 1) change(days - day)
                })
            }
        }
    }
}

@Composable
private fun RulePickerRow(title: String, value: Int, range: IntRange, label: (Int) -> String, change: (Int) -> Unit) {
    val selected = value.coerceIn(range)
    val items = remember(range, label) { range.map(label).toPersistentList() }
    RulePickerPopover(title, label(selected), 180.dp) {
        MochiWheelPicker(
            items = items,
            selectedIndex = selected - range.first,
            onSelectedIndexChange = { change(it + range.first) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun RulePickerPopover(title: String, value: String, width: Dp, content: @Composable () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val fieldColors = MochiDateFieldDefaults.colors()
    MochiListRow(title = title, trailing = {
        MochiPopoverButton(
            expanded = expanded,
            onExpandedChange = { expanded = it },
            width = width,
            contentPadding = PaddingValues(12.dp),
            behavior = MochiDropdownDefaults.behavior(align = MochiAlign.End),
            colors = MochiDropdownDefaults.dropdownColors(
                buttonColor = fieldColors.container,
                buttonContentColor = fieldColors.content,
            ),
            buttonPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            buttonMinHeight = 36.dp,
            popover = { content() },
        ) { Text(value, maxLines = 1) }
    })
}

@Composable
private fun RepeatChips(content: @Composable () -> Unit) {
    MochiChipGroup(wrap = true, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), content = content)
}

@Composable
private fun WeekdayChips(selected: Set<Int>, toggle: (Int) -> Unit) {
    RepeatChips {
        "一二三四五六日".forEachIndexed { index, text ->
            val day = index + 1
            MochiChip("周$text", selected = day in selected, onClick = { toggle(day) })
        }
    }
}

@Composable
private fun RuleNumberRow(title: String, value: Int, range: IntRange, change: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    MochiListTextFieldRow(
        value = text,
        onValueChange = { input ->
            if (input.length <= range.last.toString().length && input.all(Char::isDigit)) {
                text = input
                input.toIntOrNull()?.takeIf { it in range }?.let(change)
            }
        },
        label = title,
        placeholder = "${range.first}–${range.last}",
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
    )
}

private val DateModes = persistentListOf("重复任务", "离散任务")
private val RepeatKinds = TaskRepeatKind.entries.map { MochiItem(it.label) }.toPersistentList()
private val Ordinals = listOf(1 to "第一个", 2 to "第二个", 3 to "第三个", 4 to "第四个", 5 to "第五个", -1 to "最后一个")
private val LunarMonths = listOf("", "正月", "二月", "三月", "四月", "五月", "六月", "七月", "八月", "九月", "十月", "冬月", "腊月")
private val LunarDays = listOf(
    "", "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
    "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
    "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十",
)
private fun solarMonth(month: Int) = "${month}月"
private fun solarDay(day: Int) = "${day}日"
