package com.luolit.app.feature.exams

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luolit.app.core.data.chaoxing.ChaoxingHomework
import com.luolit.app.core.data.chaoxing.ChaoxingStatus
import com.luolit.app.core.designsystem.component.LitStatusPill
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.theme.LitTheme
import com.luolit.app.core.model.TermCode
import com.luolit.app.core.model.weekdayLabel
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiAlign
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiPopoverButton
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults
import ui.feice.mochi.picker.MochiDateFieldDefaults
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.effect.glass.MochiGlassBlobs
import ui.feice.mochi.effect.metaball.MochiBlob
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.picker.MochiDate
import ui.feice.mochi.picker.MochiDateField
import ui.feice.mochi.picker.MochiTime
import ui.feice.mochi.picker.MochiTimeField
import ui.feice.mochi.picker.MochiWheelPicker
import ui.feice.mochi.picker.MochiWheelPickerGroup
import ui.feice.mochi.theme.MochiTheme

/**
 * 原生考试页：教务考次 + 手动记录，学期筛选、增删改。
 *
 * 数据与校验都在外面（[examsUiStateOf] 与 [ExamDraft]），这里只负责画与转发意图。
 * 唯一留在页面里的状态是**表单草稿**：它属于一次编辑过程，不该进 UiState ——
 * 每敲一个字都产生一个新 UiState，会让整张列表跟着重组。
 */
