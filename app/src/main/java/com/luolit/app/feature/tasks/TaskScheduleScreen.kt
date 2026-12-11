package com.luolit.app.feature.tasks

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.theme.CoursePalette
import com.luolit.app.model.ScheduledTask
import com.luolit.app.model.TaskRepeatRule
import com.luolit.app.model.TaskViewMode
import com.luolit.app.model.TimeSlot
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiBarIconDropdown
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.mochiListDivider
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 任务日程页。
 *
 * 两个视图共用一份数据，权限不同：
 *  - **执行**（默认）：只看当天任务、打卡、打开跳转目标；
 *  - **排期**：看排期图、新建/编辑/删除，下方右下角有「新建任务」。
 *
 * 排期图本身折在页面顶部，两种模式都显示 —— 执行时它是「今天在整周里的位置」的参考。
 */
@Composable
fun TaskScheduleScreen(
    tasks: List<ScheduledTask>,
    viewMode: TaskViewMode,
    onSwitchMode: (TaskViewMode) -> Unit,
    onSave: (ScheduledTask, ScheduledTask) -> Unit,
    onReadCalendar: suspend (Long) -> List<ScheduledTask>,
    onImportCalendar: suspend (List<ScheduledTask>) -> Int?,
    onComplete: (String, Long, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onMoveOccurrence: (String, Long, Long, Float) -> Boolean,
    onSetOccurrenceTime: (String, Long, TimeSlot) -> Unit,
    onResetOccurrenceTime: (String, Long) -> Unit,
    onRemoveOccurrence: (String, Long) -> Unit,
) {
    val context = LocalContext.current
    val today = LocalDate.now().toEpochDay()
    var day by rememberSaveable { mutableLongStateOf(today) }
    var editing by remember { mutableStateOf<ScheduledTask?>(null) }
    var editingOccurrence by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var openError by remember { mutableStateOf<String?>(null) }
    var calendarOpen by rememberSaveable { mutableStateOf(false) }
    var newMenuOpen by remember { mutableStateOf(false) }
    val calendarPermission = android.Manifest.permission.READ_CALENDAR
    val requestCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) calendarOpen = true
        else openError = "读取系统日历需要日历权限，可在系统设置中开启。"
    }
    var expandedNoteId by remember(day, viewMode) { mutableStateOf<String?>(null) }
    val editingEnabled = viewMode == TaskViewMode.Schedule
    val unscheduled = remember(tasks) { tasks.filterNot { it.hasOccurrences } }
    val selectedDate = LocalDate.ofEpochDay(day)
    val currentTasks = tasks.filter { it.occursOn(day) }
        .sortedWith(compareBy({ day in it.completedDays }, { it.slotOn(day).startMinute ?: 0 }, { it.name }))
    val completed = currentTasks.count { day in it.completedDays }
    val totalCompleted = remember(tasks) { tasks.sumOf { it.completedOccurrenceCount } }
    val totalOccurrences = remember(tasks) { tasks.sumOf { it.occurrenceCount } }
    val listedTasks = if (editingEnabled) tasks.filter { it.hasOccurrences } else currentTasks
    val groups = listedTasks.groupBy { it.category }.entries
        .sortedWith(compareBy({ it.key.isEmpty() }, { it.key }))
    val dateLabel = selectedDate.format(DayTitle)
    val listState = rememberLazyListState()
    val openNew = {
        editingOccurrence = null
        editing = ScheduledTask(startDay = day, repeatRule = TaskRepeatRule.starting(day))
    }
    val openCalendar = {
        openError = null
        editing = null
        editingOccurrence = null
        if (ContextCompat.checkSelfPermission(context, calendarPermission) == PackageManager.PERMISSION_GRANTED) {
            calendarOpen = true
        } else requestCalendar.launch(calendarPermission)
    }
    val openTask: (ScheduledTask) -> Unit = { task ->
        editingOccurrence = null
        editing = task
    }
    val openOccurrence: (ScheduledTask, Long) -> Unit = { task, occurrence ->
        if (editingEnabled) {
            day = occurrence
            editing = null
            editingOccurrence = task.id to occurrence
        }
    }
    val checkboxOf: (@Composable (ScheduledTask) -> Unit) = { task ->
        val done = day in task.completedDays
        MochiCheckbox(
            checked = done,
            onCheckedChange = { onComplete(task.id, day, it) },
            modifier = Modifier.semantics {
                contentDescription = if (done) "取消完成 ${task.name}" else "完成 ${task.name}"
            },
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize().disableTaskSwipeBack()) {
        val sidePane = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        val editorWidth = minOf(maxWidth * .43f, 440.dp)
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                MochiLazyCompactTitleScaffold(
                    title = if (listState.firstVisibleItemIndex == 0) "" else "任务日程",
                    listState = listState,
                    navigationIcon = { MochiBackButton() },
                    actions = {
                        MochiSegmentedControl(
                            selectedIndex = if (editingEnabled) 1 else 0,
                            onSelect = { index ->
                                if ((index == 1) != editingEnabled) {
                                    newMenuOpen = false
                                    editing = null
                                    editingOccurrence = null
                                }
                                onSwitchMode(if (index == 1) TaskViewMode.Schedule else TaskViewMode.Execute)
                            },
                            items = persistentListOf("执行", "排期"),
                            modifier = Modifier.width(136.dp),
                        )
                    },
                ) {
                    item(key = "task-header") {
                        TaskPageHeader(
                            date = if (day == today) "今天 · $dateLabel" else dateLabel,
                            dayDone = completed.toLong(),
                            dayTotal = currentTasks.size.toLong(),
                            totalDone = totalCompleted,
                            total = totalOccurrences,
                        )
                    }
                    item(key = "timeline") {
                        TaskTimeline(
                            tasks = tasks,
                            selectedDay = day,
                            today = today,
                            editable = editingEnabled,
                            onSelectDay = {
                                day = it
                                openError = null
                            },
                            onOpenTask = openOccurrence,
                            onMoveTask = { task, from, to, position ->
                                if (onMoveOccurrence(task.id, from, to, position)) {
                                    day = to
                                    if (editingOccurrence == (task.id to from)) editingOccurrence = task.id to to
                                    openError = null
                                } else {
                                    openError = "目标日期已有这项任务。"
                                }
                            },
                        )
                    }
                    openError?.let { message ->
                        item(key = "task-error") {
                            Text(message, color = MochiTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
                        }
                    }
                    if (listedTasks.isEmpty()) {
                        item(key = "empty") {
                            MochiEmptyState(
                                title = if (editingEnabled) "暂无已排期任务" else "当天没有任务",
                                message = if (editingEnabled) "可用「新建任务」选择排期日期。" else "切到「排期」可以新建任务。",
                                icon = { LitIcon(LitIcons.Exams, size = 44.dp) },
                            )
                        }
                    } else {
                        groups.forEach { group ->
                            item(key = "group-${group.key}") {
                                MochiListSection(
                                    header = group.key.ifEmpty { "无标签" },
                                    animateHeight = editingEnabled,
                                ) {
                                    group.value.forEach { task ->
                                        val summary = if (editingEnabled) {
                                            val duration = task.scheduleDurationDays
                                            val count = task.occurrenceCount
                                            if (duration == count) "历时 $duration 天" else "历时 $duration 天 · 排期 $count 天"
                                        } else task.slotOn(day).label
                                        val hasExpandableNote = !editingEnabled && task.note.isNotBlank()
                                        val noteExpanded = hasExpandableNote && expandedNoteId == task.id
                                        val inset = MochiListDefaults.TextRowPadding
                                        Column(Modifier.fillMaxWidth().mochiListDivider(inset)) {
                                            MochiListRow(
                                                title = task.name,
                                                modifier = if (hasExpandableNote) Modifier.semantics {
                                                    stateDescription = if (noteExpanded) "备注已展开" else "备注已收起"
                                                } else Modifier,
                                                subtitle = if (editingEnabled && task.note.isNotBlank()) {
                                                    "$summary · ${task.note}"
                                                } else summary,
                                                onClick = when {
                                                    editingEnabled -> ({ openTask(task) })
                                                    hasExpandableNote -> ({
                                                        expandedNoteId = if (noteExpanded) null else task.id
                                                    })
                                                    else -> null
                                                },
                                                leading = if (editingEnabled) null else { { checkboxOf(task) } },
                                                trailing = {
                                                    Row(
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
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
                                                        if (hasExpandableNote) {
                                                            LitIcon(
                                                                if (noteExpanded) LitIcons.ChevronUp else LitIcons.ChevronDown,
                                                                size = 16.dp,
                                                                tint = MochiTheme.colorScheme.onSurfaceVariant,
                                                            )
                                                        }
                                                    }
                                                },
                                                chevron = editingEnabled,
                                            )
                                            if (hasExpandableNote) {
                                                AnimatedVisibility(
                                                    visible = noteExpanded,
                                                    enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                                                    exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                                                ) {
                                                    Text(
                                                        task.note,
                                                        modifier = Modifier.fillMaxWidth()
                                                            .padding(start = inset, end = inset, bottom = inset),
                                                        color = MochiTheme.colorScheme.onSurfaceVariant,
                                                        style = MochiTheme.textStyles.subhead,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (editingEnabled) {
                        if (unscheduled.isNotEmpty()) {
                            item(key = "unscheduled-tasks") {
                                MochiListSection(header = "未排期") {
                                    unscheduled.forEach { task ->
                                        MochiListRow(
                                            title = task.name,
                                            chevron = true,
                                            onClick = { openTask(task) },
                                        )
                                    }
                                }
                            }
                        }
                        // 悬浮按钮压在列表最后一行上，留出高度避免遮住最后一条任务
                        item(key = "fab-space") { Spacer(Modifier.height(76.dp)) }
                    }
                }

                if (editingEnabled) {
                    MochiBarIconDropdown(
                        expanded = newMenuOpen,
                        onExpandedChange = { newMenuOpen = it },
                        items = NewTaskActions,
                        onItemClick = { index ->
                            newMenuOpen = false
                            if (index == 0) openNew() else openCalendar()
                        },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 28.dp),
                    ) {
                        LitIcon(LitIcons.Add, size = 25.dp, contentDescription = "新建任务")
                    }
                }
            }

            editing?.let { task ->
                val editorId = remember(task) { task.id.ifBlank { UUID.randomUUID().toString() } }
                val existing = tasks.firstOrNull { it.id == editorId }
                TaskEditor(
                    task = task,
                    categories = tasks.map { it.category }.filter { it.isNotEmpty() }.distinct().sorted(),
                    onDismiss = { editing = null },
                    onApply = { previous, draft ->
                        val dateChanged = !draft.hasSameSchedule(previous)
                        onSave(draft.copy(id = editorId), previous)
                        if (dateChanged && !draft.occursOn(day)) {
                            draft.occurrenceDays().firstOrNull()?.let { day = it }
                        }
                    },
                    onDelete = {
                        onDelete(editorId)
                        editing = null
                    },
                    canDelete = existing != null,
                    defaultColor = CoursePalette.tint(
                        tasks.indexOfFirst { it.id == editorId }.takeIf { it >= 0 } ?: tasks.size,
                        MochiTheme.colorScheme.isDark,
                    ),
                    sidePane = sidePane,
                    modifier = Modifier.width(editorWidth),
                )
            }
            editingOccurrence?.let { (id, occurrence) ->
                tasks.firstOrNull { it.id == id && it.occursOn(occurrence) }?.let { task ->
                    OccurrenceEditor(
                        task = task,
                        day = occurrence,
                        sidePane = sidePane,
                        onDismiss = { editingOccurrence = null },
                        onApply = { slot -> onSetOccurrenceTime(id, occurrence, slot) },
                        onReset = { onResetOccurrenceTime(id, occurrence) },
                        onRemove = {
                            onRemoveOccurrence(id, occurrence)
                            editingOccurrence = null
                        },
                        onEditTask = { openTask(task) },
                        modifier = Modifier.width(editorWidth),
                    )
                }
            }
        }
    }

    if (calendarOpen) {
        CalendarImportSheet(
            importedTasks = tasks,
            onDismiss = { calendarOpen = false },
            onRead = onReadCalendar,
            onImport = onImportCalendar,
            onImported = { firstImportedDay ->
                day = maxOf(today, firstImportedDay)
                calendarOpen = false
            },
        )
    }
}

private val NewTaskActions = persistentListOf(
    MochiItem("手动新建", icon = { tint -> LitIcon(LitIcons.Edit, size = 20.dp, tint = tint) }),
    MochiItem("导入系统日历", icon = { tint -> LitIcon(LitIcons.Download, size = 20.dp, tint = tint) }),
)

@Composable
private fun TaskPageHeader(date: String, dayDone: Long, dayTotal: Long, totalDone: Long, total: Long) {
    val scheme = MochiTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("任务日程", style = MochiTheme.textStyles.largeTitle, maxLines = 1, minFontScale = .68f)
            Text(date, style = MochiTheme.textStyles.subhead, color = scheme.onSurfaceVariant, maxLines = 1)
        }
        ProgressDial("日", "当日排期", dayDone, dayTotal, scheme.primary)
        ProgressDial("总", "全部排期", totalDone, total, scheme.tertiary, showPercent = true)
    }
}

@Composable
private fun ProgressDial(
    label: String,
    description: String,
    completed: Long,
    total: Long,
    color: Color,
    showPercent: Boolean = false,
) {
    val progress = if (total == 0L) 0f else completed.toFloat() / total
    MochiProgressRing(
        progress = progress,
        modifier = Modifier.semantics { contentDescription = "$description，已完成 $completed 格，共 $total 格" },
        size = 48.dp,
        strokeWidth = 3.dp,
        color = color,
        trackColor = color.copy(alpha = .18f),
    ) {
        Column(Modifier.padding(horizontal = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (showPercent) "${(progress * 100).roundToInt()}%" else "$completed/$total",
                style = MochiTheme.textStyles.labelMedium, maxLines = 1, minFontScale = .55f,
            )
            Text(label, style = MochiTheme.textStyles.labelSmall, color = MochiTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

// 页面子组件先处理手势。只接住空白区域剩余的右滑，避免交给导航容器。
private fun Modifier.disableTaskSwipeBack(): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var blocking = false
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed || change.isConsumed || event.changes.size != 1) break
            val delta = change.position - down.position
            if (!blocking && delta.getDistance() > viewConfiguration.touchSlop) {
                if (delta.x <= abs(delta.y)) break
                blocking = true
            }
            if (blocking) change.consume()
        }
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
