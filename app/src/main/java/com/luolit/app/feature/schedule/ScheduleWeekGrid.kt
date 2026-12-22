package com.luolit.app.feature.schedule

import android.content.res.Configuration
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.luolit.app.core.designsystem.component.LitStatusPill
import com.luolit.app.core.designsystem.component.emph
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.theme.CoursePalette
import ui.feice.mochi.anim.mochiReduceMotion
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

/** 选中的课程详情载荷（课程 + 所在日期）。 */
internal data class SelectedLesson(
    val lesson: ScheduleLessonUi,
    val day: ScheduleDayUi,
)

/**
 * 整周课表网格卡片（智能 5/7 列，内部横轴连续滑切周）：
 * - 外层卡片框、左侧月份与时间刻度纵轴、水平分隔线全部保持静止；
 * - 右侧星期日期表头与课表列共用同一个 [axisState] 在裁剪视口内同步左右滑动；
 * - 纵轴按全学期课程统一计算，滑动时相邻两周严格对齐时间刻度且卡片高度不跳动；
 * - 课程块按课程稳定配色渲染，正在上课带高亮描边与实心点，点击弹出详情 [MochiSheet]。
 */
@Composable
internal fun ScheduleWeekGridCard(
    pages: List<ScheduleWeekPageUi>,
    weekIndex: Int,
    maxSwipeIndex: Int,
    canPrevious: Boolean,
    canNext: Boolean,
    axisState: WeekAxisState,
    emptyWeekMessage: String,
    nowMinute: Int,
    onWeekSelected: (Int) -> Unit,
    onLessonClick: (ScheduleLessonUi, ScheduleDayUi) -> Unit,
    modifier: Modifier = Modifier,
    isPageActive: Boolean = true,
) {
    if (pages.isEmpty()) return
    val scheme = MochiTheme.colorScheme
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val allLessons = remember(pages) {
        pages.flatMap { page -> page.days.flatMap { it.lessons } }
    }
    val bounds = remember(allLessons) { dayBoundsOf(allLessons) }
    val slots = remember(bounds, allLessons) { timeSlotsOf(bounds, allLessons) }
    val timeline = remember(slots) { ScheduleGridTimeline(slots) }
    val scale = remember(allLessons) { autoScaleDpPerMin(allLessons) }
    val bodyHeightDp = remember(scale, timeline) {
        (scale * timeline.effectiveMinutes).coerceAtLeast(MIN_GRID_HEIGHT_DP)
    }
    val timeMarks = remember(allLessons, timeline, bodyHeightDp) {
        timeMarksOf(allLessons, timeline, bodyHeightDp)
    }
    val afternoonFraction = remember(bounds, timeline) {
        if (AFTERNOON_LINE_MINUTE in (bounds.startMinute + 1) until bounds.endMinute) {
            timeline.fractionOf(AFTERNOON_LINE_MINUTE)
        } else {
            null
        }
    }
    val nowFraction = remember(bounds, timeline, nowMinute) {
        if (nowMinute in bounds.startMinute..bounds.endMinute) {
            timeline.fractionOf(nowMinute)
        } else {
            null
        }
    }
    val visibleMonthLabel by remember(axisState, pages) {
        derivedStateOf {
            val idx = axisState.position.value.roundToInt().coerceIn(0, pages.lastIndex)
            pages.getOrNull(idx)?.monthLabel.orEmpty()
        }
    }

    MochiListCard(
        modifier = modifier.weekAxisSwipe(
            state = axisState,
            currentPage = weekIndex,
            pageCount = pages.size,
            maxSwipePage = maxSwipeIndex,
            canPrevious = canPrevious,
            canNext = canNext,
            onWeekSelected = onWeekSelected,
            isPageActive = isPageActive,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
        ) {
            // 表头：左侧固定月份 + 右侧横轴滑动的星期与日期
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.width(TIME_COL_WIDTH),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = visibleMonthLabel,
                        style = MochiTheme.textStyles.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                WeekAxisTrack(
                    axisState = axisState,
                    pages = pages,
                    maxSwipeIndex = maxSwipeIndex,
                    modifier = Modifier.weight(1f),
                    fillHeight = false,
                    measureViewport = false,
                ) { page ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        page.visibleGridDays.forEach { day ->
                            GridDayHeaderCell(
                                day = day,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(scheme.outlineVariant.copy(alpha = 0.5f)),
            )
            Spacer(Modifier.height(6.dp))

            // 时间轴主体：左侧固定刻度 + 右侧横轴滑动的课表列
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(bodyHeightDp.dp),
            ) {
                // 左侧时间刻度列
                Box(
                    modifier = Modifier
                        .width(TIME_COL_WIDTH)
                        .fillMaxHeight(),
                ) {
                    timeMarks.forEach { mark ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .alignTopFraction(mark.topFraction)
                                .padding(end = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (mark.sectionLabel.isNotEmpty()) {
                                Text(
                                    text = mark.sectionLabel,
                                    style = emph(MochiTheme.textStyles.labelSmall, FontWeight.SemiBold),
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            Text(
                                text = mark.startTime,
                                style = MochiTheme.textStyles.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                WeekAxisTrack(
                    axisState = axisState,
                    pages = pages,
                    maxSwipeIndex = maxSwipeIndex,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    fillHeight = true,
                    measureViewport = true,
                ) { page ->
                    WeekGridPageBody(
                        page = page,
                        bounds = bounds,
                        timeline = timeline,
                        afternoonFraction = afternoonFraction,
                        nowFraction = nowFraction,
                        isLandscape = isLandscape,
                        emptyWeekMessage = emptyWeekMessage,
                        onLessonClick = onLessonClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekGridPageBody(
    page: ScheduleWeekPageUi,
    bounds: ScheduleDayBounds,
    timeline: ScheduleGridTimeline,
    afternoonFraction: Float?,
    nowFraction: Float?,
    isLandscape: Boolean,
    emptyWeekMessage: String,
    onLessonClick: (ScheduleLessonUi, ScheduleDayUi) -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val gridDays = page.visibleGridDays
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            gridDays.forEach { day ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (day.isToday) scheme.primary.copy(alpha = 0.05f) else Color.Transparent,
                        )
                        .padding(horizontal = 2.dp),
                ) {
                    if (afternoonFraction != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .alignTopFraction(afternoonFraction)
                                .background(scheme.outlineVariant.copy(alpha = 0.4f)),
                        )
                    }
                    if (day.isToday && nowFraction != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .alignTopFraction(nowFraction),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(scheme.primary),
                            )
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(1.5.dp)
                                    .background(scheme.primary.copy(alpha = 0.75f)),
                            )
                        }
                    }

                    day.lessons.forEach { lesson ->
                        val from = lesson.startMinute.coerceIn(bounds.startMinute, bounds.endMinute)
                        val to = lesson.endMinute.coerceIn(bounds.startMinute, bounds.endMinute)
                        if (to > from) {
                            val (topFrac, bottomFrac) = timeline.rangeOf(from, to)
                            GridLessonBlock(
                                lesson = lesson,
                                compact = gridDays.size >= 7,
                                landscape = isLandscape,
                                onClick = { onLessonClick(lesson, day) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .placeFraction(
                                        topFraction = topFrac,
                                        heightFraction = (bottomFrac - topFrac).coerceAtLeast(0.05f),
                                    ),
                            )
                        }
                    }
                }
            }
        }

        if (page.isEmpty) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LitIcon(
                    LitIcons.Today,
                    size = 36.dp,
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                )
                Text(
                    text = "这一周没有排课",
                    style = emph(
                        MochiTheme.textStyles.subhead.copy(textAlign = TextAlign.Center),
                        FontWeight.Medium,
                    ),
                    color = scheme.onSurface,
                )
                Text(
                    text = emptyWeekMessage,
                    style = MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GridDayHeaderCell(day: ScheduleDayUi, modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    Column(
        modifier = modifier.padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = day.shortWeekday,
            style = emph(
                MochiTheme.textStyles.labelSmall,
                if (day.isToday) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (day.isToday) scheme.primary else scheme.onSurfaceVariant,
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(if (day.isToday) scheme.primary else Color.Transparent)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = day.dayOfMonth.ifEmpty { day.dateLabel },
                style = emph(
                    MochiTheme.textStyles.labelMedium,
                    if (day.isToday) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (day.isToday) scheme.onPrimary else scheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun GridLessonBlock(
    lesson: ScheduleLessonUi,
    compact: Boolean,
    landscape: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    val tint = CoursePalette.tint(lesson.colorIndex, scheme.isDark)
    val shape = RoundedCornerShape(9.dp)
    val bgColor = when {
        lesson.done -> scheme.surfaceContainerLow
        lesson.ongoing -> tint.copy(alpha = if (scheme.isDark) 0.28f else 0.20f)
        else -> tint.copy(alpha = if (scheme.isDark) 0.20f else 0.14f)
    }
    val borderColor = when {
        lesson.ongoing -> tint
        lesson.done -> scheme.outlineVariant.copy(alpha = 0.45f)
        else -> tint.copy(alpha = 0.28f)
    }
    val titleColor = if (lesson.done) scheme.onSurfaceVariant else tint

    Box(
        modifier = modifier
            .padding(vertical = 1.5.dp)
            .clip(shape)
            .background(bgColor)
            .border(width = if (lesson.ongoing) 1.5.dp else 0.75.dp, color = borderColor, shape = shape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "${lesson.course} ${lesson.sectionLabel} ${lesson.place}" }
            .padding(
                horizontal = when {
                    landscape -> 8.dp
                    compact -> 4.dp
                    else -> 6.dp
                },
                vertical = if (landscape) 5.dp else 4.dp,
            ),
    ) {
        val metaStyle = MochiTheme.textStyles.labelSmall.copy(
            fontSize = if (compact && !landscape) 9.sp else 10.sp,
            lineHeight = if (compact && !landscape) 11.sp else 13.sp,
        )
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = lesson.course,
                style = emph(
                    MochiTheme.textStyles.labelSmall.copy(
                        fontSize = if (compact && !landscape) 10.sp else 11.sp,
                        lineHeight = if (compact && !landscape) 13.sp else 14.sp,
                    ),
                    FontWeight.SemiBold,
                ),
                color = titleColor,
                maxLines = if (landscape) 1 else 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (landscape) {
                if (lesson.shortPlace.isNotBlank() && lesson.shortPlace != "@${lesson.campus}") {
                    Text(
                        text = lesson.shortPlace,
                        style = metaStyle,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (lesson.teacher.isNotBlank()) {
                    Text(
                        text = lesson.teacher,
                        style = metaStyle,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (lesson.campus.isNotBlank()) {
                    Text(
                        text = lesson.campus,
                        style = metaStyle,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else if (lesson.shortPlace.isNotBlank()) {
                Text(
                    text = lesson.shortPlace,
                    style = metaStyle,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (lesson.ongoing) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(tint),
            )
        }
    }
}

/**
 * 「日」视图顶部的一周日期条：只画可见日（周末无课跳过），点哪天下方就切到哪天。
 *
 * - 跨周换数据时整条淡入淡出（`targetState` 用周下标，不用天数据，避免每 30 秒时钟重算自闪）；
 * - [previewPrevious] / [previewNext] 是日卡片横滑时的目标格，按 [previewProgress] 预告高亮（只重绘不重组）；
 * - [contentAlpha] 给日期条自身横滑（切周）时的变暗反馈。
 */
@Composable
internal fun ScheduleDayStripCard(
    pages: List<ScheduleWeekPageUi>,
    week: Int,
    selectedDay: Int,
    onSelectDay: (Int) -> Unit,
    modifier: Modifier = Modifier,
    previewPrevious: Int? = null,
    previewNext: Int? = null,
    previewProgress: () -> Float = { 0f },
    contentAlpha: () -> Float = { 1f },
) {
    val reduceMotion = mochiReduceMotion()
    val latestPages by rememberUpdatedState(pages)
    MochiListCard(modifier = modifier) {
        AnimatedContent(
            targetState = week,
            transitionSpec = {
                if (reduceMotion) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    fadeIn(tween(180, delayMillis = 60)) togetherWith fadeOut(tween(90))
                }
            },
            label = "day-strip-week",
            modifier = Modifier.graphicsLayer { alpha = contentAlpha() },
        ) { shownWeek ->
            val days = latestPages.getOrNull(shownWeek)?.days.orEmpty()
            val visible = remember(days) { visibleDayIndicesOf(days) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                visible.forEach { index ->
                    val day = days[index]
                    val selected = shownWeek == week && index == selectedDay
                    val previewSign = when (index) {
                        previewNext -> 1f
                        previewPrevious -> -1f
                        else -> 0f
                    }
                    DayStripCell(
                        day = day,
                        selected = selected,
                        previewSign = previewSign,
                        previewProgress = previewProgress,
                        onClick = { onSelectDay(index) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun DayStripCell(
    day: ScheduleDayUi,
    selected: Boolean,
    previewSign: Float,
    previewProgress: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    val cellShape = RoundedCornerShape(14.dp)
    val container by animateColorAsState(
        targetValue = when {
            selected -> scheme.primary
            day.isToday -> scheme.primary.copy(alpha = 0.10f)
            else -> Color.Transparent
        },
        label = "day-cell-container",
    )
    val weekdayColor by animateColorAsState(
        when {
            selected -> scheme.onPrimary.copy(alpha = 0.85f)
            day.isToday -> scheme.primary
            else -> scheme.onSurfaceVariant
        },
        label = "day-cell-weekday",
    )
    val dayNumColor by animateColorAsState(
        when {
            selected -> scheme.onPrimary
            day.isToday -> scheme.primary
            else -> scheme.onSurface
        },
        label = "day-cell-num",
    )
    val dotColor = when {
        selected -> scheme.onPrimary
        day.isToday -> scheme.primary
        else -> scheme.primary.copy(alpha = 0.65f)
    }
    val previewColor = scheme.primary

    Column(
        modifier = modifier
            .clip(cellShape)
            .drawBehind {
                drawRect(container)
                if (previewSign != 0f) {
                    val amount = (previewProgress() * previewSign).coerceIn(0f, 1f)
                    if (amount > 0f) drawRect(previewColor.copy(alpha = PREVIEW_MAX_ALPHA * amount))
                }
            }
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = day.shortWeekday,
            style = MochiTheme.textStyles.labelSmall,
            color = weekdayColor,
            maxLines = 1,
        )
        Text(
            text = day.dayOfMonth.ifEmpty { day.dateLabel },
            style = emph(MochiTheme.textStyles.subhead, FontWeight.SemiBold),
            color = dayNumColor,
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(if (day.lessons.isNotEmpty()) dotColor else Color.Transparent),
        )
    }
}

/** 日期条目标格预告高亮的最大透明度。 */
private const val PREVIEW_MAX_ALPHA = 0.18f

/**
 * 课程详情底部弹层（Mochi 原生 [MochiSheet]）：周视图与日视图点击任意课程块共用。
 */
@Composable
internal fun ScheduleLessonDetailSheet(
    selected: SelectedLesson,
    weekNo: Int?,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Medium))
    LaunchedEffect(selected) { sheetState.show() }

    val lesson = selected.lesson
    val day = selected.day
    val scheme = MochiTheme.colorScheme
    val tint = CoursePalette.tint(lesson.colorIndex, scheme.isDark)
    val statusText = when {
        lesson.ongoing -> "正在上课"
        lesson.done -> "今日已结束"
        day.isToday -> "今日待上"
        else -> "${day.dateLabel} · ${day.weekdayLabel}"
    }
    val displayWeek = lesson.weekNumber.takeIf { it > 0 } ?: weekNo

    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetHeader(
            title = lesson.course,
            actions = {
                MochiButton(
                    onClick = onDismiss,
                    style = MochiButtonStyle.Text,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("关闭")
                }
            },
        )
        MochiSheetContent(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LitStatusPill(lesson.sectionLabel.ifBlank { "课程" }, tint)
                Text(
                    text = "${lesson.startTime} – ${lesson.endTime}",
                    style = emph(MochiTheme.textStyles.footnote, FontWeight.Medium),
                    color = scheme.onSurface,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = statusText,
                    style = MochiTheme.textStyles.footnote,
                    color = if (lesson.ongoing) tint else scheme.onSurfaceVariant,
                )
            }

            MochiListSection {
                MochiListRow(
                    title = "上课地点",
                    value = lesson.place.ifBlank { "地点待定" },
                    leading = { LitIcon(LitIcons.Pin, size = 20.dp) },
                )
                MochiListRow(
                    title = "任课教师",
                    value = lesson.teacher.ifBlank { "未填写" },
                    leading = { LitIcon(LitIcons.Account, size = 20.dp) },
                )
                MochiListRow(
                    title = "节次与时间",
                    value = "${lesson.sectionLabel} · ${lesson.startTime}–${lesson.endTime}",
                    leading = { LitIcon(LitIcons.Clock, size = 20.dp) },
                )
                MochiListRow(
                    title = "上课日期",
                    value = buildString {
                        append(day.dateLabel)
                        append(" ")
                        append(day.weekdayLabel)
                        if (displayWeek != null && displayWeek > 0) {
                            append(" · 第 ")
                            append(displayWeek)
                            append(" 周")
                        }
                    },
                    leading = { LitIcon(LitIcons.Schedule, size = 20.dp) },
                )
            }
        }
    }
}

/** 按比例摆放课程块：topFraction 决定纵坐标，heightFraction 决定槽高，避免卡片互相压盖。 */
private fun Modifier.placeFraction(topFraction: Float, heightFraction: Float): Modifier =
    this.layout { measurable, constraints ->
        val width = constraints.maxWidth
        val parentHeight = constraints.maxHeight
        val top = (parentHeight * topFraction).toInt().coerceIn(0, parentHeight)
        val slotHeight = (parentHeight * heightFraction).toInt().coerceAtLeast(1)
        val clampedHeight = slotHeight.coerceAtMost((parentHeight - top).coerceAtLeast(1))
        val placeable = measurable.measure(
            constraints.copy(
                minWidth = width,
                maxWidth = width,
                minHeight = clampedHeight,
                maxHeight = clampedHeight,
            ),
        )
        layout(width, placeable.height) {
            placeable.place(0, top)
        }
    }

/** 按纵向比例放置单条分隔线或时间刻度，不改变其自身尺寸。 */
private fun Modifier.alignTopFraction(fraction: Float): Modifier =
    this.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val top = (constraints.maxHeight * fraction).toInt().coerceIn(0, (constraints.maxHeight - placeable.height).coerceAtLeast(0))
        layout(placeable.width, placeable.height) {
            placeable.place(0, top)
        }
    }

private val TIME_COL_WIDTH = 36.dp
private const val MIN_GRID_HEIGHT_DP = 420f
private const val AFTERNOON_LINE_MINUTE = 14 * 60
