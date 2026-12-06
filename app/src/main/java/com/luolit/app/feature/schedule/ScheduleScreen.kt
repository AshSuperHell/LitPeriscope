package com.luolit.app.feature.schedule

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.component.LitStatusPill
import com.luolit.app.core.designsystem.component.emph
import com.luolit.app.core.designsystem.component.litCardPadding
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.icon.LitSettingsButton
import com.luolit.app.core.designsystem.theme.CoursePalette
import com.luolit.app.core.designsystem.theme.LitTheme
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiDropdown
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

/**
 * 原生课表页：支持「周（智能 5/7 列课表网格）」与「日（顶部日期条 + 单日长条时间轴）」一键切换。
 *
 * 顶部控制行左侧放 Mochi 原生分段选择器（周 / 日），右侧保留周次下拉；
 * 两种视图的课程块点击后均弹出同一套 Mochi 底部课程详情弹层。
 * 数据与判定都在 [scheduleUiStateOf]，这里只负责画与转发意图。
 */
@Composable
fun ScheduleScreen(
    state: ScheduleUiState,
    onWeekSelected: (Int) -> Unit,
    onViewModeSelected: (ScheduleViewMode) -> Unit,
    onBackToThisWeek: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
            modifier = modifier,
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
    modifier: Modifier,
) {
    val refreshing = rememberUpdatedState(state.isRefreshing)
    var selectedLesson by remember { mutableStateOf<SelectedLesson?>(null) }

    // 日视图选中哪一天：切到包含「今天」的周时自动落到今天，否则默认周一（下标 0）
    val defaultDayIndex = remember(state.weekIndex, state.days) {
        state.days.indexOfFirst { it.isToday }.takeIf { it >= 0 } ?: 0
    }
    var selectedDayIndex by remember(state.weekIndex) { mutableIntStateOf(defaultDayIndex) }
    LaunchedEffect(state.days.size) {
        if (state.days.isNotEmpty() && selectedDayIndex !in state.days.indices) {
            selectedDayIndex = defaultDayIndex.coerceIn(0, state.days.lastIndex)
        }
    }

    MochiLazyLargeTitleScaffold(
        title = "课表",
        subtitle = scheduleSubtitleOf(state),
        modifier = modifier,
        // 刷新交给下拉；右上角空出来的位置给设置，四个一级页面都一样。
        actions = { LitSettingsButton(onClick = onOpenSettings) },
        onRefresh = {
            onRefresh()
            // 让下拉指示器跟着真实请求结束，而不是调用后立刻收起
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
            // 没有课表：不是「这一周没课」，是整份数据都没到，文案要分开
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
            selectedDayIndex = selectedDayIndex,
            onSelectDay = { selectedDayIndex = it },
            onWeekSelected = onWeekSelected,
            onViewModeSelected = onViewModeSelected,
            onBackToThisWeek = onBackToThisWeek,
            onLessonClick = { lesson, day -> selectedLesson = SelectedLesson(lesson, day) },
        )
    }

    selectedLesson?.let { detail ->
        ScheduleLessonDetailSheet(
            selected = detail,
            weekNo = state.weeks.getOrNull(state.weekIndex)?.no,
            onDismiss = { selectedLesson = null },
        )
    }
}

private fun LazyListScope.scheduleItems(
    state: ScheduleUiState,
    selectedDayIndex: Int,
    onSelectDay: (Int) -> Unit,
    onWeekSelected: (Int) -> Unit,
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

    // 顶部控制行：左侧周/日切换（MochiSegmentedControl），右侧周次下拉选择（MochiDropdown）
    item(key = "week-picker") {
        ScheduleControlRow(
            state = state,
            onWeekSelected = onWeekSelected,
            onViewModeSelected = onViewModeSelected,
            onBackToThisWeek = onBackToThisWeek,
        )
    }

    when (state.viewMode) {
        ScheduleViewMode.Week -> {
            if (state.days.all { it.isEmpty }) {
                item(key = "empty-week") {
                    MochiEmptyState(
                        title = "这一周没有排课",
                        message = emptyWeekMessage(state),
                        icon = { LitIcon(LitIcons.Today, size = 44.dp) },
                    )
                }
                return
            }
            item(key = "week-grid") {
                ScheduleWeekGridCard(
                    days = state.visibleGridDays,
                    monthLabel = state.monthLabel,
                    nowMinute = state.nowMinute,
                    onLessonClick = onLessonClick,
                )
            }
        }

        ScheduleViewMode.Day -> {
            if (state.days.isEmpty()) return
            val safeIndex = selectedDayIndex.coerceIn(0, state.days.lastIndex)
            item(key = "day-strip") {
                ScheduleDayStripCard(
                    days = state.days,
                    selectedIndex = safeIndex,
                    onSelectDay = onSelectDay,
                )
            }
            val currentDay = state.days[safeIndex]
            item(key = "day-card-${currentDay.date}") {
                DayCard(
                    day = currentDay,
                    onLessonClick = { lesson -> onLessonClick(lesson, currentDay) },
                )
            }
        }
    }
}

