package com.luolit.app.feature.tasks

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.luolit.app.model.ScheduledTask
import com.luolit.app.model.TaskRepeatRule
import com.luolit.app.model.TimeSlot
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.picker.MochiTime
import ui.feice.mochi.picker.MochiTimeField
import ui.feice.mochi.theme.MochiTheme
import java.time.LocalDate

@Composable
internal fun TaskEditor(
    task: ScheduledTask,
    categories: List<String>,
    onDismiss: () -> Unit,
    onApply: (previous: ScheduledTask, draft: ScheduledTask) -> Unit,
    onDelete: () -> Unit,
    canDelete: Boolean,
    defaultColor: Color,
    sidePane: Boolean,
    modifier: Modifier = Modifier,
) {
    var draft by remember(task) { mutableStateOf(task) }
    var lastApplied by remember(task) { mutableStateOf(task) }
    var openDates by remember(task) { mutableStateOf(false) }
    var openDetails by remember(task) { mutableStateOf(false) }
    var confirmDelete by remember(task) { mutableStateOf(false) }
    var pickingApp by remember(task) { mutableStateOf(false) }
    val dates = remember(draft.startDay, draft.endDay, draft.extraDays, draft.excludedDays) {
        draft.occurrenceDays().toSet()
    }
    val firstDay = dates.firstOrNull() ?: draft.startDay
    val dateSummary = LocalDate.ofEpochDay(firstDay).format(CalendarDateLabel)
    fun update(updated: ScheduledTask) {
        draft = updated
        if (updated != lastApplied && updated.validationError() == null) {
            onApply(lastApplied, updated)
            lastApplied = updated
        }
    }

    TaskEditorFrame(
        title = if (task.id.isEmpty()) "任务组编辑/添加" else "任务组编辑",
        sidePane = sidePane,
        onDismiss = onDismiss,
        modifier = modifier,
        canHandleBack = !pickingApp && !confirmDelete,
    ) {
        MochiListSection {
            MochiListTextFieldRow(draft.name, { update(draft.copy(name = it)) }, label = "名称", placeholder = "例如 背单词")
            MochiListTextFieldRow(draft.category, { update(draft.copy(category = it)) }, label = "标签", placeholder = "选填")
            if (categories.isNotEmpty()) {
                MochiChipGroup(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                    categories.forEach { category ->
                        MochiChip(category, selected = draft.category == category, onClick = { update(draft.copy(category = category)) })
                    }
                }
            }
            MochiListRow(title = "任务颜色", trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (draft.colorArgb != null) {
                        MochiButton(onClick = { update(draft.copy(colorArgb = null)) },
                            style = MochiButtonStyle.Text, minHeight = 34.dp) { Text("自动") }
                    }
                    TaskSpectrumField(
                        color = draft.colorArgb?.let { Color(it) } ?: defaultColor,
                        onColorChange = { update(draft.copy(colorArgb = it.toArgb())) },
                    )
                }
            })
            MochiListRow(
                title = "排期日期",
                subtitle = "${draft.repeatRule?.kind?.label ?: "离散任务"} · " + when (dates.size) {
                    0 -> "未排期"
                    1 -> dateSummary
                    else -> "共 ${dates.size} 天 · 从 $dateSummary 开始"
                },
                chevron = !openDates,
                onClick = { openDates = !openDates },
            )
        }
        AnimatedVisibility(
            visible = openDates,
            enter = expandVertically(animationSpec = tween(220)) + fadeIn(tween(180)),
            exit = shrinkVertically(animationSpec = tween(200)) + fadeOut(tween(140)),
        ) {
            val rule = draft.repeatRule
            TaskScheduleDateFields(
                dates = dates,
                anchor = firstDay,
                rule = rule,
                onRuleChange = { next ->
                    if (next == null) update(draft.copy(repeatRule = null))
                    else update(draft.withRepeatRule(next))
                },
                onDatesChange = { update(draft.withSelectedDays(it)) },
            )
        }

        val slot = TimeSlot(draft.startTime, draft.endTime)
        TaskTimeFields("默认时段", slot) { update(draft.copy(startTime = it.startTime, endTime = it.endTime)) }

        MochiListSection {
            MochiListRow(
                title = if (openDetails) "收起备注与跳转" else "备注与跳转",
                subtitle = if (openDetails) null else draft.note.lineSequence().firstOrNull()?.takeIf(String::isNotBlank),
                chevron = !openDetails,
                onClick = { openDetails = !openDetails },
            )
            if (openDetails) {
                MochiListTextFieldRow(draft.note, { update(draft.copy(note = it)) }, label = "备注", placeholder = "选填", singleLine = false)
                MochiListRow(title = "跳转方式", trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MochiChip("网址", selected = !draft.targetIsApp, onClick = {
                            if (draft.targetIsApp) update(draft.copy(targetIsApp = false, target = "", targetLabel = ""))
                        })
                        MochiChip("应用", selected = draft.targetIsApp, onClick = {
                            if (!draft.targetIsApp) update(draft.copy(targetIsApp = true, target = "", targetLabel = ""))
                        })
                    }
                })
                if (draft.targetIsApp) {
                    MochiListRow(
                        title = draft.targetLabel.ifBlank { "选择应用" },
                        chevron = true,
                        onClick = { pickingApp = true },
                    )
                } else {
                    MochiListTextFieldRow(
                        value = draft.target,
                        onValueChange = { update(draft.copy(target = it)) },
                        label = "网址",
                        placeholder = "https://（选填）",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                }
            }
        }
        if (draft != lastApplied) {
            draft.validationError()?.let { EditError(it) }
        }
        if (canDelete) {
            MochiListSection {
                MochiListButton("删除整个任务", onClick = { confirmDelete = true }, destructive = true, centered = true)
            }
        }
    }

    if (pickingApp) {
        AppPickerSheet(
            onDismiss = { pickingApp = false },
            onPick = { label, packageName ->
                update(draft.copy(target = packageName, targetLabel = label, targetIsApp = true))
            },
        )
    }
    TaskRemovalDialog(confirmDelete, "删除整个任务？", "所有排期和完成记录都会移除。", { confirmDelete = false }, onDelete)
}

