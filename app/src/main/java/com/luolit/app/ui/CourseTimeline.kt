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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.data.Lesson

/**
 * 课程状态卡：仿高德地图地铁线路图的纵向时间轴。
 *
 * 折叠时一行结论；展开后每节课是一张独立小卡，课与课之间的空档标 FREE，
 * 当前时刻用一枚明显更大的圆环定位。
 */

private sealed interface Row {
    data class Lesson(val entry: TimelineEntry) : Row
    data class Free(val from: Int, val to: Int) : Row

    /** 当前时刻。[free] 为真表示此刻正处于课间空档，FREE 就横排在这一行右侧。 */
    data class Now(val free: Boolean = false) : Row
}

/** 课间空档超过这个分钟数才值得画 FREE。 */
private const val FREE_GAP_MINUTES = 25

@Composable
fun CourseTimelineCard(
    lessons: List<Lesson>,
    now: Int,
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
            Box(
                Modifier
                    .size(9.dp)
                    .background(accent.copy(alpha = if (hasOngoing) 1f else 0.55f), CircleShape),
            )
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
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "收起" else "展开",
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
                val rows = buildRows(entries, now)
                rows.forEachIndexed { i, row ->
                    TimelineRowView(
                        row = row,
                        now = now,
                        first = i == 0,
                        last = i == rows.lastIndex,
                    )
                }
            }
        }
    }
}

/**
 * 按时间顺序铺开：课程之间插入 FREE 空档，并把「现在」放到正确位置。
 *
 * 注意：当「现在」正好落在某个空档里时，空档只用「现在」那一行 + 右侧 FREE 表示，
 * 不再重复插入一条独立的 FREE 行——之前两条都插，导致出现两个 FREE。
 */
private fun buildRows(entries: List<TimelineEntry>, now: Int): List<Row> {
    if (entries.isEmpty()) return emptyList()
    val rows = ArrayList<Row>()
    var nowPlaced = false

    entries.forEachIndexed { index, entry ->
        val prev = entries.getOrNull(index - 1)
        var nowIsFree = false

        if (prev != null) {
            val gapStart = prev.lesson.endMinute
            val gapEnd = entry.lesson.startMinute
            val gap = gapEnd - gapStart
            val inGap = now >= gapStart && now < gapEnd

            if (inGap) nowIsFree = true

            if (gap >= FREE_GAP_MINUTES) {
                if (!nowPlaced && inGap) {
                    // 现在就在这段空档里：用这一行同时表达「现在」和「FREE」
                    rows.add(Row.Now(free = true))
                    nowPlaced = true
                } else {
                    rows.add(Row.Free(gapStart, gapEnd))
                }
            }
        }

        if (!nowPlaced && now < entry.lesson.startMinute) {
            rows.add(Row.Now(free = nowIsFree))
            nowPlaced = true
        }

        rows.add(Row.Lesson(entry))
    }

    if (!nowPlaced) rows.add(Row.Now())
    return rows
}