/**
 * 顶部控制行：左侧「周 / 日」Mochi 分段切换器，右侧周次下拉选择器，下方按需展示「回到本周」。
 */
@Composable
private fun ScheduleControlRow(
    state: ScheduleUiState,
    onWeekSelected: (Int) -> Unit,
    onViewModeSelected: (ScheduleViewMode) -> Unit,
    onBackToThisWeek: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val current = state.weeks.getOrNull(state.weekIndex)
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
        MochiSegmentedDefaults.behavior(height = 48.dp, segmentPadding = 16.dp)
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MochiSegmentedControl(
                selectedIndex = if (state.viewMode == ScheduleViewMode.Week) 0 else 1,
                onSelect = { idx ->
                    onViewModeSelected(if (idx == 0) ScheduleViewMode.Week else ScheduleViewMode.Day)
                },
                items = modeLabels,
                behavior = modeBehavior,
            )

            MochiDropdown(
                expanded = expanded,
                onExpandedChange = { expanded = it },
                items = items,
                onItemClick = { index ->
                    expanded = false
                    onWeekSelected(index)
                },
                selectedIndex = state.weekIndex,
                modifier = Modifier.weight(1f),
                buttonPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                // 与 Mochi 列表卡片同款圆角，避免两行文字被全圆角鼓成椭圆药丸
                buttonCornerRadius = DROPDOWN_CORNER,
                buttonContent = {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = current?.let { "第 ${it.no} 周" } ?: "选择周次",
                                style = emph(MochiTheme.textStyles.body, FontWeight.Medium),
                                maxLines = 1,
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
        }
        if (!state.isCurrentWeek) {
            Spacer(Modifier.height(SECTION_GAP))
            MochiListSection {
                MochiListRow(
                    title = "回到本周",
                    subtitle = "跳到第 ${state.weeks.firstOrNull { it.badge == "本周" }?.no ?: "—"} 周",
                    leading = { LitIcon(LitIcons.Today) },
                    onClick = onBackToThisWeek,
                )
            }
        }
    }
}

/** 一天一张卡：日期头 + 长条时间轴。 */
@Composable
private fun DayCard(
    day: ScheduleDayUi,
    onLessonClick: (ScheduleLessonUi) -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    MochiListCard {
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
}

/** 一节课：左侧时间列 + 竖条 + 右侧课程块。 */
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

/** 周次 / 今天标签：与概览、考试页共用同一颗胶囊。 */
@Composable
private fun WeekBadge(text: String, highlighted: Boolean) {
    val scheme = MochiTheme.colorScheme
    if (highlighted) {
        LitStatusPill(text, scheme.primary)
    } else {
        LitStatusPill(text, scheme.onSurfaceVariant, container = scheme.surfaceContainerHigh)
    }
}

/** 上午 / 下午分界：一条细线中间夹一个「下午」。 */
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

/** 第几节起算下午。 */
private const val AFTERNOON_START_SECTION = 5

/** 区块之间的竖向间距，和 `MochiListDefaults.sectionSpacing` 保持一致。 */
private val SECTION_GAP = 16.dp

/** 周次按钮的圆角：与 Mochi 列表卡片的 `sectionCorner`（26dp）同值。 */
private val DROPDOWN_CORNER = 26.dp

@Composable
private fun courseColor(index: Int, ongoing: Boolean): Color {
    val tint = CoursePalette.tint(index, MochiTheme.colorScheme.isDark)
    return if (ongoing) tint else tint.copy(alpha = 0.45f)
}

/** 副标题：周次与节数，让人一眼知道当前在看哪一周。 */
fun scheduleSubtitleOf(state: ScheduleUiState): String = when {
    state.weeks.isEmpty() -> state.termLabel.ifBlank { "还没有课表数据" }
    state.lessonCount == 0 -> "第 ${state.weeks[state.weekIndex].no} 周 · 没有课"
    else -> "第 ${state.weeks[state.weekIndex].no} 周 · ${state.lessonCount} 节"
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
    days = listOf(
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
    ),
)
