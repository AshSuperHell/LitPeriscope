package com.luolit.app.feature.tasks

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.luolit.app.model.ScheduledTask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun CalendarImportSheet(
    importedTasks: List<ScheduledTask>,
    onDismiss: () -> Unit,
    onRead: suspend (Long) -> List<ScheduledTask>,
    onImport: suspend (List<ScheduledTask>) -> Int?,
    onImported: (Long) -> Unit,
) {
    val sheet = rememberMochiSheetState(listOf(MochiSheetDetent.Large))
    val scope = rememberCoroutineScope()
    var events by remember { mutableStateOf<List<ScheduledTask>?>(null) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var saveError by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { sheet.show() }
    LaunchedEffect(Unit) {
        try {
            events = onRead(CalendarImportDays)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loadError = "无法读取系统日历，请检查日历权限后重试。"
        }
    }

    val available = remember(events, importedTasks) {
        val importedIds = importedTasks.mapTo(hashSetOf()) { it.id }
        events.orEmpty().filterNot { it.id in importedIds }
    }
    val toImport = available.filter { it.id in selected }
    MochiSheet(state = sheet, onDismiss = onDismiss) {
        MochiSheetScaffold(
            header = {
                MochiSheetHeader(title = "导入系统日历", actions = {
                    MochiButton(
                        onClick = {
                            saving = true
                            saveError = false
                            scope.launch {
                                val added = onImport(toImport)
                                saving = false
                                if (added == null) saveError = true
                                else onImported(toImport.minOf { it.startDay })
                            }
                        },
                        enabled = toImport.isNotEmpty() && !saving,
                        style = MochiButtonStyle.Text,
                        minHeight = 36.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) { Text(if (toImport.isEmpty()) "完成" else "完成（${toImport.size}）") }
                })
            },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val message = when {
                loadError != null -> loadError
                saveError -> "保存失败，请重试。"
                events == null -> "正在读取系统日历…"
                events.orEmpty().isEmpty() -> "未来 $CalendarImportDays 天没有可读取的日程。"
                available.isEmpty() -> "这段时间的日程均已加入。"
                else -> "选择未来 $CalendarImportDays 天内要加入任务日程的项目。"
            }
            Text(message.orEmpty(), color = MochiTheme.colorScheme.onSurfaceVariant, style = MochiTheme.textStyles.subhead)
            if (events == null && loadError == null) MochiActivityIndicator(size = 20.dp)
            if (available.isNotEmpty()) {
                MochiListSection {
                    available.forEach { task ->
                        val checked = task.id in selected
                        val highlight by animateColorAsState(
                            if (checked) MochiTheme.colorScheme.primary.copy(alpha = .12f) else Color.Transparent,
                            label = "calendarSelection",
                        )
                        MochiListRow(
                            title = task.name,
                            modifier = Modifier.background(highlight).semantics {
                                stateDescription = if (checked) "已选择" else "未选择"
                            },
                            subtitle = calendarDateLabel(task),
                            trailing = { MochiCheckbox(checked = checked, onCheckedChange = null) },
                            enabled = !saving,
                            onClick = {
                                selected = if (task.id in selected) selected - task.id else selected + task.id
                            },
                        )
                    }
                }
            }
        }
    }
}

private const val CalendarImportDays = 30L
private val CalendarDate = DateTimeFormatter.ofPattern("M 月 d 日")

private fun calendarDateLabel(task: ScheduledTask): String {
    val start = LocalDate.ofEpochDay(task.startDay).format(CalendarDate)
    if (task.endDay == task.startDay) return "$start · ${task.slotOn(task.startDay).label}"
    val end = LocalDate.ofEpochDay(task.endDay).format(CalendarDate)
    return "$start–$end"
}
