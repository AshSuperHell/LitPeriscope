package com.luolit.app.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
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
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        header()
        if (week.lessons.isEmpty()) {
            EmptyWeekNotice(widthModifier)
            return@Column
        }
        Row(
            modifier = widthModifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(cardBackground())
                .border(1.dp, LocalExtraColors.current.hairline, RoundedCornerShape(16.dp)),
        ) {
            // 左侧时间刻度
            TimeColumn(week = week)
            // 7 天
            week.days.forEach { day ->
                val isToday = day.date == today
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.05f) else Color.Transparent),
                ) {
                    DayHeader(day = day, isToday = isToday)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 3.dp, vertical = 4.dp),
                    ) {
                        DayGridBody(lessons = week.lessonsOn(day.date))
                    }
                }
            }
        }
    }
}

@Composable
private fun DayHeader(day: com.luolit.app.data.WeekDay, isToday: Boolean) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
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

/** 课程按 08:00–18:10 的线性时间轴摆放。 */
private const val DAY_START_MINUTE = 8 * 60
private const val DAY_END_MINUTE = 18 * 60 + 10

@Composable
private fun DayGridBody(lessons: List<Lesson>) {
    val total = (DAY_END_MINUTE - DAY_START_MINUTE).toFloat()
    BoxWithAfternoonLine(total) {
        lessons.forEach { lesson ->
            val startFraction = ((lesson.startMinute - DAY_START_MINUTE) / total).coerceIn(0f, 1f)
            val endFraction = ((lesson.endMinute - DAY_START_MINUTE) / total).coerceIn(0f, 1f)
            Box(
                Modifier
                    .fillMaxWidth()
                    .placeFraction(topFraction = startFraction, heightFraction = endFraction - startFraction)
                    .padding(1.dp),
            ) {
                GridLessonBlock(lesson)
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
        // 至少给 28dp 的高度，避免短课时被压成一条线
        val minHeight = (28 * density).toInt()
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
    totalMinutes: Float,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        // 上午 / 下午分界
        val afternoonFraction = ((AFTERNOON_START_TIME - DAY_START_MINUTE) / totalMinutes).coerceIn(0f, 1f)
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .alignTopFraction(afternoonFraction)
                .background(LocalExtraColors.current.hairline),
        )
        content()
    }
}

private const val AFTERNOON_START_TIME = 14 * 60

@Composable
private fun GridLessonBlock(lesson: Lesson) {
    val color = courseColor(lesson.course)
    Column(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.13f))
            .border(1.dp, color.copy(alpha = 0.26f), RoundedCornerShape(6.dp))
            .padding(horizontal = 5.dp, vertical = 4.dp),
    ) {
        Text(
            lesson.course,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (lesson.teacher.isNotBlank()) {
            Text(
                lesson.teacher,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            lesson.place,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 左侧时间刻度。 */
@Composable
private fun TimeColumn(week: Week) {
    val marks = listOf(8 to "08:00", 10 to "10:00", 12 to "12:00", 14 to "14:00", 16 to "16:00", 18 to "18:00")
    Column(
        modifier = Modifier
            .width(56.dp)
            .fillMaxHeight()
            .padding(vertical = 4.dp),
    ) {
        Spacer(Modifier.height(52.dp)) // 与 DayHeader 对齐
        Box(Modifier.fillMaxWidth().weight(1f)) {
            marks.forEach { (hour, label) ->
                val fraction = ((hour * 60 - DAY_START_MINUTE).toFloat() / (DAY_END_MINUTE - DAY_START_MINUTE))
                    .coerceIn(0f, 1f)
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier
                        .alignTopFraction(fraction)
                        .padding(start = 8.dp),
                )
            }
        }
    }
}
