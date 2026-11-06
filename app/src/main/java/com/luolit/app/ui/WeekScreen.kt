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
        NavButton(enabled = index > 0, forward = false, onClick = onPrev)
        Spacer(Modifier.width(6.dp))
        NavButton(enabled = index < lastIndex, forward = true, onClick = onNext)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("第 ${week.no} 周", style = MaterialTheme.typography.headlineSmall)
                if (week.no == currentWeek) {
                    Spacer(Modifier.width(8.dp))
                    Pill("本周", MaterialTheme.colorScheme.primary)
                }
            }
            Text(
                "${LocalDate.parse(week.monday).mdLabel()} – ${LocalDate.parse(week.sunday).mdLabel()}" +
                    " · ${week.lessons.size} 次课 · ${week.lessons.map { it.course }.distinct().size} 门",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
        if (week.no != currentWeek) {
            TextButton(onClick = onNow) { Text("回到本周") }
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
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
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
        // 时间轴的竖线 + 圆点
        Column(
            modifier = Modifier.width(14.dp).heightIn(min = timelineMinHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val color = courseColor(lesson.course)
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Box(
                Modifier
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(color.copy(alpha = 0.22f)),
            )
        }
        Spacer(Modifier.width(10.dp))
        LessonBlock(lesson = lesson, modifier = Modifier.weight(1f))
    }
}

private val timelineMinHeight = 56.dp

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
            val scroll = rememberScrollState()
            Box(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll)) {
                Row(Modifier.fillMaxWidth().height(dpPerDay(layout))) {
                    TimeColumn(
                        bounds = bounds,
                        layout = layout,
                        height = dpPerDay(layout),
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

/**
 * 有效分钟 → dp 的换算比例。
 *
 * 折叠后的整条轴大约 10 小时量级，按每分钟 1.35dp 计算，一屏就能看到大部分课程，
 * 还剩余量给晚课滚动查看。
 */
private val DpPerEffectiveMinute = 1.35.dp

private fun dpPerDay(layout: TimelineLayout): Dp =
    DpPerEffectiveMinute * layout.effectiveMinutes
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
    BoxWithAfternoonLine(bounds, layout) {        lessons.forEach { lesson ->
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
                // 把实际拿到的高度告诉课程块，让它自己决定要不要显示地点
                val density = LocalDensity.current
                var cellHeight by remember { mutableStateOf(0.dp) }
                Box(
                    Modifier
                        .fillMaxSize()
                        .onSizeChanged { cellHeight = with(density) { it.height.toDp() } },
                ) {
                    GridLessonBlock(
                        lesson = lesson,
                        availableHeight = cellHeight,
                        onClick = { onLessonClick(lesson) },
                    )
                }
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
        // 短课时（1 大节）也要放得下课程名 + 教师，给足最小高度
        val minHeight = (60 * density).toInt()
        val height = (parentHeight * heightFraction).toInt().coerceAtLeast(minHeight)
        val placeable = measurable.measure(
            constraints.copy(
                minWidth = width,
                maxWidth = width,
                minHeight = height,
                maxHeight = height,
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
private fun GridLessonBlock(lesson: Lesson, availableHeight: Dp, onClick: () -> Unit) {
    val color = courseColor(lesson.course)
    val now = isOngoing(lesson)
    Column(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.13f))
            .border(
                width = if (now) 1.5.dp else 1.dp,
                color = color.copy(alpha = if (now) 0.7f else 0.26f),
                shape = RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 3.dp),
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
        // 只显示上课位置；教师等信息点开卡片再看
        if (availableHeight >= 44.dp && lesson.place.isNotBlank()) {
            Text(
                lesson.place,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = if (availableHeight < 72.dp) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 空间够时补上结束时间，和左侧时间列对得上
        if (availableHeight >= 92.dp) {
            Text(
                "${lesson.startTime}–${lesson.endTime}",
                style = MaterialTheme.typography.labelSmall,
                color = LocalExtraColors.current.muted.copy(alpha = 0.7f),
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
 * 左侧时间刻度。
 *
 * 刻度由 [DayBounds.hourMarks] 生成，只画真正落在时间范围内的整点，
 * 所以早于 8 点、晚于 18 点的课也能正常显示和被看到。
 * 文字向上偏移半个行高，让它以刻线为中心，而不是把刻线压在文字顶边。
 */
/**
 * 左侧时间列：按当周课程的实际开始时间标注。
 *
 * 之前画整点刻度（8:00 / 9:00 / 10:00…），但课程是按真实分钟摆放的，
 * 整点刻度几乎不会和任何一节课的边界对齐，看起来就是整体错位。
 * 改成直接标每节课的开始时间，与该课程卡顶部严格对齐；结束时间画在卡片里。
 */
@Composable
private fun TimeColumn(bounds: DayBounds, layout: TimelineLayout, height: Dp, lessons: List<Lesson>) {
    Box(Modifier.width(TIME_COLUMN_WIDTH).height(height)) {
        val starts = lessons.map { it.startMinute to it.startTime }
            .distinctBy { it.first }
            .sortedBy { it.first }
        starts.forEach { (minute, label) ->
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .alignTopFraction(layout.fractionOf(minute))
                    .padding(start = 8.dp, end = 6.dp)
                    // 文字垂直居中到课程卡顶部那条线
                    .offset(y = (-7).dp),
            )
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
