package com.luolit.app.feature.tasks

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.model.ScheduledTask
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun TaskScheduleScreen(
    tasks: List<ScheduledTask>,
    onSave: (ScheduledTask) -> Unit,
    onComplete: (String, Long, Boolean) -> Unit,
    onDelete: (String) -> Unit,
) {
    val context = LocalContext.current
    val today = LocalDate.now().toEpochDay()
    var day by rememberSaveable { mutableLongStateOf(today) }
    var editing by remember { mutableStateOf<ScheduledTask?>(null) }
    var openError by remember { mutableStateOf<String?>(null) }
    val selectedDate = LocalDate.ofEpochDay(day)
    val currentTasks = tasks.filter { it.occursOn(day) }
        .sortedWith(compareBy({ day in it.completedDays }, { it.time.ifBlank { "00:00" } }, { it.name }))
    val completed = currentTasks.count { day in it.completedDays }
    val groups = currentTasks.groupBy { it.category }.entries
        .sortedWith(compareBy({ it.key.isEmpty() }, { it.key }))
    val dateLabel = selectedDate.format(DayTitle)
    val openNew = { editing = ScheduledTask(startDay = day) }

    MochiLazyLargeTitleScaffold(
        title = "任务日程",
        subtitle = if (day == today) "今天 · $dateLabel" else dateLabel,
        navigationIcon = { MochiBackButton() },
        actions = {
            MochiButton(onClick = openNew, style = MochiButtonStyle.Tonal) {
                Text("新建任务")
            }
        },
    ) {
        item(key = "timeline") {
            TaskTimeline(tasks, day, today, onSelectDay = {
                day = it
                openError = null
            })
        }
        if (currentTasks.isEmpty()) {
            item(key = "empty") {
                MochiEmptyState(
                    title = "当天没有任务",
                    message = "可以为这一天安排单次或持续任务。",
                    icon = { LitIcon(LitIcons.Exams, size = 44.dp) },
                    action = { MochiButton(onClick = openNew) { Text("添加任务") } },
                )
            }
        } else {
            item(key = "completion") {
                Text(
                    text = "当天任务 · $completed/${currentTasks.size} 已完成",
                    style = MochiTheme.textStyles.navTitle,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            openError?.let { message ->
                item(key = "target-error") {
                    Text(message, color = MochiTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
                }
            }
            groups.forEach { group ->
                item(key = "group-${group.key}") {
                    MochiListSection(header = group.key.ifEmpty { "未分类" }) {
                        group.value.forEach { task ->
                            val done = day in task.completedDays
                            MochiListRow(
                                title = task.name,
                                subtitle = listOf(task.time, task.note).filter { it.isNotBlank() }
                                    .joinToString(" · ").ifBlank { null },
                                onClick = { editing = task },
                                leading = {
                                    MochiCheckbox(
                                        checked = done,
                                        onCheckedChange = { onComplete(task.id, day, it) },
                                        modifier = Modifier.semantics {
                                            contentDescription = if (done) "取消完成 ${task.name}" else "完成 ${task.name}"
                                        },
                                    )
                                },
                                trailing = {
                                    if (task.target.isNotBlank()) {
                                        MochiButton(
                                            onClick = {
                                                openError = if (openTaskTarget(context, task)) null
                                                else if (task.targetIsApp) "无法打开此应用，请确认已安装且包名正确。"
                                                else "无法打开此网址。"
                                            },
                                            style = MochiButtonStyle.Text,
                                        ) {
                                            Text(if (task.targetIsApp) "打开应用" else "打开网址")
                                        }
                                    }
                                },
                                chevron = task.target.isBlank(),
                            )
                        }
                    }
                }
            }
        }
    }

    editing?.let { task ->
        TaskEditor(
            task = task,
            categories = tasks.map { it.category }.filter { it.isNotEmpty() }.distinct().sorted(),
            onDismiss = { editing = null },
            onSave = {
                onSave(it)
                if (!it.occursOn(day)) day = it.startDay
                editing = null
            },
            onDelete = {
                onDelete(task.id)
                editing = null
            },
        )
    }
}

private val DayTitle = DateTimeFormatter.ofPattern("M 月 d 日")

private fun openTaskTarget(context: Context, task: ScheduledTask): Boolean {
    return runCatching {
        if (!task.targetIsApp) {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(task.target).normalizeScheme()))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getLaunchIntentSenderForPackage(task.target)
                .sendIntent(context, 0, null, null, null)
        } else {
            context.startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(task.target),
            )
        }
    }.isSuccess
}