@Composable
private fun TimelineRowView(row: Row, now: Int, first: Boolean, last: Boolean) {
    val hairline = LocalExtraColors.current.hairline
    val primary = MaterialTheme.colorScheme.primary
    val surface = cardBackground()
    // courseColor 是 @Composable，必须在进入 Canvas 绘制作用域之前取好
    val lessonAccent = if (row is Row.Lesson) courseColor(row.entry.lesson.course) else null

    /**
     * 三列共用同一条基准线。
     *
     * 右侧课程卡有 8dp 纵向内边距，标题首行（bodyMedium，行高约 23dp）的
     * 垂直中线在卡片顶部下方 8 + 11.5 ≈ 19.5dp 处；
     * 左侧时间首行（titleSmall，行高约 21dp）中线约在 10.5dp。
     * 取两者折中的锚点，让圆点同时压在时间与课程名的视觉中线上。
     */
    val anchorCenter = 16.dp

    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        // 左：时间（顶部对齐到和卡片标题同一行）
        Column(modifier = Modifier.width(58.dp).padding(top = 10.dp)) {
            when (row) {
                is Row.Lesson -> {
                    val entry = row.entry
                    val done = entry.phase == LessonPhase.Done
                    Text(
                        entry.lesson.startTime,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (done) LocalExtraColors.current.muted else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        entry.lesson.endTime,
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalExtraColors.current.muted.copy(alpha = 0.7f),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                is Row.Free -> Spacer(Modifier.height(1.dp))
                is Row.Now -> Text(
                    clockLabel(now),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = primary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // 中：线路
        Canvas(modifier = Modifier.width(26.dp).fillMaxHeight()) {
            val cx = size.width / 2f
            // 圆点锚定在首行文字的中线上，与左侧时间、右侧卡片标题同高。
            // 之前固定在行顶 10dp，卡片换行时就会看着对不上。
            val cy = anchorCenter.toPx()
            val stroke = 3.dp.toPx()

            fun lineTop(color: androidx.compose.ui.graphics.Color) {
                if (!first) drawLine(color, Offset(cx, 0f), Offset(cx, cy), stroke)
            }
            fun lineBottom(color: androidx.compose.ui.graphics.Color) {
                if (!last) drawLine(color, Offset(cx, cy), Offset(cx, size.height), stroke)
            }

            when (row) {
                is Row.Lesson -> {
                    val phase = row.entry.phase
                    val accent = lessonAccent!!
                    val line = accent.copy(alpha = if (phase == LessonPhase.Done) 0.4f else 0.95f)
                    lineTop(line)
                    lineBottom(line)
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
                is Row.Free -> {
                    // 空档用虚线，视觉上「断开」
                    val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 7.dp.toPx()))
                    if (!first) drawLine(hairline, Offset(cx, 0f), Offset(cx, cy), stroke, pathEffect = dash)
                    if (!last) drawLine(hairline, Offset(cx, cy), Offset(cx, size.height), stroke, pathEffect = dash)
                    drawCircle(hairline, 3.5.dp.toPx(), Offset(cx, cy))
                }
                is Row.Now -> {
                    lineTop(primary.copy(alpha = 0.35f))
                    lineBottom(primary.copy(alpha = 0.35f))
                    // 当前时刻：明显更大的一枚圆环
                    drawCircle(primary.copy(alpha = 0.14f), 14.dp.toPx(), Offset(cx, cy))
                    drawCircle(surface, 8.dp.toPx(), Offset(cx, cy))
                    drawCircle(primary, 8.dp.toPx(), Offset(cx, cy), style = Stroke(3.dp.toPx()))
                    drawCircle(primary, 3.dp.toPx(), Offset(cx, cy))
                }
            }
        }

        Spacer(Modifier.width(8.dp))

        // 右：内容
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (last) 0.dp else 12.dp),
        ) {
            when (row) {
                is Row.Lesson -> LessonCard(row.entry, now)
                is Row.Free -> Text(
                    "FREE",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = LocalExtraColors.current.muted.copy(alpha = 0.7f),
                    letterSpacing = androidx.compose.ui.unit.TextUnit.Unspecified,
                )
                is Row.Now -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "现在",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = primary,
                    )
                    if (row.free) {
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "FREE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = LocalExtraColors.current.muted.copy(alpha = 0.75f),
                        )
                    }
                }
            }
        }
    }
}

/** 每节课一张小卡：课程名、节次、教室收在一起，成为一个整体。 */
@Composable
private fun LessonCard(entry: TimelineEntry, now: Int) {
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
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = if (ongoing) 0.14f else 0.06f))
            .border(
                width = if (ongoing) 1.5.dp else 1.dp,
                color = color.copy(alpha = if (ongoing) 0.55f else 0.18f),
                shape = RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 11.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                lesson.course,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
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
        Spacer(Modifier.height(3.dp))
        Text(
            buildString {
                append(lesson.sectionLabel)
                if (lesson.place.isNotBlank()) append(" · ").append(lesson.place)
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