@Composable
fun ExamsScreen(
    state: ExamsUiState,
    onTermSelected: (String) -> Unit,
    onRefresh: () -> Unit,
    onSave: (ExamDraft) -> Unit,
    onDelete: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    homeworkState: HomeworkUiState = HomeworkUiState(),
    onLoadHomework: (force: Boolean) -> Unit = {},
    onIgnoreHomework: (String) -> Unit = {},
    onRestoreHomework: (String) -> Unit = {},
    selectedSection: AcademicSection = AcademicSection.Homework,
    onSelectSection: (AcademicSection) -> Unit = {},
) {
    var draft by remember { mutableStateOf(ExamDraft()) }
    var editing by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var weeksOpen by remember { mutableStateOf(false) }
    val segment = selectedSection.index
    var homeworkFilterIndex by rememberSaveable { mutableStateOf(0) }
    val homeworkFilter = HomeworkFilter.entries.getOrElse(homeworkFilterIndex) { HomeworkFilter.Pending }
    var selectedHomework by remember { mutableStateOf<ChaoxingHomework?>(null) }

    LaunchedEffect(selectedSection) {
        if (selectedSection == AcademicSection.Homework) onLoadHomework(false)
    }

    val weekIndex = remember(state.weeks, draft.date) { weekIndexOf(draft.date, state.weeks) }
    val weekdayIndex = remember(draft.date) { weekdayIndexOf(draft.date) }
    val weekdayItems = remember { (0..6).map(::weekdayLabel).toPersistentList() }
    val weekPickerLabel = remember(state.weeks, weekIndex) {
        state.weeks.getOrNull(weekIndex)?.let { "第${it.no}周" } ?: "周次"
    }

    // 校验失败的原因在用户动任何一个字段时立刻消失：留着会让人以为「改了也没用」。
    // 保存失败时草稿不变，这个 effect 不会触发，原因得以留在屏幕上。
    LaunchedEffect(draft) { formError = null }

    val openNew = {
        draft = ExamDraft(
            term = state.currentTerm,
            // 用组件库的日期/时间选择器后不再有「空着让用户手打」的状态：
            // 给一个明天上午的默认值，改起来比从零输入快
            date = MochiDate.today().plusDays(1).toString(),
            startTime = "08:00",
            endTime = "09:40",
        )
        formError = null
        weeksOpen = false
        editing = true
    }

    val save = {
        val reason = draft.validate()
        if (reason != null) {
            formError = reason
        } else {
            onSave(draft)
            formError = null
            editing = false
        }
    }

    when {
        state.isLoading && selectedSection == AcademicSection.Exams -> MochiLargeTitleScaffold(title = "考试", modifier = modifier) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 120.dp),
                contentAlignment = Alignment.Center,
            ) {
                MochiActivityIndicator(size = 32.dp)
            }
        }

        else -> ExamsContent(
            state = state,
            homeworkState = homeworkState,
            segment = segment,
            onSelectSegment = { onSelectSection(AcademicSection.fromIndex(it)) },
            homeworkFilter = homeworkFilter,
            onSelectHomeworkFilter = { homeworkFilterIndex = it.ordinal },
            onLoadHomework = onLoadHomework,
            onOpenHomework = { selectedHomework = it },
            onTermSelected = onTermSelected,
            onRefresh = onRefresh,
            onOpenSettings = onOpenSettings,
            onAdd = openNew,
            onEdit = { item ->
                draft = ExamDraft.of(item)
                formError = null
                weeksOpen = false
                editing = true
            },
            modifier = modifier,
        )
    }

    selectedHomework?.let { item ->
        HomeworkDetailSheet(
            item = item,
            ignored = item.id in homeworkState.ignoredIds,
            onDismiss = { selectedHomework = null },
            onIgnore = {
                onIgnoreHomework(item.id)
                selectedHomework = null
            },
            onRestore = {
                onRestoreHomework(item.id)
                selectedHomework = null
            },
        )
    }

    if (editing) {
        val sheetState = rememberMochiSheetState(
            detents = listOf(MochiSheetDetent.Large),
            initial = MochiSheetDetent.Large,
        )
        LaunchedEffect(editing) { sheetState.show() }
        MochiSheet(state = sheetState, onDismiss = { editing = false }) {
        // 保存放在标题栏：软键盘弹起时它永远看得见、点得到，
        // 放在表单底部的话要先把键盘收起来才能存
        MochiSheetHeader(
            title = if (draft.isNew) "添加考试" else "编辑考试",
            actions = {
                MochiButton(
                    onClick = save,
                    style = MochiButtonStyle.Text,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("保存")
                }
            },
        )
        MochiSheetContent(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MochiListSection {
                MochiListTextFieldRow(
                    value = draft.course,
                    onValueChange = { draft = draft.copy(course = it) },
                    label = "课程",
                    placeholder = "课程名",
                )
                MochiListRow(
                    title = "日期",
                    trailing = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            MochiDateField(
                                date = dateOf(draft.date),
                                onDateChange = { draft = draft.copy(date = it.toString()) },
                            )
                            if (state.weeks.isNotEmpty()) {
                                // 必须用日期胶囊内部那颗按钮（MochiPopoverButton）：
                                // 弹层才是从按钮壳变形长出来的（粘连动效）。
                                // 颜色照抄它：不透明 container 底 + content 字
                                val fieldColors = MochiDateFieldDefaults.colors()
                                MochiPopoverButton(
                                    expanded = weeksOpen,
                                    onExpandedChange = { weeksOpen = it },
                                    width = 300.dp,
                                    contentPadding = PaddingValues(12.dp),
                                    behavior = MochiDropdownDefaults.behavior(align = MochiAlign.End),
                                    colors = MochiDropdownDefaults.dropdownColors(
                                        buttonColor = fieldColors.container,
                                        buttonContentColor = fieldColors.content,
                                    ),
                                    buttonPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    buttonMinHeight = 34.dp,
                                    popover = {
                                        val week = state.weeks.getOrNull(weekIndex)
                                        if (week != null) {
                                            Text(
                                                text = weekDateTitle(draft.date, week),
                                                style = MochiTheme.textStyles.footnote,
                                                color = MochiTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            MochiWheelPickerGroup(Modifier.fillMaxWidth()) {
                                                MochiWheelPicker(
                                                    items = state.weeks.map { "第 ${it.no} 周" }.toPersistentList(),
                                                    selectedIndex = weekIndex,
                                                    onSelectedIndexChange = { index ->
                                                        draft = draft.copy(
                                                            date = dateInWeekOf(state.weeks[index], weekdayIndex),
                                                        )
                                                    },
                                                    modifier = Modifier.weight(1.2f),
                                                    alignment = Alignment.End,
                                                )
                                                MochiWheelPicker(
                                                    items = weekdayItems,
                                                    selectedIndex = weekdayIndex,
                                                    onSelectedIndexChange = { index ->
                                                        draft = draft.copy(
                                                            date = dateInWeekOf(state.weeks[weekIndex], index),
                                                        )
                                                    },
                                                    modifier = Modifier.weight(0.8f),
                                                    cyclic = true,
                                                    alignment = Alignment.Start,
                                                )
                                            }
                                        }
                                    },
                                    buttonContent = {
                                        Text(
                                            text = weekPickerLabel,
                                            style = MochiTheme.textStyles.body,
                                            maxLines = 1,
                                        )
                                    },
                                )
                            }
                        }
                    },
                )
                MochiListRow(
                    title = "开始",
                    trailing = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            MochiChip(
                                label = "待定",
                                selected = draft.startTime.isBlank(),
                                onClick = {
                                    draft = draft.copy(
                                        startTime = if (draft.startTime.isBlank()) "08:00" else "",
                                    )
                                },
                            )
                            if (draft.startTime.isNotBlank()) {
                                MochiTimeField(
                                    time = timeOf(draft.startTime, 8, 0),
                                    onTimeChange = {
                                        val next = "%02d:%02d".format(it.hour, it.minute)
                                        draft = if (
                                            draft.endTime.isNotBlank() &&
                                            minutesOf(draft.endTime) <= minutesOf(next)
                                        ) {
                                            draft.copy(startTime = next, endTime = plusMinutes(next, 40))
                                        } else {
                                            draft.copy(startTime = next)
                                        }
                                    },
                                    minuteInterval = 5,
                                )
                            }
                        }
                    },
                )
                MochiListRow(
                    title = "结束",
                    trailing = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            MochiChip(
                                label = "待定",
                                selected = draft.endTime.isBlank(),
                                onClick = {
                                    draft = draft.copy(
                                        endTime = if (draft.endTime.isBlank()) {
                                            if (draft.startTime.isNotBlank()) plusMinutes(draft.startTime, 40) else "09:40"
                                        } else {
                                            ""
                                        },
                                    )
                                },
                            )
                            if (draft.endTime.isNotBlank()) {
                                MochiTimeField(
                                    time = timeOf(draft.endTime, 9, 40),
                                    onTimeChange = {
                                        val picked = "%02d:%02d".format(it.hour, it.minute)
                                        // 结束必须晚于开始：选到更早的时间就顺延到开始后 5 分钟
                                        draft = draft.copy(
                                            endTime = if (
                                                draft.startTime.isNotBlank() &&
                                                minutesOf(picked) <= minutesOf(draft.startTime)
                                            ) {
                                                plusMinutes(draft.startTime, 5)
                                            } else {
                                                picked
                                            },
                                        )
                                    },
                                    minuteInterval = 5,
                                )
                            }
                        }
                    },
                )
                MochiListTextFieldRow(
                    value = draft.place,
                    onValueChange = { draft = draft.copy(place = it) },
                    label = "考场",
                    placeholder = "不知道就先空着",
                )
                MochiListTextFieldRow(
                    value = draft.seat,
                    onValueChange = { draft = draft.copy(seat = it) },
                    label = "座位",
                    placeholder = "座位号",
                )
                MochiListTextFieldRow(
                    value = draft.note,
                    onValueChange = { draft = draft.copy(note = it) },
                    label = "备注",
                    placeholder = "期中 / 期末 / 补考",
                )
            }

            // 校验原因紧跟表单：键盘弹起时这一行还在键盘上方，看得见「改哪里」
            formError?.let { reason ->
                Text(
                    text = reason,
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }

            MochiListSection(header = "学期") {
                // 同主列表：避免 MochiChipGroup 自带的 Offscreen + DstOut 遮罩拖慢弹层首帧
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MochiChip(
                        label = "不填",
                        selected = draft.term.isBlank(),
                        onClick = { draft = draft.copy(term = "") },
                    )
                    termChoices(state, draft.term).forEach { option ->
                        MochiChip(
                            label = option.title,
                            selected = draft.term == option.key,
                            onClick = { draft = draft.copy(term = option.key) },
                        )
                    }
                }
            }

            if (!draft.isNew) {
                MochiListSection {
                    MochiListButton(
                        text = "删除这场考试",
                        onClick = { confirmDelete = true },
                        destructive = true,
                        centered = true,
                    )
                }
            }
        }
        }
    }

    MochiConfirmationDialog(
        visible = confirmDelete,
        onDismissRequest = { confirmDelete = false },
        title = "删除这场考试？",
        message = "删掉后无法恢复。教务发布的考试不受影响。",
        actions = persistentListOf(
            MochiDialogAction(
                label = "取消",
                role = MochiDialogActionRole.Cancel,
                onClick = { confirmDelete = false },
            ),
            MochiDialogAction(
                label = "删除",
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    confirmDelete = false
                    editing = false
                    onDelete(draft.id)
                },
            ),
        ),
    )
}

