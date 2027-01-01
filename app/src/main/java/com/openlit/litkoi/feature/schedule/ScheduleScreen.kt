package com.openlit.litkoi.feature.schedule

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.openlit.litkoi.core.designsystem.component.LitStatusPill
import com.openlit.litkoi.core.designsystem.component.emph
import com.openlit.litkoi.core.designsystem.component.litCardPadding
import com.openlit.litkoi.core.designsystem.icon.LitIcon
import com.openlit.litkoi.core.designsystem.icon.LitIcons
import com.openlit.litkoi.core.designsystem.theme.CoursePalette
import com.openlit.litkoi.core.designsystem.theme.LitTheme
import kotlin.math.abs
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.anim.mochiReduceMotion
import ui.feice.mochi.anim.mochiSpring
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiAlign
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@Composable
fun ScheduleScreen(
    state: ScheduleUiState,
    onWeekSelected: (Int) -> Unit,
    onViewModeSelected: (ScheduleViewMode) -> Unit,
    onBackToThisWeek: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    isActive: Boolean = true,
    onOpenSchoolCalendar: () -> Unit = {},
) {
    var wasActive by remember { mutableStateOf(isActive) }
    val latestIsAtDefault by rememberUpdatedState(
        if (state.isHoliday) state.showingHoliday else state.isCurrentWeek,
    )
    val latestHasWeeks by rememberUpdatedState(state.weeks.isNotEmpty())
    val latestOnBackToThisWeek by rememberUpdatedState(onBackToThisWeek)
    val reduceMotion = mochiReduceMotion()
    val dayCursorState = remember { DayCursorState() }
    LaunchedEffect(isActive) {
        val leftPage = wasActive && !isActive
        val resetWeek = shouldResetWeekOnLeave(
            wasShown = wasActive,
            isShown = isActive,
            isCurrentWeek = latestIsAtDefault,
            hasWeeks = latestHasWeeks,
        )
        wasActive = isActive
        if (leftPage) {
            if (!reduceMotion) delay(LEAVE_RESET_DELAY_MS)
            dayCursorState.reset()
            if (resetWeek && !latestIsAtDefault && latestHasWeeks) {
                latestOnBackToThisWeek()
            }
        }
    }

    when {
        state.isLoading -> MochiLargeTitleScaffold(title = "课表", modifier = modifier) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 120.dp),
                contentAlignment = Alignment.Center,
            ) {
                MochiActivityIndicator(size = 32.dp)
            }
        }

        else -> ScheduleContent(
            state = state,
            onWeekSelected = onWeekSelected,
            onViewModeSelected = onViewModeSelected,
            onBackToThisWeek = onBackToThisWeek,
            onRefresh = onRefresh,
            onOpenSettings = onOpenSettings,
            onOpenSchoolCalendar = onOpenSchoolCalendar,
            modifier = modifier,
            isActive = isActive,
            dayCursorState = dayCursorState,
        )
    }
}

