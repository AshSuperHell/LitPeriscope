package com.luolit.app.feature.schedule

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.theme.LitTheme
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/**
 * 原生课表页：按天分组，每天一条纵向时间轴。
 *
 * 形态沿用重构前的旧界面（周次切换 + 按天卡片 + 紧凑时间轴），组件全部换成 Mochi。
 * 刻意**不做** 7 列网格：那套要按分钟比例摆卡片、处理自动缩放与刻度碰撞，
 * 成本是这套的四五倍，而手机横屏看课表不是主要场景。
 *
 * 数据与判定都在 [scheduleUiStateOf]，这里只负责画与转发意图。
 */
@Composable
fun ScheduleScreen(
    state: ScheduleUiState,
    onWeekSelected: (Int) -> Unit,
    onBackToThisWeek: () -> Unit,
    onRefresh: () -> Unit,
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
            onBackToThisWeek = onBackToThisWeek,
            onRefresh = onRefresh,
            modifier = modifier,
        )
    }
}

@Composable
private fun ScheduleContent(
    state: ScheduleUiState,
    onWeekSelected: (Int) -> Unit,
    onBackToThisWeek: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier,
) {
    val refreshing = rememberUpdatedState(state.isRefreshing)

    MochiLazyLargeTitleScaffold(
        title = "课表",
        subtitle = scheduleSubtitleOf(state),
        modifier = modifier,
        actions = {
            MochiBarIconButton(
                onClick = onRefresh,
                enabled = !state.isRefreshing,
                contentKey = "schedule-refresh",
            ) {
                LitIcon(LitIcons.Refresh, contentDescription = "刷新课表")
            }
        },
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
            onWeekSelected = onWeekSelected,
            onBackToThisWeek = onBackToThisWeek,
        )
    }
}

private fun LazyListScope.scheduleItems(
    state: ScheduleUiState,
    onWeekSelected: (Int) -> Unit,
    onBackToThisWeek: () -> Unit,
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

    // 周次切换固定在列表里而不是悬浮：它只在顶部出现一次，
    // 滚动时跟着走不影响使用，还能省掉一层浮层遮挡
    item(key = "week-picker") {
        // 间距交给 Mochi 的 contentSpacing，这里不再叠一层：横向由列表项自己给 16dp
        WeekPicker(state = state, onWeekSelected = onWeekSelected, onBackToThisWeek = onBackToThisWeek)
    }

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

    items(state.days, key = { "day-${it.date}" }) { day ->
        DayCard(day = day)
    }
}

/**
 * 周次入口：一个下拉 + 一个「回到本周」。
 *
 * 旧界面这里是一整排胶囊，但一学期 18~20 周，胶囊横排根本放不下，
 * 只能横向滚动，找第 15 周要滑很久。下拉一次能看到全部周次和日期范围。
 *
 * **下拉外面不套 `MochiListSection`**：两个形状叠在一起必然要对圆角。
 * 下拉按钮自己就是一块有底色的面板，再包一层白卡片只能露出四角的一小条白边
 * （真机上看着像按钮没对齐）。直接铺在页面底色上，边界只出现一次。
 *
 * 圆角统一到 26dp（`MochiListDefaults.sectionCorner`）：Mochi 下拉默认是
 * 10000dp 的全圆胶囊，但这里放的是**两行**字，全圆角会把它鼓成一只椭圆药丸，
 * 跟下面方正的日期卡片完全是两种语言。
 */
