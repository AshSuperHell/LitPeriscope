package com.luolit.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.luolit.app.data.Lesson
import com.luolit.app.data.Week
import java.time.LocalDate

/** 每天第 5 节起算下午。 */
private const val AFTERNOON_START = 5

@Composable
fun WeekScreen(state: UiState, vm: TaskViewModel, grid: Boolean, widthModifier: Modifier) {
    val data = state.snapshot?.data ?: return
    val weeks = data.weeks
    if (weeks.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("没有课表数据，试着刷新一次", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val index = state.weekIndex.coerceIn(0, weeks.lastIndex)
    val week = weeks[index]
    val today = LocalDate.now().toString()

    if (grid) {
        WeekGrid(week = week, today = today, widthModifier = widthModifier, header = {
            WeekHeader(
                week = week,
                currentWeek = data.currentWeek,
                index = index,
                lastIndex = weeks.lastIndex,
                onPrev = { vm.onWeek(index - 1) },
                onNext = { vm.onWeek(index + 1) },
                onNow = { vm.jumpToWeekOfToday() },
                modifier = widthModifier,
            )
        })
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            WeekHeader(
                week = week,
                currentWeek = data.currentWeek,
                index = index,
                lastIndex = weeks.lastIndex,
                onPrev = { vm.onWeek(index - 1) },
                onNext = { vm.onWeek(index + 1) },
                onNow = { vm.jumpToWeekOfToday() },
                modifier = widthModifier,
            )
        }
        if (week.lessons.isEmpty()) {
            item {
                EmptyWeekNotice(widthModifier)
            }
        }
        items(week.days.size) { dayIndex ->
            val day = week.days[dayIndex]
            DayCard(
                day = day,
                isToday = day.date == today,
                lessons = week.lessonsOn(day.date),
                modifier = widthModifier,
            )
        }
    }
}

@Composable
private fun EmptyWeekNotice(modifier: Modifier) {
    Text(
        "这一周没有排课（可能放假，或课表还没下发）",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** 周标题 + 翻周。 */
@Composable
private fun WeekHeader(
    week: Week,
    currentWeek: Int,
    index: Int,
    lastIndex: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 不画左右翻周大箭头：切周改为长按底部导航「课表」呼出日期轴
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("第 ${week.no} 周", style = MaterialTheme.typography.headlineSmall)
                if (week.no == currentWeek) {
                    Spacer(Modifier.width(8.dp))
                    Pill("本周", MaterialTheme.colorScheme.primary)
                }
            }
            // 窄屏（手机）上日期 + 课时 + 门数一行放不下，会把「门」字挤到单独一行。
            // 这里按屏宽决定是否拆成两行显示。
            val narrow = LocalConfiguration.current.screenWidthDp < 420
            val range = "${LocalDate.parse(week.monday).mdLabel()} – ${LocalDate.parse(week.sunday).mdLabel()}"
            val counts = "${week.lessons.size} 次课 · ${week.lessons.map { it.course }.distinct().size} 门"
            if (narrow) {
                Text(
                    range,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Text(
                    counts,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            } else {
                Text(
                    "$range · $counts",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        // 右上角：始终显示长按提示；不在本周时额外给「回到本周」入口
        Column(horizontalAlignment = Alignment.End) {
            Text(
                "长按课表按钮",
                style = MaterialTheme.typography.labelSmall,
                color = LocalExtraColors.current.muted.copy(alpha = 0.75f),
                maxLines = 1,
                softWrap = false,
            )
            if (week.no != currentWeek) {
                TextButton(
                    onClick = onNow,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                ) { Text("回到本周", style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}

@Composable
private fun NavButton(enabled: Boolean, forward: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (enabled) LocalExtraColors.current.cardAlt else Color.Transparent)
            .border(
                1.dp,
                if (enabled) LocalExtraColors.current.hairline else LocalExtraColors.current.hairline.copy(alpha = 0.4f),
                CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(40.dp)) {
            Icon(
                if (forward) Icons.Filled.ChevronRight else Icons.Filled.ChevronLeft,
                contentDescription = if (forward) "下一周" else "上一周",
                tint = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                },
            )
        }
    }
}

/* ------------------------------------------------------------------ */
/* 手机：按天卡片，课程用时间轴式竖条                                   */
/* ------------------------------------------------------------------ */

@Composable
private fun DayCard(
    day: com.luolit.app.data.WeekDay,
    isToday: Boolean,
    lessons: List<Lesson>,
    modifier: Modifier = Modifier,
) {
    val borderColor = if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else LocalExtraColors.current.hairline
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.05f) else cardBackground())
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                weekdayLabel(day.weekday - 1),
                style = MaterialTheme.typography.titleMedium,
                color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                LocalDate.parse(day.date).mdLabel(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (isToday) {
                Spacer(Modifier.width(8.dp))
                Pill("今天", MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.weight(1f))
            if (lessons.isNotEmpty()) {
                Text(
                    "${lessons.size} 节",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (lessons.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "没有课",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
            return@Column
        }

        Spacer(Modifier.height(10.dp))
        lessons.forEachIndexed { i, lesson ->
            if (i > 0) {
                Spacer(Modifier.height(8.dp))
            }
            TimelineRow(lesson = lesson, showAfternoonDivider = i > 0 && lesson.startSection >= AFTERNOON_START &&
                lessons[i - 1].startSection < AFTERNOON_START)
        }
    }
}

/** 一节课：左侧时间轴，右侧卡片。 */
@Composable
private fun TimelineRow(lesson: Lesson, showAfternoonDivider: Boolean) {
    if (showAfternoonDivider) {
        AfternoonRule()
        Spacer(Modifier.height(8.dp))
    }
    // 用 IntrinsicSize.Min 让竖条高度跟随右侧卡片实际高度，
    // 之前给竖条写 heightIn(min=56dp)，卡片矮时竖条就比卡片长，看着错位
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier.width(58.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                lesson.startTime,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                lesson.endTime,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(10.dp))
        // 竖条与右侧卡片等高，视觉上完全对齐
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(courseColor(lesson.course).copy(alpha = 0.22f)),
        )
        Spacer(Modifier.width(10.dp))
        LessonBlock(lesson = lesson, modifier = Modifier.weight(1f))
    }
}

/** 右侧课程块：色块底 + 课程名 + 教师地点 + 节次。 */
@Composable
private fun LessonBlock(lesson: Lesson, modifier: Modifier = Modifier) {
    val color = courseColor(lesson.course)
    val now = isOngoing(lesson)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.14f))
            .border(
                1.dp,
                if (now) color else color.copy(alpha = 0.25f),
                RoundedCornerShape(10.dp),
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                lesson.course,
                style = MaterialTheme.typography.titleSmall,
                color = color,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                lesson.sectionLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (lesson.meta.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                lesson.meta,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (now) {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(5.dp))
                Text("正在上课", style = MaterialTheme.typography.labelSmall, color = color)
            }
        }
    }
}

@Composable
private fun AfternoonRule() {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(1.dp).background(LocalExtraColors.current.hairline))
        Text(
            "下午",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Box(Modifier.weight(1f).height(1.dp).background(LocalExtraColors.current.hairline))
    }
}

/* ------------------------------------------------------------------ */
/* 平板横屏：7 列，课程块按真实时间高度，不再是等高格子                 */
/* ------------------------------------------------------------------ */

@Composable
private fun WeekGrid(
    week: Week,
    today: String,
    widthModifier: Modifier,
    header: @Composable () -> Unit,
) {
    // 点击课程卡后放大显示的详情
    var detail by remember { mutableStateOf<Lesson?>(null) }
    detail?.let { LessonDetailDialog(lesson = it, onDismiss = { detail = null }) }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        header()
        if (week.lessons.isEmpty()) {
            EmptyWeekNotice(widthModifier)
            return@Column
        }
        Column(
            modifier = widthModifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(cardBackground())
                .border(1.dp, LocalExtraColors.current.hairline, RoundedCornerShape(16.dp)),
        ) {
            // 固定表头：左侧留出时间列的宽度
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.width(TIME_COLUMN_WIDTH))
                week.days.forEach { day ->
                    DayHeader(
                        day = day,
                        isToday = day.date == today,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(LocalExtraColors.current.hairline))

            // 时间轴主体：按「有效分钟」排布，午休等大空档被压缩成一小截，
            // 课程之间不再有大片空白；内容仍超出时整体可上下滑动。
            val bounds = remember(week) { dayBoundsOf(week.lessons) }
            val slots = remember(bounds, week) { timeSlotsOf(bounds, week.lessons) }
            val layout = remember(slots) { TimelineLayout(slots) }
            // 按「课程名 1 行 + 教室地点 2 行」反推每分钟该占多少 dp，
            // 保证再短的课也能把文字装下，不会把 XD415 这类教室号截掉
            val scale = remember(week) { autoScale(week.lessons) }
            val scroll = rememberScrollState()
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                // 内容不足一屏时撑满可视区，避免底部留出一大片空白
                val contentHeight = scale.dp * layout.effectiveMinutes
                val bodyHeight = maxOf(contentHeight, maxHeight)
                Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
                    Row(Modifier.fillMaxWidth().height(bodyHeight)) {
                        TimeColumn(
                            bounds = bounds,
                            layout = layout,
                            height = bodyHeight,
                            lessons = week.lessons,
                        )
                        week.days.forEach { day ->
                            val isToday = day.date == today
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(
                                        if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.05f)
                                        else Color.Transparent,
                                    )
                                    .padding(horizontal = 3.dp),
                            ) {
                                DayGridBody(
                                    bounds = bounds,
                                    layout = layout,
                                    lessons = week.lessonsOn(day.date),
                                    onLessonClick = { detail = it },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private val TIME_COLUMN_WIDTH = 64.dp

@Composable
private fun DayHeader(
    day: com.luolit.app.data.WeekDay,
    isToday: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            weekdayLabel(day.weekday - 1),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
            color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            LocalDate.parse(day.date).mdLabel(),
            style = MaterialTheme.typography.labelSmall,
            color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DayGridBody(
    bounds: DayBounds,
    layout: TimelineLayout,
    lessons: List<Lesson>,
    onLessonClick: (Lesson) -> Unit,
) {
    BoxWithAfternoonLine(bounds, layout) {
        lessons.forEach { lesson ->
            val (top, bottom) = layout.rangeOf(
                lesson.startMinute.coerceIn(bounds.startMinute, bounds.endMinute),
                lesson.endMinute.coerceIn(bounds.startMinute, bounds.endMinute),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .placeFraction(topFraction = top, heightFraction = bottom - top)
                    .padding(1.dp),
            ) {
                GridLessonBlock(
                    lesson = lesson,
                    onClick = { onLessonClick(lesson) },
                )
            }
        }
    }
}

/**
 * 把子项按比例放到父容器里：topFraction 决定纵向起点，heightFraction 决定高度。
 *
 * 之前用 fillMaxHeight(fraction) + 平移，两者都会改尺寸，导致高度塌缩、互相重叠。
 * 这里一次性算出上下边界再布局，尺寸和位置就不会打架。
 */
private fun Modifier.placeFraction(topFraction: Float, heightFraction: Float): Modifier =
    this.layout { measurable, constraints ->
        val width = constraints.maxWidth
        val parentHeight = constraints.maxHeight
        val top = (parentHeight * topFraction).toInt()
        val maxHeight = (parentHeight * heightFraction).toInt().coerceAtLeast(0)
        // 卡片高度 = 内容高度（上限是时间槽高度）。
        // 之前强制撑满时间槽，短内容就在卡片里留下一大片空白；
        // 现在收窄到贴合文字，同时因为地点固定两行、时间槽按 autoScale 算过，
        // 同时长课程的卡片高度依然一致。
        val placeable = measurable.measure(
            constraints.copy(
                minWidth = width,
                maxWidth = width,
                minHeight = 0,
                maxHeight = maxHeight,
            ),
        )
        layout(width, placeable.height) {
            placeable.place(0, top)
        }
    }

/** 只按比例摆放、不改尺寸（用于分隔线和刻度文字）。 */
private fun Modifier.alignTopFraction(fraction: Float): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        placeable.place(0, (constraints.maxHeight * fraction).toInt())
    }
}

@Composable
private fun BoxWithAfternoonLine(
    bounds: DayBounds,
    layout: TimelineLayout,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        // 上午 / 下午分界（只有确实落在这段范围内才画）
        val afternoon = AFTERNOON_START_TIME
        if (afternoon > bounds.startMinute && afternoon < bounds.endMinute) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .alignTopFraction(layout.fractionOf(afternoon))
                    .background(LocalExtraColors.current.hairline),
            )
        }
        content()
    }
}

private const val AFTERNOON_START_TIME = 14 * 60

@Composable
private fun GridLessonBlock(lesson: Lesson, onClick: () -> Unit) {
    val color = courseColor(lesson.course)
    val now = isOngoing(lesson)
    Column(
        Modifier
            .fillMaxWidth()
            // 高度贴合内容：课程名 1 行 + 地点 2 行，不留多余空白。
            // 时间槽只作为上限（见 placeFraction），不会把卡片拉高。
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.13f))
            .border(
                width = if (now) 1.5.dp else 1.dp,
                color = color.copy(alpha = if (now) 0.7f else 0.26f),
                shape = RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 3.dp),
    ) {
        // 课程名固定一行，超出截断
        Text(
            lesson.course,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // 地点按「校区 / 教室」两行渲染，行数恒定，所有卡片高度一致。
        // 拆分规则见 placePartsOf：空格 → 校区后缀词 → 整串兜底，不会丢信息。
        val parts = placePartsOf(lesson.place)
        parts.lines.forEach { line ->
            Text(
                line,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 点击课程卡后的详情弹窗：放大显示全部信息。 */
@Composable
private fun LessonDetailDialog(lesson: Lesson, onDismiss: () -> Unit) {
    val color = courseColor(lesson.course)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(cardBackground())
                .border(1.dp, color.copy(alpha = 0.3f), RoundedCornerShape(22.dp))
                .padding(22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(color),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    LocalDate.parse(lesson.date).mdLabel() + " " + weekdayLabel(lesson.weekday - 1),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                if (isOngoing(lesson)) Pill("正在上课", color)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                lesson.course,
                style = MaterialTheme.typography.headlineSmall,
                color = color,
            )
            Spacer(Modifier.height(16.dp))
            DetailLine("时间", "${lesson.startTime} – ${lesson.endTime}")
            DetailLine("节次", lesson.sectionLabel)
            if (lesson.teacher.isNotBlank()) DetailLine("教师", lesson.teacher)
            DetailLine("地点", lesson.place.ifBlank { "地点待定" })
            if (lesson.weekNumber > 0) DetailLine("教学周", "第 ${lesson.weekNumber} 周")
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * 左侧时间轴：每节课标注「开始时间（上）」与「结束时间（下）」两行。
 *
 * 关键：两行都锚定在**课程卡顶部**，因为卡片已经收窄成内容高度、不再撑满时间槽，
 * 结束时间若按时间槽底部定位就会悬在卡片下方的空白里，看着完全错位。
 *
 * 所以这里对每节课生成一个「时间块」：
 *   第 1 行 = 开始时间（与卡片标题同高）
 *   第 2 行 = 结束时间（紧贴其下）
 * 块与块之间按最小行距做碰撞消解，重叠时向下推，推过头才丢弃。
 */
@Composable
private fun TimeColumn(bounds: DayBounds, layout: TimelineLayout, height: Dp, lessons: List<Lesson>) {
    val density = LocalDensity.current
    val totalPx = with(density) { height.toPx() }
    val blockGapPx = with(density) { 26.dp.toPx() }  // 一个时间块（两行）的高度
    val minSpacingPx = with(density) { 8.dp.toPx() } // 块与块之间的最小间隔

    val blocks = remember(lessons, layout, totalPx) {
        // 同一开始时间在一周里会出现多次（不同天的同一节课），按分钟去重
        val starts = lessons.groupBy { it.startMinute }
            .toSortedMap()
            .map { (minute, list) ->
                val first = list.minByOrNull { it.endMinute }!!
                Triple(minute, first.startTime, first.endTime)
            }

        val placed = ArrayList<Triple<Float, String, String>>()
        var lastBottom = -Float.MAX_VALUE
        starts.forEach { (minute, startLabel, endLabel) ->
            val y = layout.fractionOf(minute) * totalPx
            // 让时间块的首行与课程卡首行对齐
            val top = maxOf(y, lastBottom + minSpacingPx)
            if (top + blockGapPx > totalPx) return@forEach
            placed.add(Triple(top, startLabel, endLabel))
            lastBottom = top + blockGapPx
        }
        placed
    }

    Box(Modifier.width(TIME_COLUMN_WIDTH).height(height)) {
        blocks.forEach { (topPx, startLabel, endLabel) ->
            Column(
                modifier = Modifier
                    .offset(y = with(density) { topPx.toDp() })
                    .padding(start = 8.dp, end = 4.dp),
            ) {
                Text(
                    startLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    endLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalExtraColors.current.muted.copy(alpha = 0.62f),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** 折叠空档的分隔标记：一条虚线 + 「···」，提示这里省略了一段时间。 */
@Composable
private fun CollapsedGapMarker(height: Dp) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(LocalExtraColors.current.hairline.copy(alpha = 0.5f)),
        )
        Text(
            "···",
            style = MaterialTheme.typography.labelSmall,
            color = LocalExtraColors.current.muted.copy(alpha = 0.5f),
        )
    }
}
