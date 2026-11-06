package com.luolit.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.data.Lesson

/**
 * 课程状态卡：仿高德地图地铁线路图的纵向时间轴。
 *
 * 默认折叠，只留一行结论（正在上课 / 下一节 / 今天没课）；
 * 点开后是一条「线路」：每节课画成站点，已上过的线用实色，未到的用浅色，
 * 「现在」插一枚空心圆环定位。
 */

private enum class RowKind { Lesson, Now, End }

private data class TimelineRow(
    val kind: RowKind,
    val entry: TimelineEntry? = null,
    val first: Boolean = false,
    val last: Boolean = false,
)

@Composable
fun CourseTimelineCard(
    lessons: List<Lesson>,
    now: Int,
    onOpenWeek: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val headline = headlineOf(lessons, now)
    val entries = timelineOf(lessons, now)
    val hasOngoing = entries.any { it.phase == LessonPhase.Ongoing }

    val accent = when {
        headline.tone != 0 -> LocalExtraColors.current.muted
        else -> entries.firstOrNull { it.phase != LessonPhase.Done }
            ?.let { courseColor(it.lesson.course) }
            ?: MaterialTheme.colorScheme.primary
    }

    Card(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = lessons.isNotEmpty()) { expanded = !expanded }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasOngoing) Box(Modifier.size(9.dp).background(accent, CircleShape))
            else Box(Modifier.size(9.dp).background(accent.copy(alpha = 0.55f), CircleShape))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    headline.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    headline.detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (lessons.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "${entries.count { it.phase == LessonPhase.Done }}/${lessons.size} 节",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "收起课程时间轴" else "展开课程时间轴",
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        AnimatedVisibility(
            visible = expanded && lessons.isNotEmpty(),
            enter = expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ) + fadeIn(),
            exit = shrinkVertically(
                animationSpec = spring(stiffness = Spring.StiffnessMedium),
            ) + fadeOut(),
        ) {
            Column(Modifier.padding(top = 14.dp)) {
                val rows = buildRows(entries, hasOngoing)
                rows.forEach { row -> TimelineRowView(row, now) }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val done = entries.count { it.phase == LessonPhase.Done }
                    Text(
                        if (done == lessons.size) "今天的课已全部结束" else "共 ${lessons.size} 节课 · 已上 $done 节",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "完整课表 ›",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenWeek)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

/**
 * 把课程列表展开成「站点行」：
 * 有正在上的课 → 直接在课程间定位；否则在最后一节已结束的课后面插入「现在」。
 */
private fun buildRows(entries: List<TimelineEntry>, hasOngoing: Boolean): List<TimelineRow> {
    if (entries.isEmpty()) return emptyList()
    val rows = ArrayList<TimelineRow>()
    val markerAfter = if (hasOngoing) -2 else entries.indexOfLast { it.phase == LessonPhase.Done }
    if (markerAfter == -1) rows.add(TimelineRow(RowKind.Now))
    entries.forEachIndexed { i, entry ->
        rows.add(TimelineRow(RowKind.Lesson, entry))
        if (i == markerAfter) rows.add(TimelineRow(RowKind.Now))
    }
    val total = rows.size
    return rows.mapIndexed { i, row -> row.copy(first = i == 0, last = i == total - 1) }
}

@Composable
private fun TimelineRowView(row: TimelineRow, now: Int) {
    val accent = row.entry?.let { courseColor(it.lesson.course) }
        ?: MaterialTheme.colorScheme.primary
    val muted = LocalExtraColors.current.muted
    val hairline = LocalExtraColors.current.hairline
    val surface = cardBackground()
    val primary = MaterialTheme.colorScheme.primary

    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(modifier = Modifier.width(62.dp).padding(top = 1.dp)) {
            when (row.kind) {
                RowKind.Lesson -> {
                    val entry = row.entry!!
                    Text(
                        entry.lesson.startTime,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (entry.phase == LessonPhase.Done) muted else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        entry.lesson.endTime,
                        style = MaterialTheme.typography.labelSmall,
                        color = muted.copy(alpha = 0.75f),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                RowKind.Now -> Text(
                    clockLabel(now),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = primary,
                    maxLines = 1,
                    softWrap = false,
                )
                RowKind.End -> Spacer(Modifier.height(1.dp))
            }
        }

        Canvas(modifier = Modifier.width(24.dp).fillMaxHeight()) {
            val cx = size.width / 2f
            val cy = 11.dp.toPx()
            val stroke = 3.dp.toPx()
            when (row.kind) {
                RowKind.Lesson -> {
                    val phase = row.entry!!.phase
                    val line = accent.copy(alpha = if (phase == LessonPhase.Done) 0.4f else 0.95f)
                    if (!row.first) drawLine(line, Offset(cx, 0f), Offset(cx, cy), stroke)
                    if (!row.last) drawLine(line, Offset(cx, cy), Offset(cx, size.height), stroke)
                    when (phase) {
                        LessonPhase.Ongoing -> {
                            drawCircle(accent.copy(alpha = 0.18f), 11.dp.toPx(), Offset(cx, cy))
                            drawCircle(accent, 6.dp.toPx(), Offset(cx, cy))
                            drawCircle(surface, 2.2f.dp.toPx(), Offset(cx, cy))
                        }
                        LessonPhase.Done -> {
                            drawCircle(line, 5.dp.toPx(), Offset(cx, cy))
                            drawCircle(surface.copy(alpha = 0.85f), 1.8f.dp.toPx(), Offset(cx, cy))
                        }
                        LessonPhase.Upcoming -> {
                            drawCircle(surface, 5.5.dp.toPx(), Offset(cx, cy))
                            drawCircle(
                                accent.copy(alpha = 0.5f),
                                5.5.dp.toPx(),
                                Offset(cx, cy),
                                style = Stroke(2.dp.toPx()),
                            )
                        }
                    }
                }
                RowKind.Now -> {
                    drawLine(hairline, Offset(cx, 0f), Offset(cx, cy), stroke)
                    drawLine(hairline, Offset(cx, cy), Offset(cx, size.height), stroke)
                    drawCircle(primary.copy(alpha = 0.16f), 9.dp.toPx(), Offset(cx, cy))
                    drawCircle(surface, 6.dp.toPx(), Offset(cx, cy))
                    drawCircle(primary, 6.dp.toPx(), Offset(cx, cy), style = Stroke(2.4.dp.toPx()))
                }
                RowKind.End -> {
                    drawLine(hairline, Offset(cx, 0f), Offset(cx, cy), stroke)
                    drawCircle(hairline, 4.dp.toPx(), Offset(cx, cy))
                }
            }
        }

        Spacer(Modifier.width(6.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (row.last) 0.dp else 14.dp),
        ) {
            when (row.kind) {
                RowKind.Lesson -> LessonStop(row.entry!!, now)
                RowKind.Now -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "现在",
                        style = MaterialTheme.typography.labelMedium,
                        color = primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        " · 时间轴上的位置",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                RowKind.End -> Unit
            }
        }
    }
}

@Composable
private fun LessonStop(entry: TimelineEntry, now: Int) {
    val lesson = entry.lesson
    val color = courseColor(lesson.course)
    val ongoing = entry.phase == LessonPhase.Ongoing
    val done = entry.phase == LessonPhase.Done
    val titleColor = when {
        ongoing -> color
        done -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurface
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (ongoing) {
                    Modifier
                        .background(color.copy(alpha = 0.09f))
                        .border(1.dp, color.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                } else {
                    Modifier
                },
            )
            .padding(horizontal = if (ongoing) 10.dp else 0.dp, vertical = if (ongoing) 8.dp else 0.dp),
    ) {
        Text(
            lesson.course,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = titleColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildString {
                    append(lesson.sectionLabel)
                    if (lesson.place.isNotBlank()) append(" · ").append(lesson.place)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
            val pillText = when (entry.phase) {
                LessonPhase.Ongoing -> "上课中"
                LessonPhase.Done -> "已结束"
                LessonPhase.Upcoming -> deltaLabel(lesson.startMinute, now)
            }
            val pillColor = when (entry.phase) {
                LessonPhase.Ongoing -> color
                LessonPhase.Done -> LocalExtraColors.current.muted
                else -> MaterialTheme.colorScheme.primary
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(pillColor.copy(alpha = if (done) 0.07f else 0.13f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(pillText, style = MaterialTheme.typography.labelSmall, color = pillColor)
            }
        }
    }
}