@Composable
internal fun OccurrenceEditor(
    task: ScheduledTask,
    day: Long,
    sidePane: Boolean,
    onDismiss: () -> Unit,
    onApply: (TimeSlot) -> Unit,
    onReset: () -> Unit,
    onRemove: () -> Unit,
    onEditTask: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val date = LocalDate.ofEpochDay(day).format(CalendarDateLabel)
    val current = task.slotOn(day)
    var draft by remember(task.id, day, current) { mutableStateOf(current) }
    var confirmRemove by remember(task.id, day) { mutableStateOf(false) }
    val isOnlyDay = remember(task.startDay, task.endDay, task.excludedDays, task.extraDays) {
        task.occurrenceDays().take(2).count() == 1
    }
    TaskEditorFrame("单日编辑", sidePane, onDismiss, modifier, canHandleBack = !confirmRemove) {
        MochiListSection {
            MochiListRow(title = task.name, subtitle = if (task.category.isBlank()) date else "$date · ${task.category}")
        }
        TaskTimeFields("当天时段", draft) {
            draft = it
            if (it.validationError(requireEnd = !it.allDay) == null) onApply(it)
        }
        if (draft != current) {
            draft.validationError(requireEnd = !draft.allDay)?.let { EditError(it) }
        }
        MochiListSection {
            if (task.dayTimes.any { it.day == day }) {
                MochiListButton("恢复默认时段", onClick = {
                    draft = TimeSlot(task.startTime, task.endTime)
                    onReset()
                })
            }
            MochiListRow(title = "任务组编辑", chevron = true, onClick = onEditTask)
            MochiListButton("移除这一天", onClick = { confirmRemove = true }, destructive = true)
        }
    }
    TaskRemovalDialog(
        confirmRemove,
        "移除这一天？",
        if (isOnlyDay) "这是任务唯一的排期，移除后会删除整个任务。" else "会移除这一天的排期和完成记录，其余日期保留原位。",
        { confirmRemove = false },
        onRemove,
    )
}