@Composable
private fun ScheduleContent(
    state: ScheduleUiState,
    onWeekSelected: (Int) -> Unit,
    onViewModeSelected: (ScheduleViewMode) -> Unit,
    onBackToThisWeek: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSchoolCalendar: () -> Unit,
    modifier: Modifier,
    isActive: Boolean,
    dayCursorState: DayCursorState,
) {
    val refreshing = rememberUpdatedState(state.isRefreshing)
    var selectedLesson by remember { mutableStateOf<SelectedLesson?>(null) }
    val weekAxisState = rememberWeekAxisState(state.weekIndex.coerceAtLeast(0))

    LaunchedEffect(state.weekIndex) {
        if (state.weekIndex < 0) {
            dayCursorState.reset()
        } else {
            dayCursorState.cursor = syncDayCursor(
                cursor = dayCursorState.cursor,
                incomingWeek = state.weekIndex,
                pendingWeeks = dayCursorState.pendingWeeks,
            )
        }
    }
    val dayCursor = if (state.showingHoliday) {
        null
    } else {
        resolveDayCursor(dayCursorState.cursor, state.weekIndex, state.weekPages)
    }
    val todayCursor = remember(state.weekPages) { todayCursorOf(state.weekPages) }
    val daySwipe = rememberDaySwipeState()
    val stripSwipe = rememberDaySwipeState()
    val isDayMode = state.viewMode == ScheduleViewMode.Day
    val backToToday = isDayMode && todayCursor != null
    val showBackButton = !state.isHoliday &&
        if (backToToday) dayCursor != todayCursor else !state.isCurrentWeek
    val selectWeekExplicitly: (Int) -> Unit = { index ->
        dayCursorState.reset()
        onWeekSelected(index)
    }
    val backExplicitly: () -> Unit = {
        dayCursorState.reset()
        onBackToThisWeek()
    }

    MochiLazyLargeTitleScaffold(
        title = "课表",
        subtitle = scheduleSubtitleOf(state),
        modifier = modifier,
        actions = {
            MochiBarGroup(navId = "schedule-actions") {
                MochiBarGroupItem(
                    onClick = onOpenSchoolCalendar,
                    navId = "school-calendar",
                    contentKey = "open-school-calendar",
                ) {
                    LitIcon(name = LitIcons.SchoolCalendar, contentDescription = "校历")
                }
                MochiBarGroupItem(
                    onClick = onOpenSettings,
                    navId = "settings",
                    contentKey = "open-settings",
                ) {
                    LitIcon(name = LitIcons.Settings, contentDescription = "设置")
                }
            }
        },
        onRefresh = {
            onRefresh()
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
        if (state.weeks.isEmpty()) {
            item(key = "no-timetable") {
                MochiEmptyState(
                    title = "还没有课表",
                    message = if (state.readOnly) {
                        "本机没有缓存的课表，登录后刷新一次就有了。"
                    } else {
                        "下拉刷新，或者稍后再试。"
                    },
                    icon = { LitIcon(LitIcons.Schedule, size = 44.dp) },
                    action = {
                        MochiButton(onClick = onRefresh) { Text("刷新课表") }
                    },
                )
            }
            return@MochiLazyLargeTitleScaffold
        }

        scheduleItems(
            state = state,
            weekAxisState = weekAxisState,
            isPageActive = isActive,
            dayCursor = dayCursor,
            daySwipe = daySwipe,
            stripSwipe = stripSwipe,
            onMoveCursor = { to, from -> dayCursorState.moveTo(to, from, onWeekSelected) },
            showBackButton = showBackButton,
            backLabel = if (backToToday) "今天" else "回到本周",
            onWeekSelected = onWeekSelected,
            onWeekPicked = selectWeekExplicitly,
            onViewModeSelected = onViewModeSelected,
            onBackToThisWeek = backExplicitly,
            onLessonClick = { lesson, day -> selectedLesson = SelectedLesson(lesson, day) },
        )
    }

    selectedLesson?.let { detail ->
        val detailWeek = if (isDayMode) dayCursor?.week ?: state.weekIndex else state.weekIndex
        ScheduleLessonDetailSheet(
            selected = detail,
            weekNo = state.weeks.getOrNull(detailWeek)?.no,
            onDismiss = { selectedLesson = null },
        )
    }
}

private fun LazyListScope.scheduleItems(
    state: ScheduleUiState,
    weekAxisState: WeekAxisState,
    isPageActive: Boolean,
    dayCursor: DayCursor?,
    daySwipe: DaySwipeState,
    stripSwipe: DaySwipeState,
    onMoveCursor: (to: DayCursor, from: DayCursor) -> Unit,
    showBackButton: Boolean,
    backLabel: String,
    onWeekSelected: (Int) -> Unit,
    onWeekPicked: (Int) -> Unit,
    onViewModeSelected: (ScheduleViewMode) -> Unit,
    onBackToThisWeek: () -> Unit,
    onLessonClick: (ScheduleLessonUi, ScheduleDayUi) -> Unit,
) {
    if (state.readOnly) {
        item(key = "read-only") {
            MochiListSection {
                MochiListRow(
                    title = "未登录，正在浏览缓存",
                    subtitle = "课表来自本地缓存，登录后才能刷新",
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

    item(key = "week-picker") {
        ScheduleControlRow(
            state = state,
            showBackButton = showBackButton,
            backLabel = backLabel,
            onWeekSelected = onWeekPicked,
            onViewModeSelected = onViewModeSelected,
            onBackToThisWeek = onBackToThisWeek,
        )
    }

    if (state.showingHoliday) {
        item(key = "holiday") {
            MochiEmptyState(
                title = "已放假",
                message = "祝你有个愉快的假期！",
                icon = { LitIcon(LitIcons.Sun, size = 44.dp) },
            )
        }
        return
    }

    when (state.viewMode) {
        ScheduleViewMode.Week -> {
            val pages = state.weekPages.ifEmpty {
                listOf(
                    ScheduleWeekPageUi(
                        no = state.weeks.getOrNull(state.weekIndex)?.no ?: 0,
                        monthLabel = state.monthLabel,
                        days = state.days,
                    ),
                )
            }
            item(key = "week-grid") {
                ScheduleWeekGridCard(
                    pages = pages,
                    weekIndex = state.weekIndex,
                    maxSwipeIndex = state.maxSwipeWeekIndex,
                    canPrevious = state.canSwipeToPreviousWeek,
                    canNext = state.canSwipeToNextWeek,
                    axisState = weekAxisState,
                    nowMinute = state.nowMinute,
                    onWeekSelected = onWeekSelected,
                    onLessonClick = onLessonClick,
                    isPageActive = isPageActive,
                )
            }
        }

        ScheduleViewMode.Day -> {
            val cursor = dayCursor ?: return
            val pages = state.weekPages
            val maxWeek = pages.lastIndex.coerceAtLeast(0)
            val prevDay = dayCursorStep(cursor, -1, pages, maxWeek)
            val nextDay = dayCursorStep(cursor, 1, pages, maxWeek)
            val prevWeek = weekCursorStep(cursor, -1, pages, maxWeek)
            val nextWeek = weekCursorStep(cursor, 1, pages, maxWeek)
            item(key = "day-strip") {
                ScheduleDayStripCard(
                    pages = pages,
                    week = cursor.week,
                    maxWeek = maxWeek,
                    selectedDay = cursor.day,
                    onSelectDay = { d -> onMoveCursor(DayCursor(cursor.week, d), cursor) },
                    daySwipe = daySwipe,
                    stripSwipe = stripSwipe,
                    hasSameWeekPrevious = prevDay?.week == cursor.week,
                    hasSameWeekNext = nextDay?.week == cursor.week,
                    modifier = Modifier.scheduleStepSwipe(
                        state = stripSwipe,
                        canPrevious = prevWeek != null,
                        canNext = nextWeek != null,
                        previousLabel = "上一周",
                        nextLabel = "下一周",
                        anchorKey = cursor.week,
                    ) { delta -> (if (delta > 0) nextWeek else prevWeek)?.let { onMoveCursor(it, cursor) } },
                )
            }
            //key 必须固定：带日期的话换一天就是换一个 item，切换动画不会播
            item(key = "day-card") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = DAY_SWIPE_MIN_HEIGHT)
                        .scheduleStepSwipe(
                            state = daySwipe,
                            canPrevious = prevDay != null,
                            canNext = nextDay != null,
                            previousLabel = "前一天",
                            nextLabel = "后一天",
                            anchorKey = cursor,
                        ) { delta -> (if (delta > 0) nextDay else prevDay)?.let { onMoveCursor(it, cursor) } },
                ) {
                    DayCard(
                        cursor = cursor,
                        pages = pages,
                        daySwipe = daySwipe,
                        onLessonClick = onLessonClick,
                    )
                }
            }
        }
    }
}

//顶部控制行：左侧「周 / 日」分段切换器，中间按需出现「回到本周」胶囊，右侧保留醒目的两行周次下拉，避免切离本周时多出一行顶动下方课表卡片。
@Composable
private fun ScheduleControlRow(
    state: ScheduleUiState,
    showBackButton: Boolean,
    backLabel: String,
    onWeekSelected: (Int) -> Unit,
    onViewModeSelected: (ScheduleViewMode) -> Unit,
    onBackToThisWeek: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val current = if (state.showingHoliday) null else state.weeks.getOrNull(state.weekIndex)
    val items = remember(state.weeks) {
        state.weeks.map { week ->
            MochiItem(
                label = if (week.badge.isBlank()) {
                    "第 ${week.no} 周 · ${week.detail}"
                } else {
                    "第 ${week.no} 周 · ${week.detail} · ${week.badge}"
                },
            )
        }.toPersistentList()
    }
    val modeLabels = remember { persistentListOf("周", "日") }
    val modeBehavior = remember {
        MochiSegmentedDefaults.behavior(height = CONTROL_HEIGHT, segmentPadding = 12.dp)
    }
    val dropdownBehavior = remember {
        MochiDropdownDefaults.behavior(align = MochiAlign.End)
    }
    val reserveLabel = if (state.viewMode == ScheduleViewMode.Day) "今天" else "回到本周"
    val backTextStyle = emph(MochiTheme.textStyles.footnote, FontWeight.Medium)
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val reservedBackWidthPx = remember(textMeasurer, backTextStyle, density, reserveLabel) {
        val textWidth = textMeasurer.measure(reserveLabel, style = backTextStyle).size.width
        with(density) {
            maxOf(
                CONTROL_HEIGHT.roundToPx(),
                textWidth + (BACK_BUTTON_HORIZONTAL_PADDING * 2).roundToPx(),
            )
        }
    }

    ScheduleControlBarLayout(
        showBackButton = showBackButton,
        reservedBackWidthPx = reservedBackWidthPx,
        modeControl = {
            MochiSegmentedControl(
                selectedIndex = if (state.viewMode == ScheduleViewMode.Week) 0 else 1,
                onSelect = { idx ->
                    onViewModeSelected(if (idx == 0) ScheduleViewMode.Week else ScheduleViewMode.Day)
                },
                items = modeLabels,
                behavior = modeBehavior,
                //单字标签按内容自适应会窄于高度，选中块看起来像圆片、贴不住外框
                modifier = Modifier.width(104.dp),
            )
        },
        weekDropdown = {
            MochiDropdown(
                expanded = expanded,
                onExpandedChange = { expanded = it },
                items = items,
                onItemClick = { index ->
                    expanded = false
                    onWeekSelected(index)
                },
                selectedIndex = if (state.showingHoliday) -1 else state.weekIndex,
                behavior = dropdownBehavior,
                menuWidth = WEEK_MENU_WIDTH,
                buttonMinHeight = CONTROL_HEIGHT,
                buttonPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                buttonCornerRadius = DROPDOWN_CORNER,
                buttonContent = {
                    Column(Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.heightIn(min = WEEK_TITLE_ROW_MIN_HEIGHT),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = when {
                                    state.showingHoliday -> "已放假"
                                    current != null -> "第 ${current.no} 周"
                                    else -> "选择周次"
                                },
                                style = emph(MochiTheme.textStyles.body, FontWeight.Medium),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (current != null && current.badge.isNotBlank()) {
                                Spacer(Modifier.width(6.dp))
                                WeekBadge(current.badge, highlighted = current.badge == "本周")
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = current?.range ?: "共 ${state.weeks.size} 个教学周",
                            style = MochiTheme.textStyles.footnote,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
            )
        },
        backButton = {
            MochiButton(
                onClick = onBackToThisWeek,
                style = MochiButtonStyle.Tonal,
                minHeight = CONTROL_HEIGHT,
                contentPadding = PaddingValues(horizontal = BACK_BUTTON_HORIZONTAL_PADDING),
            ) {
                Text(
                    text = backLabel,
                    style = backTextStyle,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        },
    )
}

//固定「第 X 周」下拉胶囊的宽度与右对齐位置：无论当前是否在本周，都预留左侧「回到本周」的槽位，避免切离本周时胶囊突然变窄或左右跳动。
@Composable
private fun ScheduleControlBarLayout(
    showBackButton: Boolean,
    reservedBackWidthPx: Int,
    modeControl: @Composable () -> Unit,
    weekDropdown: @Composable () -> Unit,
    backButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val gapPx = with(LocalDensity.current) { CONTROL_ROW_GAP.roundToPx() }
    val maxDropdownWidthPx = with(LocalDensity.current) { WEEK_DROPDOWN_MAX_WIDTH.roundToPx() }
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            modeControl()
            weekDropdown()
            if (showBackButton) {
                backButton()
            }
        },
    ) { measurables, constraints ->
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val modePlaceable = measurables[0].measure(looseConstraints)
        val backPlaceable = measurables.getOrNull(2)?.measure(looseConstraints)
        val backSlotWidth = maxOf(reservedBackWidthPx, backPlaceable?.width ?: 0)
        val availableForDropdown =
            (constraints.maxWidth - modePlaceable.width - gapPx * 2 - backSlotWidth).coerceAtLeast(0)
        val dropdownWidth = minOf(availableForDropdown, maxDropdownWidthPx)
        val dropdownPlaceable = measurables[1].measure(
            constraints.copy(
                minWidth = dropdownWidth,
                maxWidth = dropdownWidth,
                minHeight = 0,
            ),
        )
        val rowHeight = maxOf(
            modePlaceable.height,
            dropdownPlaceable.height,
            backPlaceable?.height ?: 0,
        )
        val layoutWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            modePlaceable.width + gapPx * 2 + backSlotWidth + dropdownPlaceable.width
        }
        val dropdownX = (layoutWidth - dropdownPlaceable.width).coerceAtLeast(0)
        layout(layoutWidth, rowHeight) {
            modePlaceable.placeRelative(0, (rowHeight - modePlaceable.height) / 2)
            backPlaceable?.let { back ->
                val backX = (dropdownX - gapPx - back.width)
                    .coerceAtLeast(modePlaceable.width + gapPx)
                back.placeRelative(backX, (rowHeight - back.height) / 2)
            }
            dropdownPlaceable.placeRelative(dropdownX, (rowHeight - dropdownPlaceable.height) / 2)
        }
    }
}

@Composable
private fun DayCard(
    cursor: DayCursor,
    pages: List<ScheduleWeekPageUi>,
    daySwipe: DaySwipeState,
    onLessonClick: (ScheduleLessonUi, ScheduleDayUi) -> Unit,
) {
    val reduceMotion = mochiReduceMotion()
    val density = LocalDensity.current
    val shiftInPx = with(density) { DAY_CARD_SHIFT_IN.roundToPx() }
    val shiftOutPx = with(density) { DAY_CARD_SHIFT_OUT.roundToPx() }
    val latestPages by rememberUpdatedState(pages)
    MochiListCard(
        modifier = Modifier.graphicsLayer {
            if (!reduceMotion && daySwipe.isDragging) {
                val s = 1f - CARD_SHELL_SCALE_DROP * abs(daySwipe.progress.value).coerceAtMost(1f)
                scaleX = s
                scaleY = s
            }
        },
    ) {
        AnimatedContent(
            targetState = cursor,
            transitionSpec = {
                if (reduceMotion) {
                    EnterTransition.None togetherWith ExitTransition.None using null
                } else {
                    val dir = dayCursorDirection(initialState, targetState).let { if (it == 0) 1 else it }
                    (fadeIn(tween(240, delayMillis = 40)) +
                        scaleIn(DAY_CARD_SCALE_ENTER_SPEC, initialScale = 0.96f) +
                        slideInHorizontally(DAY_CARD_SLIDE_ENTER_SPEC) { dir * shiftInPx }) togetherWith
                        (fadeOut(tween(110)) +
                            scaleOut(tween(130), targetScale = 0.96f) +
                            slideOutHorizontally(tween(130)) { -dir * shiftOutPx }) using
                        SizeTransform(clip = true) { _, _ -> DAY_CARD_SIZE_SPEC }
                }
            },
            label = "day-card",
            modifier = Modifier.fillMaxWidth(),
        ) { shown ->
            val day = latestPages.getOrNull(shown.week)?.days?.getOrNull(shown.day) ?: return@AnimatedContent
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val p = if (reduceMotion) 0f else daySwipe.progressFor(shown)
                        val ap = abs(p).coerceAtMost(1f)
                        val s = 1f - CARD_DRAG_SCALE_DROP * ap
                        scaleX = s
                        scaleY = s
                        transformOrigin = TransformOrigin(0.5f + 0.14f * p, 0.5f)
                        alpha = 1f - CARD_DRAG_DIM_FRACTION * ap
                    },
            ) {
                DayCardContent(day = day, onLessonClick = { lesson -> onLessonClick(lesson, day) })
            }
        }
    }
}

@Composable
private fun DayCardContent(
    day: ScheduleDayUi,
    onLessonClick: (ScheduleLessonUi) -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    Column(Modifier.fillMaxWidth().litCardPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = day.weekdayLabel,
                style = emph(MochiTheme.textStyles.body, FontWeight.SemiBold),
                color = if (day.isToday) scheme.primary else scheme.onSurface,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = day.dateLabel,
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
            )
            if (day.isToday) {
                Spacer(Modifier.width(8.dp))
                WeekBadge("今天", highlighted = true)
            }
            Spacer(Modifier.weight(1f))
            if (day.lessons.isNotEmpty()) {
                Text(
                    text = "${day.lessons.size} 节",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
            }
        }

        if (day.isEmpty) {
            Spacer(Modifier.height(16.dp))
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LitIcon(
                    LitIcons.Schedule,
                    size = 28.dp,
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
                Text(
                    text = "这一天没有课",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
            }
            return@Column
        }

        Spacer(Modifier.height(10.dp))
        day.lessons.forEachIndexed { i, lesson ->
            if (i > 0) {
                Spacer(Modifier.height(8.dp))
                if (lesson.startSection >= AFTERNOON_START_SECTION &&
                    day.lessons[i - 1].startSection < AFTERNOON_START_SECTION
                ) {
                    SectionRule("下午")
                    Spacer(Modifier.height(8.dp))
                }
            }
            LessonRow(lesson = lesson, onClick = { onLessonClick(lesson) })
        }
    }
}

@Composable
private fun LessonRow(
    lesson: ScheduleLessonUi,
    onClick: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier.width(52.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                text = lesson.startTime,
                style = emph(MochiTheme.textStyles.footnote, FontWeight.Medium),
                color = if (lesson.done) scheme.onSurfaceVariant else scheme.onSurface,
            )
            Text(
                text = lesson.endTime,
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(courseColor(lesson.colorIndex, lesson.ongoing)),
        )
        Spacer(Modifier.width(8.dp))
        LessonBlock(
            lesson = lesson,
            onClick = onClick,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun LessonBlock(
    lesson: ScheduleLessonUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    val base = CoursePalette.tint(lesson.colorIndex, scheme.isDark)
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (lesson.done) scheme.surfaceContainerLow else base.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = lesson.course,
                style = emph(MochiTheme.textStyles.body, FontWeight.Medium),
                color = if (lesson.done) scheme.onSurfaceVariant else scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (lesson.ongoing) {
                Spacer(Modifier.width(8.dp))
                LitStatusPill("正在上课", base)
            }
        }
        val meta = listOf(lesson.sectionLabel, lesson.place)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        if (meta.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = meta,
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (lesson.teacher.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = lesson.teacher,
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun WeekBadge(text: String, highlighted: Boolean) {
    val scheme = MochiTheme.colorScheme
    if (highlighted) {
        LitStatusPill(text, scheme.primary)
    } else {
        LitStatusPill(text, scheme.onSurfaceVariant, container = scheme.surfaceContainerHigh)
    }
}

@Composable
private fun SectionRule(label: String) {
    val scheme = MochiTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(scheme.outlineVariant))
        Text(
            text = label,
            style = MochiTheme.textStyles.footnote,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        Box(Modifier.weight(1f).height(1.dp).background(scheme.outlineVariant))
    }
}

private val DAY_SWIPE_MIN_HEIGHT = 420.dp

private val DAY_CARD_SHIFT_IN = 22.dp
private val DAY_CARD_SHIFT_OUT = 16.dp
private val DAY_CARD_SCALE_ENTER_SPEC = mochiSpring<Float>(durationMillis = 360, bounce = 0.14)
private val DAY_CARD_SLIDE_ENTER_SPEC = mochiSpring<androidx.compose.ui.unit.IntOffset>(durationMillis = 360, bounce = 0.10)
private val DAY_CARD_SIZE_SPEC = mochiSpring<androidx.compose.ui.unit.IntSize>(durationMillis = 360, bounce = 0.06)

private const val AFTERNOON_START_SECTION = 5

private val CONTROL_HEIGHT = 48.dp

private val CONTROL_ROW_GAP = 8.dp

private val BACK_BUTTON_HORIZONTAL_PADDING = 8.dp

//周次下拉胶囊宽度上限，保证大屏上不会拉得过长。
private val WEEK_DROPDOWN_MAX_WIDTH = 216.dp

private val DROPDOWN_CORNER = 26.dp

//周次下拉第一行最小高度，保证有无「本周」胶囊时行高一致、不顶动下方卡片。
private val WEEK_TITLE_ROW_MIN_HEIGHT = 22.dp

//周次下拉菜单展开宽度，确保完整展示「第 X 周 · N 节 · M 门 · 本周」。
private val WEEK_MENU_WIDTH = 228.dp

//切离课表标签页后延迟复位回本周，等退出转场完成再切，避免动画中途闪回。
private const val LEAVE_RESET_DELAY_MS = 380L

@Composable
private fun courseColor(index: Int, ongoing: Boolean): Color {
    val tint = CoursePalette.tint(index, MochiTheme.colorScheme.isDark)
    return if (ongoing) tint else tint.copy(alpha = 0.45f)
}

fun scheduleSubtitleOf(state: ScheduleUiState): String = when {
    state.weeks.isEmpty() -> state.termLabel.ifBlank { "还没有课表数据" }
    state.showingHoliday -> "已放假"
    else -> {
        val no = state.weeks.getOrNull(state.weekIndex)?.no ?: return state.termLabel.ifBlank { "还没有课表数据" }
        if (state.lessonCount == 0) "第 $no 周 · 没有课" else "第 $no 周 · ${state.lessonCount} 节"
    }
}

@Preview(name = "课表 · 周视图浅色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun ScheduleScreenWeekPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        ScheduleScreen(
            state = previewScheduleState,
            onWeekSelected = {},
            onViewModeSelected = {},
            onBackToThisWeek = {},
            onRefresh = {},
            onOpenSettings = {},
        )
    }
}

@Preview(name = "课表 · 日视图浅色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun ScheduleScreenDayPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        ScheduleScreen(
            state = previewScheduleState.copy(viewMode = ScheduleViewMode.Day),
            onWeekSelected = {},
            onViewModeSelected = {},
            onBackToThisWeek = {},
            onRefresh = {},
            onOpenSettings = {},
        )
    }
}

@Preview(name = "课表 · 深色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun ScheduleScreenDarkPreview() {
    LitTheme(darkTheme = true, dynamicColor = false) {
        ScheduleScreen(
            state = previewScheduleState,
            onWeekSelected = {},
            onViewModeSelected = {},
            onBackToThisWeek = {},
            onRefresh = {},
            onOpenSettings = {},
        )
    }
}

@Preview(name = "课表 · 假期状态", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun ScheduleScreenHolidayPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        ScheduleScreen(
            state = previewScheduleState.copy(
                weekIndex = -1,
                isCurrentWeek = false,
                isHoliday = true,
                showingHoliday = true,
            ),
            onWeekSelected = {},
            onViewModeSelected = {},
            onBackToThisWeek = {},
            onRefresh = {},
            onOpenSettings = {},
        )
    }
}

