package com.luolit.app.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.luolit.app.model.ScheduledTask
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
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.picker.MochiDate
import ui.feice.mochi.picker.MochiDateField
import ui.feice.mochi.picker.MochiTime
import ui.feice.mochi.picker.MochiTimeField
import ui.feice.mochi.picker.toLocalDate
import ui.feice.mochi.theme.MochiTheme
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

@Composable
internal fun TaskEditor(
    task: ScheduledTask,
    categories: List<String>,
    onDismiss: () -> Unit,
    onSave: (ScheduledTask) -> Unit,
    onDelete: () -> Unit,
) {
    var draft by remember(task) { mutableStateOf(task) }
    var recurring by remember(task) { mutableStateOf(task.endDay > task.startDay) }
    var showError by remember(task) { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val sheet = rememberMochiSheetState(
        detents = listOf(MochiSheetDetent.Large),
        initial = MochiSheetDetent.Large,
    )
    LaunchedEffect(Unit) { sheet.show() }

    MochiSheet(state = sheet, onDismiss = onDismiss) {
        MochiSheetHeader(
            title = if (task.id.isEmpty()) "新建任务" else "编辑任务",
            actions = {
                MochiButton(
                    onClick = {
                        if (draft.validationError() == null) onSave(draft) else showError = true
                    },
                    style = MochiButtonStyle.Text,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) { Text("保存") }
            },
        )
        MochiSheetContent(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MochiListSection {
                MochiListTextFieldRow(
                    value = draft.name,
                    onValueChange = { draft = draft.copy(name = it) },
                    label = "名称",
                    placeholder = "例如 背单词",
                )
                MochiListTextFieldRow(
                    value = draft.category,
                    onValueChange = { draft = draft.copy(category = it) },
                    label = "类型",
                    placeholder = "输入自定义类型名",
                )
                if (categories.isNotEmpty()) {
                    MochiChipGroup(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                        categories.forEach { category ->
                            MochiChip(
                                label = category,
                                selected = draft.category == category,
                                onClick = { draft = draft.copy(category = category) },
                            )
                        }
                    }
                }
                MochiListRow(title = "频次", trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MochiChip("单次", selected = !recurring, onClick = {
                            recurring = false
                            draft = draft.copy(endDay = draft.startDay)
                        })
                        MochiChip("持续", selected = recurring, onClick = {
                            if (!recurring) draft = draft.copy(endDay = draft.startDay + 1)
                            recurring = true
                        })
                    }
                })
                MochiListRow(title = if (recurring) "开始日期" else "日期", trailing = {
                    MochiDateField(
                        date = pickerDate(draft.startDay),
                        onDateChange = {
                            val start = it.toLocalDate().toEpochDay()
                            draft = draft.copy(startDay = start, endDay = if (recurring) maxOf(start, draft.endDay) else start)
                        },
                    )
                })
                if (recurring) {
                    MochiListRow(title = "结束日期", subtitle = "含结束日期，区间内每天各勾选一次", trailing = {
                        MochiDateField(
                            date = pickerDate(draft.endDay),
                            min = pickerDate(draft.startDay),
                            onDateChange = { draft = draft.copy(endDay = it.toLocalDate().toEpochDay()) },
                        )
                    })
                }
                MochiListRow(title = "时间", trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MochiChip("全天", selected = draft.time.isEmpty(), onClick = {
                            draft = draft.copy(time = if (draft.time.isEmpty()) "08:00" else "")
                        })
                        if (draft.time.isNotEmpty()) {
                            MochiTimeField(
                                time = MochiTime.fromLocalTime(LocalTime.parse(draft.time)),
                                onTimeChange = {
                                    draft = draft.copy(time = String.format(Locale.ROOT, "%02d:%02d", it.hour, it.minute))
                                },
                            )
                        }
                    }
                })
                MochiListTextFieldRow(
                    value = draft.note,
                    onValueChange = { draft = draft.copy(note = it) },
                    label = "备注",
                    placeholder = "选填",
                    singleLine = false,
                )
            }
            MochiListSection(header = "跳转") {
                MochiListRow(title = "打开方式", trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MochiChip("网址", selected = !draft.targetIsApp, onClick = {
                            if (draft.targetIsApp) draft = draft.copy(targetIsApp = false, target = "")
                        })
                        MochiChip("应用", selected = draft.targetIsApp, onClick = {
                            if (!draft.targetIsApp) draft = draft.copy(targetIsApp = true, target = "")
                        })
                    }
                })
                MochiListTextFieldRow(
                    value = draft.target,
                    onValueChange = { draft = draft.copy(target = it) },
                    label = if (draft.targetIsApp) "包名" else "网址",
                    placeholder = if (draft.targetIsApp) "例如 com.android.settings" else "https://（选填）",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
            if (showError) draft.validationError()?.let {
                Text(
                    it,
                    color = MochiTheme.colorScheme.error,
                    style = MochiTheme.textStyles.footnote,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            if (task.id.isNotEmpty()) {
                MochiListSection {
                    MochiListButton("删除任务", onClick = { confirmDelete = true }, destructive = true, centered = true)
                }
            }
        }
    }

    MochiConfirmationDialog(
        visible = confirmDelete,
        onDismissRequest = { confirmDelete = false },
        title = "删除任务？",
        message = "这项任务及它的每日完成记录会一起删除。",
        actions = persistentListOf(
            MochiDialogAction(label = "取消", role = MochiDialogActionRole.Cancel, onClick = { confirmDelete = false }),
            MochiDialogAction(label = "删除", role = MochiDialogActionRole.Destructive, onClick = onDelete),
        ),
    )
}

private fun pickerDate(day: Long) = MochiDate.fromLocalDate(LocalDate.ofEpochDay(day))