@Composable
private fun TaskTimeFields(title: String, slot: TimeSlot, onChange: (TimeSlot) -> Unit) {
    MochiListSection {
        MochiListRow(title = title, trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MochiChip("全天", selected = slot.allDay, onClick = {
                    onChange(TimeSlot("", ""))
                })
                MochiChip("指定时间", selected = !slot.allDay, onClick = {
                    if (slot.allDay) onChange(TimeSlot("08:00", "09:00"))
                })
            }
        })
        if (!slot.allDay) {
            val start = requireNotNull(slot.startMinute)
            val end = ScheduledTask.minutesOf(slot.endTime) ?: (start + 60).coerceAtMost(1439)
            MochiListRow(title = "开始", trailing = {
                MochiTimeField(
                    time = MochiTime(start / 60, start % 60),
                    onTimeChange = { onChange(slot.copy(startTime = ScheduledTask.formatMinute(it.hour * 60 + it.minute))) },
                    format = { ScheduledTask.formatMinute(it.hour * 60 + it.minute) },
                )
            })
            MochiListRow(title = "结束", trailing = {
                MochiTimeField(
                    time = MochiTime(end / 60, end % 60),
                    onTimeChange = { onChange(slot.copy(endTime = ScheduledTask.formatMinute(it.hour * 60 + it.minute))) },
                    format = { ScheduledTask.formatMinute(it.hour * 60 + it.minute) },
                )
            })
        }
    }
}

@Composable
private fun EditError(problem: String) {
    Text(problem, color = MochiTheme.colorScheme.error, style = MochiTheme.textStyles.footnote, modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun TaskEditorFrame(
    title: String,
    sidePane: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier,
    canHandleBack: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val form: @Composable (Modifier) -> Unit = { formModifier ->
        MochiSheetScaffold(
            modifier = formModifier,
            header = {
                MochiSheetHeader(title = title, actions = {
                    MochiButton(onClick = onDismiss, style = MochiButtonStyle.Text, minHeight = 36.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp)) { Text("完成") }
                })
            },
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
    if (sidePane) {
        BackHandler(enabled = canHandleBack, onBack = onDismiss)
        val reveal = remember { Animatable(0f) }
        LaunchedEffect(Unit) { reveal.animateTo(1f, tween(240)) }
        form(modifier.fillMaxHeight().graphicsLayer {
            translationX = 20.dp.toPx() * (1f - reveal.value)
            alpha = .45f + .55f * reveal.value
        }.background(MochiTheme.colorScheme.outlineVariant)
            .padding(start = 1.dp).background(MochiTheme.colorScheme.surfaceContainer).imePadding())
    } else {
        val sheet = rememberMochiSheetState(listOf(MochiSheetDetent.Large), initial = MochiSheetDetent.Large)
        LaunchedEffect(Unit) { sheet.show() }
        MochiSheet(state = sheet, onDismiss = onDismiss) { form(Modifier) }
    }
}

@Composable
private fun TaskRemovalDialog(visible: Boolean, title: String, message: String, onDismiss: () -> Unit, onRemove: () -> Unit) {
    MochiConfirmationDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = title,
        message = message,
        actions = persistentListOf(
            MochiDialogAction(label = "取消", role = MochiDialogActionRole.Cancel, onClick = onDismiss),
            MochiDialogAction(label = "移除", role = MochiDialogActionRole.Destructive, onClick = onRemove),
        ),
    )
}