@Composable
private fun WeekPicker(
    state: ScheduleUiState,
    onWeekSelected: (Int) -> Unit,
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

    Column(Modifier.fillMaxWidth()) {
        MochiDropdown(
            expanded = expanded,
            onExpandedChange = { expanded = it },
            items = items,
            onItemClick = { index ->
                expanded = false
                onWeekSelected(index)
            },
            selectedIndex = state.weekIndex,
            modifier = Modifier.fillMaxWidth(),
            buttonPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            // 默认是 10000dp（两端全圆的胶囊）。这个按钮里放的是**两行**文字，
            // 全圆角会让它鼓成一只椭圆药丸，跟下面方正的日期卡片完全不是一套语言；
            // 改成和 Mochi 列表卡片同款圆角，形状就统一了。
            buttonCornerRadius = DROPDOWN_CORNER,
            buttonContent = {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = current?.let { "第 ${it.no} 周" } ?: "选择周次",
                            style = emph(MochiTheme.textStyles.body, FontWeight.Medium),
                        )
                        if (current != null && current.badge.isNotBlank()) {
                            Spacer(Modifier.width(8.dp))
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
        if (!state.isCurrentWeek) {
            Spacer(Modifier.height(SECTION_GAP))
            // 不用 `MochiListButton`：它是固定胶囊形（圆角 10000dp），
            // 和上面 26dp 的周次按钮摆在一起像两套设计。这里用可点击的列表行，
            // 圆角跟着 `MochiListSection` 走，两块形状就是一套。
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

/** 一天一张卡：日期头 + 时间轴。今天那张带一点主色，不描边（描边会和卡片阴影打架）。 */
@Composable
private fun DayCard(day: ScheduleDayUi) {
    val scheme = MochiTheme.colorScheme
    MochiListCard {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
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
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "没有课",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
                return@Column
            }

            Spacer(Modifier.height(8.dp))
            day.lessons.forEachIndexed { i, lesson ->
                if (i > 0) {
                    Spacer(Modifier.height(8.dp))
                    // 上午最后一节到下午第一节之间插一条「下午」分隔：
                    // 不看时间也能一眼看出半天过去了
                    if (lesson.startSection >= AFTERNOON_START_SECTION &&
                        day.lessons[i - 1].startSection < AFTERNOON_START_SECTION
                    ) {
                        SectionRule("下午")
                        Spacer(Modifier.height(8.dp))
                    }
                }
                LessonRow(lesson = lesson)
            }
        }
    }
}

/** 一节课：左侧时间列 + 竖条 + 右侧课程块。 */
@Composable
private fun LessonRow(lesson: ScheduleLessonUi) {
    val scheme = MochiTheme.colorScheme
    // 时间竖条跟着右侧卡片走高度：用 IntrinsicSize.Min 而不是给个固定高度，
    // 否则卡片矮的时候竖条会长出来一截（旧界面踩过）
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
        LessonBlock(lesson = lesson, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun LessonBlock(lesson: ScheduleLessonUi, modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    val base = courseTint(lesson.colorIndex)
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (lesson.done) scheme.surfaceContainerLow else base.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = lesson.course,
                style = emph(MochiTheme.textStyles.body, FontWeight.Medium),
                // 上完的课整块压淡：列表里一眼就能看出哪些已经过了
                color = if (lesson.done) scheme.onSurfaceVariant else scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (lesson.ongoing) {
                Spacer(Modifier.width(8.dp))
                OngoingBadge(base)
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
private fun OngoingBadge(color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(4.dp))
        Text(
            text = "正在上课",
            style = MochiTheme.textStyles.footnote,
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
private fun WeekBadge(text: String, highlighted: Boolean) {
    val scheme = MochiTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    // 深色下 14% 的主色贴在深底上几乎看不出边界，标签会像 "第 13 周 本周"
                    // 连成一句话；提到 28% 才有"IOS 胶囊"的形
                    highlighted && scheme.isDark -> scheme.primary.copy(alpha = 0.28f)
                    highlighted -> scheme.primary.copy(alpha = 0.14f)
                    else -> scheme.surfaceContainerHigh
                },
            )
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = emph(MochiTheme.textStyles.footnote, FontWeight.Medium),
            color = if (highlighted) scheme.primary else scheme.onSurfaceVariant,
            maxLines = 1,
        )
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

/**
 * 第几节起算下午。
 *
 * 按节次而不是按时间：午休边界因校区而异（有的 11:40 下课，有的 12:10），
 * 但「第 5 节开始是下午」在所有课表里都一样。
 */
private const val AFTERNOON_START_SECTION = 5

/** 区块之间的竖向间距，和 `MochiListDefaults.sectionSpacing` 保持一致。 */
private val SECTION_GAP = 28.dp

/** 周次按钮的圆角：与 Mochi 列表卡片的 `sectionCorner`（26dp）同值。 */
private val DROPDOWN_CORNER = 26.dp

/**
 * 给 Mochi 的字阶加粗。
 *
 * Mochi 的 `Text` 没有 `fontWeight` 参数 —— 字重是字阶本身的一部分，
 * 想加粗只能改 `TextStyle`。
 */
@Composable
private fun emph(style: androidx.compose.ui.text.TextStyle, weight: FontWeight) = style.copy(
    fontWeight = weight,
)

/** 课程色板：六色，饱和度收着一点，压在卡片底上不能跳成标签贴纸。 */
private val CoursePaletteLight = listOf(
    Color(0xFF8B7BE8),
    Color(0xFF5B8DEF),
    Color(0xFF40BE83),
    Color(0xFFE0A93C),
    Color(0xFFEE7BA8),
    Color(0xFF3FA9A0),
)

private val CoursePaletteDark = listOf(
    Color(0xFFA99BF2),
    Color(0xFF7FA8F5),
    Color(0xFF6BD3A4),
    Color(0xFFEBC168),
    Color(0xFFF39BBE),
    Color(0xFF66C4BC),
)

@Composable
private fun coursePalette(): List<Color> =
    if (MochiTheme.colorScheme.isDark) CoursePaletteDark else CoursePaletteLight

@Composable
private fun courseTint(index: Int): Color {
    val palette = coursePalette()
    return palette[index % palette.size]
}

@Composable
private fun courseColor(index: Int, ongoing: Boolean): Color {
    val tint = courseTint(index)
    return if (ongoing) tint else tint.copy(alpha = 0.45f)
}

/** 副标题：周次与节数，让人一眼知道当前在看哪一周。 */
fun scheduleSubtitleOf(state: ScheduleUiState): String = when {
    state.weeks.isEmpty() -> state.termLabel.ifBlank { "还没有课表数据" }
    state.lessonCount == 0 -> "第 ${state.weeks[state.weekIndex].no} 周 · 没有课"
    else -> "第 ${state.weeks[state.weekIndex].no} 周 · ${state.lessonCount} 节"
}

@Preview(name = "课表 · 浅色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun ScheduleScreenPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        ScheduleScreen(
            state = previewScheduleState,
            onWeekSelected = {},
            onBackToThisWeek = {},
            onRefresh = {},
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
            onBackToThisWeek = {},
            onRefresh = {},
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
    lessonCount = 4,
    isCurrentWeek = true,
    days = listOf(
        ScheduleDayUi(
            date = "2026-09-07",
            weekday = 1,
            weekdayLabel = "周一",
            dateLabel = "9月7日",
            isToday = true,
            lessons = listOf(
                ScheduleLessonUi("编译原理", "张老师", "开元校区 XD415", "09:00", "10:40", "01-02 节", 1, ongoing = true, done = false, colorIndex = 1),
                ScheduleLessonUi("高等数学", "李老师", "开元校区 XA107", "14:30", "16:10", "05-06 节", 5, ongoing = false, done = false, colorIndex = 3),
            ),
        ),
        ScheduleDayUi(
            date = "2026-09-08",
            weekday = 2,
            weekdayLabel = "周二",
            dateLabel = "9月8日",
            isToday = false,
            lessons = emptyList(),
        ),
    ),
)