private val previewWeek2Days = listOf(
    ScheduleDayUi(
        date = "2026-09-07",
        weekday = 1,
        weekdayLabel = "周一",
        dateLabel = "9月7日",
        isToday = true,
        shortWeekday = "一",
        dayOfMonth = "7",
        lessons = listOf(
            ScheduleLessonUi(
                course = "算法设计与分析",
                teacher = "王伟静",
                place = "开元校区 XC207",
                startTime = "10:00",
                endTime = "11:40",
                sectionLabel = "03-04 节",
                startSection = 3,
                ongoing = true,
                done = false,
                colorIndex = 1,
                startMinute = 600,
                endMinute = 700,
                shortPlace = "@XC207",
                weekNumber = 2,
            ),
            ScheduleLessonUi(
                course = "计算机网络",
                teacher = "张一民",
                place = "开元校区 XD414",
                startTime = "14:30",
                endTime = "16:10",
                sectionLabel = "05-06 节",
                startSection = 5,
                ongoing = false,
                done = false,
                colorIndex = 3,
                startMinute = 870,
                endMinute = 970,
                shortPlace = "@XD414",
                weekNumber = 2,
            ),
        ),
    ),
    ScheduleDayUi(
        date = "2026-09-08",
        weekday = 2,
        weekdayLabel = "周二",
        dateLabel = "9月8日",
        isToday = false,
        shortWeekday = "二",
        dayOfMonth = "8",
        lessons = listOf(
            ScheduleLessonUi(
                course = "Python核心编程",
                teacher = "刁文广",
                place = "开元校区 XD514",
                startTime = "08:00",
                endTime = "09:40",
                sectionLabel = "01-02 节",
                startSection = 1,
                ongoing = false,
                done = false,
                colorIndex = 4,
                startMinute = 480,
                endMinute = 580,
                shortPlace = "@XD514",
                weekNumber = 2,
            ),
        ),
    ),
    ScheduleDayUi("2026-09-09", 3, "周三", "9月9日", false, emptyList(), "三", "9"),
    ScheduleDayUi("2026-09-10", 4, "周四", "9月10日", false, emptyList(), "四", "10"),
    ScheduleDayUi("2026-09-11", 5, "周五", "9月11日", false, emptyList(), "五", "11"),
    ScheduleDayUi("2026-09-12", 6, "周六", "9月12日", false, emptyList(), "六", "12"),
    ScheduleDayUi("2026-09-13", 7, "周日", "9月13日", false, emptyList(), "日", "13"),
)