@Composable
private fun ExamsContent(
    state: ExamsUiState,
    homeworkState: HomeworkUiState,
    segment: Int,
    onSelectSegment: (Int) -> Unit,
    homeworkFilter: HomeworkFilter,
    onSelectHomeworkFilter: (HomeworkFilter) -> Unit,
    onLoadHomework: (force: Boolean) -> Unit,
    onOpenHomework: (ChaoxingHomework) -> Unit,
    onTermSelected: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (ExamItemUi) -> Unit,
    modifier: Modifier,
) {
    val isHomework = segment == 0
    val refreshing = rememberUpdatedState(if (isHomework) homeworkState.busy else state.isRefreshing)
    var hwFilterOpen by remember { mutableStateOf(false) }
    var examTermOpen by remember { mutableStateOf(false) }
    val segmentLabels = remember { persistentListOf("作业", "考试") }
    val segmentBehavior = remember {
        MochiSegmentedDefaults.behavior(height = 40.dp, segmentPadding = 12.dp)
    }
    val hwFilterItems = remember {
        HomeworkFilter.entries.map { MochiItem(it.label) }.toPersistentList()
    }

    MochiLazyLargeTitleScaffold(
        title = if (isHomework) "作业" else "考试",
        subtitle = if (isHomework) {
            homeworkSubtitleOf(homeworkState, state.currentTermCourses, homeworkFilter)
        } else {
            examsSubtitleOf(state)
        },
        modifier = modifier,
        actions = {
            MorphingExamsBarActions(
                showAdd = !isHomework,
                onAdd = onAdd,
                onOpenSettings = onOpenSettings,
            )
        },
        onRefresh = {
            if (isHomework) onLoadHomework(true) else onRefresh()
            // 让下拉刷新指示器跟着真实请求结束，而不是调用后立刻收起
            val started = withTimeoutOrNull(1_500) {
                snapshotFlow { refreshing.value }.first { it }
            }
            if (started == true) {
                withTimeoutOrNull(30_000) {
                    snapshotFlow { refreshing.value }.first { !it }
                }
            }
        },
    ) {
        item(key = "academic-filters") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MochiSegmentedControl(
                    selectedIndex = segment,
                    onSelect = onSelectSegment,
                    items = segmentLabels,
                    behavior = segmentBehavior,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .widthIn(min = 148.dp, max = 180.dp),
                )
                Spacer(Modifier.width(12.dp))
                if (isHomework) {
                    MochiDropdown(
                        expanded = hwFilterOpen,
                        onExpandedChange = { hwFilterOpen = it },
                        items = hwFilterItems,
                        selectedIndex = homeworkFilter.ordinal,
                        onItemClick = { index ->
                            hwFilterOpen = false
                            HomeworkFilter.entries.getOrNull(index)?.let(onSelectHomeworkFilter)
                        },
                        buttonMinHeight = 40.dp,
                        buttonPadding = PaddingValues(horizontal = 16.dp),
                        menuWidth = 148.dp,
                        buttonContent = {
                            Text(
                                text = homeworkFilter.label,
                                maxLines = 1,
                            )
                        },
                    )
                } else if (state.termOptions.isNotEmpty()) {
                    val examDropItems = remember(state.termOptions) {
                        (listOf(MochiItem("全部")) + state.termOptions.map { MochiItem(it.title) })
                            .toPersistentList()
                    }
                    val selectedTermIndex = remember(state.termOptions, state.selectedTerm) {
                        if (state.selectedTerm.isBlank()) {
                            0
                        } else {
                            (state.termOptions.indexOfFirst { it.key == state.selectedTerm } + 1)
                                .coerceAtLeast(0)
                        }
                    }
                    val selectedTermLabel = remember(state.termOptions, state.selectedTerm) {
                        state.termOptions.firstOrNull { it.key == state.selectedTerm }?.title ?: "全部"
                    }
                    MochiDropdown(
                        expanded = examTermOpen,
                        onExpandedChange = { examTermOpen = it },
                        items = examDropItems,
                        selectedIndex = selectedTermIndex,
                        onItemClick = { index ->
                            examTermOpen = false
                            val nextKey = if (index == 0) {
                                ""
                            } else {
                                state.termOptions.getOrNull(index - 1)?.key.orEmpty()
                            }
                            onTermSelected(nextKey)
                        },
                        buttonMinHeight = 40.dp,
                        buttonPadding = PaddingValues(horizontal = 16.dp),
                        menuWidth = 168.dp,
                        buttonContent = {
                            Text(
                                text = selectedTermLabel,
                                maxLines = 1,
                            )
                        },
                    )
                }
            }
        }
        if (isHomework) {
            homeworkItems(
                state = homeworkState,
                termCourses = state.currentTermCourses,
                filter = homeworkFilter,
                onOpenDetail = onOpenHomework,
                onRetry = { onLoadHomework(true) },
                onOpenSettings = onOpenSettings,
            )
        } else {
            examsItems(
                state = state,
                onAdd = onAdd,
                onEdit = onEdit,
            )
        }
    }
}

/**
 * 顶栏右上角水滴融合扩散操作组：
 * - 作业态：单颗 `44.dp` 液态玻璃圆按钮（设置）；
 * - 考试态：从设置圆向左平滑拉出液颈并扩散融合为合并胶囊（+ | 设置）。
 *
 * 与原装 `MochiBarGroup` 保持相同图标尺寸、间距与玻璃质感，
 * 左侧额外预留 `8.dp` 给弹簧微过冲，避免 shader 裁切。
 */
@Composable
private fun MorphingExamsBarActions(
    showAdd: Boolean,
    onAdd: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val density = LocalDensity.current
    val barColors = MochiButtonDefaults.barColors()
    val progress by animateFloatAsState(
        targetValue = if (showAdd) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
        label = "exams-bar-morph",
    )

    val boxWidth = 104.dp
    val boxHeight = 48.dp
    val itemSize = 44.dp
    val itemGap = 4.dp
    val endPad = 2.dp
    val topPad = 2.dp

    val boxWidthPx = with(density) { boxWidth.toPx() }
    val itemPx = with(density) { itemSize.toPx() }
    val gapPx = with(density) { itemGap.toPx() }
    val endPadPx = with(density) { endPad.toPx() }
    val topPadPx = with(density) { topPad.toPx() }
    val maxFusePx = with(density) { 22.dp.toPx() }
    val travelPx = itemPx + gapPx
    val radiusPx = itemPx / 2f

    Box(
        modifier = Modifier.size(width = boxWidth, height = boxHeight),
        contentAlignment = Alignment.CenterEnd,
    ) {
        MochiGlassBlobs(
            blobs = {
                val spread = progress.coerceAtLeast(0f)
                val clamped = progress.coerceIn(0f, 1f)
                val anchorLeft = boxWidthPx - endPadPx - itemPx
                val anchorRight = anchorLeft + itemPx
                val anchorRect = Rect(
                    left = anchorLeft,
                    top = topPadPx,
                    right = anchorRight,
                    bottom = topPadPx + itemPx,
                )
                val dropLeft = (anchorLeft - travelPx * spread).coerceAtLeast(2f)
                // 扩散到后半段逐渐把两圆间的液颈填满，静止时严格还原成无缝合并胶囊
                val bridgeT = ((clamped - 0.55f) / 0.45f).coerceIn(0f, 1f)
                val naturalDropRight = dropLeft + itemPx
                val dropRight = naturalDropRight + (anchorRight - naturalDropRight) * bridgeT
                val dropRect = Rect(
                    left = dropLeft,
                    top = topPadPx,
                    right = dropRight,
                    bottom = topPadPx + itemPx,
                )
                if (spread <= 0.005f) {
                    listOf(MochiBlob(anchorRect, radiusPx))
                } else {
                    listOf(
                        MochiBlob(anchorRect, radiusPx),
                        MochiBlob(dropRect, radiusPx),
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
            fuse = {
                val clamped = progress.coerceIn(0f, 1f)
                val bridgeT = ((clamped - 0.55f) / 0.45f).coerceIn(0f, 1f)
                maxFusePx * (1f - 0.35f * bridgeT)
            },
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(end = endPad, top = topPad, bottom = topPad),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val spread = progress.coerceAtLeast(0f)
            val clamped = progress.coerceIn(0f, 1f)
            val addAlpha = ((clamped - 0.2f) / 0.55f).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .size(itemSize)
                    .graphicsLayer {
                        alpha = addAlpha
                        val scale = 0.45f + 0.55f * spread
                        scaleX = scale
                        scaleY = scale
                        translationX = travelPx * (1f - spread)
                    }
                    .clickable(
                        enabled = showAdd && clamped > 0.35f,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onAdd,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                LitIcon(
                    name = LitIcons.Add,
                    tint = barColors.content,
                    contentDescription = "添加考试",
                )
            }
            Spacer(Modifier.width(itemGap))
            Box(
                modifier = Modifier
                    .size(itemSize)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onOpenSettings,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                LitIcon(
                    name = LitIcons.Settings,
                    tint = barColors.content,
                    contentDescription = "设置",
                )
            }
        }
    }
}

private fun LazyListScope.examsItems(
    state: ExamsUiState,
    onAdd: () -> Unit,
    onEdit: (ExamItemUi) -> Unit,
) {
    if (state.readOnly) {
        item(key = "read-only") {
            MochiListSection {
                MochiListRow(
                    title = "未登录，正在浏览缓存",
                    subtitle = "教务考试来自本地缓存，手动考试照常可改",
                    leading = { LitIcon(LitIcons.Cache) },
                )
            }
        }
    }

    state.error?.let { error ->
        item(key = "error") {
            MochiListSection {
                MochiListRow(
                    title = "刷新失败",
                    subtitle = error,
                    leading = { LitIcon(LitIcons.Warning) },
                )
            }
        }
    }

    if (state.groups.isEmpty()) {
        item(key = "empty") {
            MochiEmptyState(
                title = if (state.selectedTerm.isNotBlank()) "这个学期还没有考试" else "还没有考试安排",
                message = if (state.selectedTerm.isNotBlank()) {
                    "切换学期看看，或者把老师通知的考试记下来。"
                } else {
                    "教务只发布公共课考试，专业课的期末可以自己加。"
                },
                icon = { LitIcon(LitIcons.ExamDay, size = 44.dp) },
                action = {
                    MochiButton(onClick = onAdd) {
                        Text("添加考试")
                    }
                },
            )
        }
    }

    // 逐行懒加载分组，避免整学期大卡片在液态玻璃双层 backdrop 里反复同步大尺寸圆角遮罩
    state.groups.forEach { group ->
        mochiListSection(
            key = "term-${group.key}",
            header = group.title,
            footer = "${group.exams.size} 场",
        ) {
            rows(
                count = group.exams.size,
                key = { i ->
                    val item = group.exams[i]
                    item.id.ifBlank { "$i-${item.course}-${item.rawDate}-${item.rawStartTime}" }
                },
            ) { i ->
                val item = group.exams[i]
                val scheme = MochiTheme.colorScheme
                MochiListRow(
                    title = if (item.note.isBlank()) item.course else "${item.course}（${item.note}）",
                    subtitle = listOf(item.dateLabel, item.timeLabel, item.place, item.seat)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    // 已结束的压淡整行（和课表里上完的课同一套语言），倒计时只给还没考的：
                    // 一颗主题色胶囊，与概览考试卡、课表「本周」标同款
                    value = if (item.isPast) item.relative else "",
                    trailing = if (!item.isPast && item.relative.isNotBlank()) {
                        { LitStatusPill(item.relative, scheme.primary) }
                    } else {
                        null
                    },
                    colors = if (item.isPast) {
                        MochiListDefaults.colors(
                            content = scheme.onSurfaceVariant,
                            secondary = scheme.onSurfaceVariant,
                        )
                    } else {
                        MochiListDefaults.colors()
                    },
                    leading = {
                        LitIcon(if (item.manual) LitIcons.Edit else LitIcons.School)
                    },
                    // 教务来的考试改不了：它每次刷新都会被重新覆盖
                    onClick = if (item.manual) {
                        { onEdit(item) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

/** 表单里的学期胶囊，顺序规则见 [termChoicesOf]。 */
private fun termChoices(state: ExamsUiState, selected: String): List<ExamTermOptionUi> =
    termChoicesOf(state.termOptions, state.currentTerm, selected)

/** 把草稿里的 `2026-01-05` 还原成日期选择器的值；解析不了就落回今天。 */
private fun dateOf(text: String): MochiDate =
    runCatching { java.time.LocalDate.parse(text) }.getOrNull()
        ?.let { MochiDate(it.year, it.monthValue, it.dayOfMonth) }
        ?: MochiDate.today()

/** 当前日期落在第几周；不在任何周内时落到最近的前一周，避免滚轮从第一周开始。 */
private fun weekIndexOf(date: String, weeks: List<ExamWeekUi>): Int {
    if (weeks.isEmpty()) return 0
    val current = runCatching { java.time.LocalDate.parse(date) }.getOrNull() ?: return 0
    val inside = weeks.indexOfFirst { week ->
        val monday = runCatching { java.time.LocalDate.parse(week.monday) }.getOrNull()
            ?: return@indexOfFirst false
        !current.isBefore(monday) && current.isBefore(monday.plusDays(7))
    }
    if (inside >= 0) return inside
    return weeks.indexOfLast { week ->
        val monday = runCatching { java.time.LocalDate.parse(week.monday) }.getOrNull()
        monday != null && !current.isBefore(monday)
    }.coerceAtLeast(0)
}

/** ISO 星期：1 = 周一 … 7 = 周日，转成滚轮的 0..6。 */
private fun weekdayIndexOf(date: String): Int =
    runCatching { java.time.LocalDate.parse(date).dayOfWeek.value - 1 }
        .getOrDefault(0)
        .coerceIn(0, 6)

/** 周次 + 周几 → 具体日期；保留用户明确选中的星期几。 */
private fun dateInWeekOf(week: ExamWeekUi, weekdayIndex: Int): String {
    val monday = runCatching { java.time.LocalDate.parse(week.monday) }.getOrNull()
        ?: return week.monday
    return monday.plusDays(weekdayIndex.coerceIn(0, 6).toLong()).toString()
}

/** 弹层顶部那行：具体日期 + 周几，滚轮只负责选周次 / 周几。 */
private fun weekDateTitle(date: String, week: ExamWeekUi): String {
    val current = runCatching { java.time.LocalDate.parse(date) }.getOrNull()
        ?: return week.label
    return "${current.monthValue}月${current.dayOfMonth}日 ${weekdayLabel(current.dayOfWeek.value - 1)}"
}

private fun minutesOf(text: String): Int {
    val match = Regex("""(\d{1,2}):(\d{2})""").find(text) ?: return 0
    val h = match.groupValues[1].toIntOrNull() ?: 0
    val m = match.groupValues[2].toIntOrNull() ?: 0
    return h * 60 + m
}

private fun plusMinutes(text: String, delta: Int): String {
    val total = (minutesOf(text) + delta).coerceIn(0, 23 * 60 + 55)
    return "%02d:%02d".format(total / 60, total % 60)
}

/** 把草稿里的 `08:00` 还原成时间选择器的值；解析不了就用调用方给的默认时刻。 */
private fun timeOf(text: String, hour: Int, minute: Int): MochiTime {
    val match = Regex("""(\d{1,2}):(\d{2})""").find(text) ?: return MochiTime(hour, minute)
    val h = match.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: hour
    val m = match.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: minute
    return MochiTime(h, m)
}

@Preview(name = "考试 · 浅色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun ExamsScreenPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        ExamsScreen(
            state = previewExamsState,
            onTermSelected = {},
            onRefresh = {},
            onSave = {},
            onDelete = {},
            onOpenSettings = {},
        )
    }
}

@Preview(name = "考试 · 深色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun ExamsScreenDarkPreview() {
    LitTheme(darkTheme = true, dynamicColor = false) {
        ExamsScreen(
            state = previewExamsState,
            homeworkState = previewHomeworkState,
            onTermSelected = {},
            onRefresh = {},
            onSave = {},
            onDelete = {},
            onOpenSettings = {},
        )
    }
}

@Preview(name = "考试 · 大字号", showBackground = true, widthDp = 411, heightDp = 891, fontScale = 1.6f)
@Composable
private fun ExamsScreenLargeFontPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        ExamsScreen(
            state = previewExamsState,
            homeworkState = previewHomeworkState,
            onTermSelected = {},
            onRefresh = {},
            onSave = {},
            onDelete = {},
            onOpenSettings = {},
        )
    }
}

private val previewHomeworkState = HomeworkUiState(
    loaded = true,
    items = listOf(
        ChaoxingHomework("1", "实验四：动态规划与贪心算法报告", "《算法设计与分析》", ChaoxingStatus.Pending, "剩余5小时18分钟"),
        ChaoxingHomework("2", "第 6 章课后习题", "《计算机网络》", ChaoxingStatus.Pending, "剩余2天4小时"),
        ChaoxingHomework("3", "课堂小测 1", "《操作系统》", ChaoxingStatus.Finished, ""),
    ),
)

private val previewExamsState = ExamsUiState(
    selectedTerm = "",
    total = 3,
    currentTerm = "2026-2027-S1",
    termOptions = listOf(
        ExamTermOptionUi("2026-2027-S1", "2026-2027 秋", 2),
        ExamTermOptionUi("2025-2026-S2", "2025-2026 春", 1),
    ),
    groups = listOf(
        ExamTermUi(
            key = "2026-2027-S1",
            title = "2026-2027 学年第一学期",
            exams = listOf(
                ExamItemUi(
                    id = "m1",
                    course = "编译原理",
                    dateLabel = "1月5日 周二",
                    timeLabel = "09:00-11:00",
                    place = "XA107",
                    seat = "座位 12",
                    note = "期末",
                    relative = "32 天后",
                    manual = true,
                    isPast = false,
                    rawDate = "2027-01-05",
                    rawStartTime = "09:00",
                    rawEndTime = "11:00",
                    rawTerm = "2026-2027-S1",
                ),
                ExamItemUi(
                    id = "",
                    course = "高等数学",
                    dateLabel = "1月8日 周五",
                    timeLabel = "14:30-16:10",
                    place = "XB517",
                    seat = "",
                    note = "",
                    relative = "35 天后",
                    manual = false,
                    isPast = false,
                    rawDate = "2027-01-08",
                    rawStartTime = "14:30",
                    rawEndTime = "16:10",
                    rawTerm = "2026-2027-S1",
                ),
            ),
        ),
    ),
)