private val previewWeek1Days = listOf(
    ScheduleDayUi("2026-08-31", 1, "周一", "8月31日", false, emptyList(), "一", "31"),
    ScheduleDayUi("2026-09-01", 2, "周二", "9月1日", false, emptyList(), "二", "1"),
    ScheduleDayUi("2026-09-02", 3, "周三", "9月2日", false, emptyList(), "三", "2"),
    ScheduleDayUi("2026-09-03", 4, "周四", "9月3日", false, emptyList(), "四", "3"),
    ScheduleDayUi("2026-09-04", 5, "周五", "9月4日", false, emptyList(), "五", "4"),
    ScheduleDayUi("2026-09-05", 6, "周六", "9月5日", false, emptyList(), "六", "5"),
    ScheduleDayUi("2026-09-06", 7, "周日", "9月6日", false, emptyList(), "日", "6"),
)

private val previewScheduleState = ScheduleUiState(
    termLabel = "2026-2027 学年第一学期",
    weeks = listOf(
        ScheduleWeekUi(0, 1, "8月31日 – 9月6日", "0 节", ""),
        ScheduleWeekUi(1, 2, "9月7日 – 9月13日", "18 节 · 9 门", "本周"),
    ),
    weekIndex = 1,
    weekRange = "9月7日 – 9月13日",
    monthLabel = "9月",
    lessonCount = 4,
    isCurrentWeek = true,
    viewMode = ScheduleViewMode.Week,
    nowMinute = 10 * 60 + 20,
    days = previewWeek2Days,
    weekPages = listOf(
        ScheduleWeekPageUi(no = 1, monthLabel = "8月", days = previewWeek1Days),
        ScheduleWeekPageUi(no = 2, monthLabel = "9月", days = previewWeek2Days),
    ),
)
