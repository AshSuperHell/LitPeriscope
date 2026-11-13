package com.luolit.app.ui

import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors
import com.luolit.app.ui.theme.cardBackground
import com.luolit.app.ui.theme.courseColor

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.data.Lesson
import java.time.LocalDate

/**
 * 课程状态卡。
 *
 * 折叠态回答「我现在该干什么」：一行结论（在上什么 / 下一节是什么）+ 一个徽标
 * （还剩多久 / 还有多久开始）；空闲时换成彩色 FREE 与「下次什么时候有课」。
 *
 * 展开态是一张当天的行程表：
 *  - 有课时按时间列出今天的全部课程，**正在上的那节课就是「现在」**，
 *    在它的卡片里直接写「现在 10:35 · 还剩 65 分」，不再额外插一行把这些信息说反；
 *  - 课间与课前用一行虚线标记「现在 · FREE」，位置就在下一节课之前；
 *  - 空闲时展开看的是「下次上课」那天的课表，行式与今天这一支完全一致。
 *
 * 两支分支共用 [ScheduleRow]，所以文案位置、时间列宽、卡片圆角、状态胶囊都不会
 * 各写一份——以前它们是两套独立实现，改一处就漏一处。
 */

/** 时间列宽度：两支分支共用，保证展开后左右对齐一致。 */
private val TIME_COLUMN = 56.dp

/** 线路列宽度。 */
private val RAIL_COLUMN = 22.dp

private sealed interface Row {
    data class Lesson(val entry: TimelineEntry) : Row

    /** 此刻：只在空闲（课间 / 课前）出现，上课中由那节课自身承载。 */
    data class Now(val atMinute: Int, val free: Boolean) : Row
}

@Composable
fun CourseTimelineCard(
    lessons: List<Lesson>,
    now: Int,
    /** 下次上课；null = 本学期课表里没有更晚的课。 */
    nextDay: NextClassDay?,
    today: LocalDate = LocalDate.now(),
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val headline = headlineOf(lessons, now)
    val entries = remember(lessons, now) { timelineOf(lessons, now) }
    val hasOngoing = entries.any { it.phase == LessonPhase.Ongoing }
    // tone 1 = 今天的课已上完，2 = 今天没有课。两种都是「此刻彻底空闲」。
    val free = headline.tone != 0
    val canExpand = !free || nextDay != null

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
                .clip(Dim.innerShape)
                .hapticClickable(enabled = canExpand) { expanded = !expanded }
                .padding(vertical = Dim.hair),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (free) {
                // FREE 用四个主题色字母拼成，比一枚灰点更像「状态」本身
                FreeWordmark()
                Spacer(Modifier.width(Dim.gap))
            } else {
                Box(
                    Modifier
                        .size(9.dp)
                        .background(accent.copy(alpha = if (hasOngoing) 1f else 0.55f), CircleShape),
                )
                Spacer(Modifier.width(Dim.md))
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        headline.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    // 徽标跟标题同一行：结论不再拼在第二行末尾（会被省略号吃掉），
                    // 同时也把第二行的整行宽度让给时间与地点
                    if (headline.badge.isNotBlank()) {
                        Spacer(Modifier.width(Dim.md))
                        Box(
                            modifier = Modifier
                                .clip(Dim.pillShape)
                                .background(accent.copy(alpha = if (hasOngoing) 0.16f else 0.10f))
                                .padding(horizontal = Dim.md, vertical = Dim.hair),
                        ) {
                            Text(
                                headline.badge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = accent,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(Dim.hair))
                Text(
                    if (free) nextHint(nextDay, today) else headline.detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (canExpand) {
                Spacer(Modifier.width(Dim.sm))
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "收起" else "展开",
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        AnimatedVisibility(
            visible = expanded && canExpand,
            enter = expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ) + fadeIn(),
            exit = shrinkVertically(
                animationSpec = spring(stiffness = Spring.StiffnessMedium),
            ) + fadeOut(),
        ) {
            if (free) {
                // 下拉看的是「下次什么时候上课」，不是今天已经结束的流水账
                NextDayPanel(nextDay, today)
            } else {
                TodayPanel(entries = entries, now = now)
            }
        }
    }
}

/**
 * 折叠态第二行：下次什么时候、上什么。
 *
 * 课名紧跟时间，不放在最后：这一行在窄屏上会被省略号截断，把课名排在
 * 「等 N 节」这类可有可无的尾巴前面，截掉的才是尾巴而不是课名。
 */
internal fun nextHint(nextDay: NextClassDay?, today: LocalDate): String {
    if (nextDay == null) return "本学期没有更晚的课了"
    val lesson = nextDay.first
    val more = if (nextDay.lessons.size > 1) " 等 ${nextDay.lessons.size} 节" else ""
    return "${nextDayLabel(nextDay.date, today)} ${lesson.startTime} · ${lesson.course}$more"
}

/**
 * 彩色 FREE 字标。
 *
 * 用课程色相环的前四个色给字母上色：不需要渐变 API，任何主题下都自动协调，
 * 也不会像纯色徽章那样在浅色主题里糊成一片。
 */
@Composable
private fun FreeWordmark(modifier: Modifier = Modifier) {
    val colors = LocalExtraColors.current.palette
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        "FREE".forEachIndexed { i, letter ->
            Text(
                letter.toString(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = colors[i % colors.size],
            )
        }
    }
}

/* ------------------------------------------------------------------ */
/* 展开分区头                                                          */
/* ------------------------------------------------------------------ */

/**
 * 展开区顶部：一句话说明「这是哪一天 / 现在几点了」，右侧是当日进度。
 *
 * 进度用一条 3dp 的细线而不是百分比数字：这一支里已经有一个徽标在讲时间，
 * 再放一个大数字会和左边的「今天」抢注意力。
 */
@Composable
private fun PanelHeader(
    title: String,
    meta: String,
    progress: Float? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(Dim.md))
            Text(
                meta,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (progress != null) {
            Spacer(Modifier.height(Dim.md))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(Dim.pillShape)
                    .background(LocalExtraColors.current.hairline),
            ) {
                if (progress > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)),
                    )
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/* 今天：时间轴                                                        */
/* ------------------------------------------------------------------ */

@Composable
private fun TodayPanel(entries: List<TimelineEntry>, now: Int) {
    val rows = remember(entries, now) { buildRows(entries, now) }

    Column(Modifier.padding(top = Dim.gap)) {
        // 「今天 X 节 · 已完成 Y」和横向进度条已删：时间轴本身就是进度，
        // 「已结束」徽标和「现在」行把状态说清楚了，头部再统计一遍是重复信息。
        Spacer(Modifier.height(Dim.hair))
        rows.forEachIndexed { i, row ->
            when (row) {
                is Row.Lesson -> {
                    val entry = row.entry
                    val lesson = entry.lesson
                    val color = courseColor(lesson.course)
                    val ongoing = entry.phase == LessonPhase.Ongoing
                    val doneRow = entry.phase == LessonPhase.Done
                    ScheduleRow(
                        startTime = lesson.startTime,
                        endTime = lesson.endTime,
                        rail = when (entry.phase) {
                            LessonPhase.Ongoing -> Rail.Now
                            LessonPhase.Done -> Rail.Past
                            LessonPhase.Upcoming -> Rail.Next
                        },
                        railColor = color,
                        railTop = i > 0,
                        railBottom = i < rows.lastIndex,
                        title = lesson.course,
                        titleColor = when {
                            ongoing -> color
                            doneRow -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        pill = when (entry.phase) {
                            LessonPhase.Ongoing -> "上课中"
                            LessonPhase.Done -> "已结束"
                            LessonPhase.Upcoming -> deltaLabel(lesson.startMinute, now)
                        },
                        pillColor = when (entry.phase) {
                            LessonPhase.Ongoing -> color
                            LessonPhase.Done -> LocalExtraColors.current.muted
                            else -> MaterialTheme.colorScheme.primary
                        },
                        sections = lesson.sectionLabel,
                        place = lesson.place,
                        // 上课中：这一行就是「现在」。剩余时间在标题行的徽标里，
                        // 这里只标出时刻，避免同一件事写两遍
                        footer = if (ongoing) "现在 ${clockLabel(now)}" else null,
                        highlight = ongoing,
                    )
                }
                is Row.Now -> NowRow(now = row.atMinute, free = row.free, first = i == 0)
            }
        }
    }
}

/**
 * 「现在」分隔行：一条虚线 + 小圆环。
 *
 * 之前这一行是整张卡里最重的元素（20sp 的时间 + 14dp 的大圆环），课间时看着像
 * 又一节课；现在压成一条分隔线，只负责标记位置。
 */
@Composable
private fun NowRow(now: Int, free: Boolean, first: Boolean) {
    val primary = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            clockLabel(now),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = primary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(TIME_COLUMN),
        )
        Canvas(Modifier.width(RAIL_COLUMN).fillMaxHeight()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
            drawLine(
                primary.copy(alpha = 0.45f),
                Offset(cx, if (first) cy else 0f),
                Offset(cx, size.height),
                strokeWidth = 1.6.dp.toPx(),
                pathEffect = dash,
            )
            drawCircle(primary.copy(alpha = 0.16f), 7.dp.toPx(), Offset(cx, cy))
            drawCircle(primary, 3.2.dp.toPx(), Offset(cx, cy), style = Stroke(2.dp.toPx()))
        }
        Spacer(Modifier.width(Dim.md))
        Row(
            modifier = Modifier.weight(1f).padding(vertical = Dim.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "现在",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = primary,
            )
            if (free) {
                Spacer(Modifier.width(Dim.sm))
                Text(
                    "· FREE",
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalExtraColors.current.muted,
                )
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/* 下次上课                                                            */
/* ------------------------------------------------------------------ */

@Composable
private fun NextDayPanel(day: NextClassDay?, today: LocalDate) {
    Column(Modifier.padding(top = Dim.gap)) {
        PanelHeader(
            title = "下次上课",
            meta = if (day == null) {
                "本学期没有更晚的课"
            } else {
                "${nextDayLabel(day.date, today)} · 共 ${day.lessons.size} 节"
            },
        )
        Spacer(Modifier.height(Dim.gap))
        if (day == null) {
            Text(
                "本学期的课表里没有更晚的课了，等下学期开学吧",
                style = MaterialTheme.typography.labelSmall,
                color = LocalExtraColors.current.muted,
            )
            return@Column
        }
        // 最多铺 5 节：再多的日子塞进一张卡片会把概览页撑得很长，
        // 剩下的交给「课表」页去看。
        val shown = day.lessons.take(5)
        shown.forEachIndexed { i, lesson ->
            val color = courseColor(lesson.course)
            val primary = i == 0
            ScheduleRow(
                startTime = lesson.startTime,
                endTime = lesson.endTime,
                rail = Rail.Next,
                railColor = color,
                railTop = i > 0,
                railBottom = i < shown.lastIndex,
                title = lesson.course,
                titleColor = if (primary) color else MaterialTheme.colorScheme.onSurface,
                pill = null,
                pillColor = color,
                sections = lesson.sectionLabel,
                place = lesson.place,
                highlight = primary,
            )
        }
        if (day.lessons.size > 5) {
            Text(
                "…还有 ${day.lessons.size - 5} 节，去课表看",
                style = MaterialTheme.typography.labelSmall,
                color = LocalExtraColors.current.muted,
                modifier = Modifier.padding(top = Dim.md),
            )
        }
    }
}

/* ------------------------------------------------------------------ */
/* 行                                                                  */
/* ------------------------------------------------------------------ */

/** 线路上的圆点样式：已过去 / 此刻 / 还没到。 */
private enum class Rail { Past, Now, Next }

/**
 * 行程表的一行：时间列 + 线路 + 课程卡。
 *
 * 今天与下次上课两支共用这里，所以两处的行高、圆角、状态胶囊、meta 行位置天然一致。
 */
@Composable
private fun ScheduleRow(
    startTime: String,
    endTime: String,
    rail: Rail,
    railColor: Color,
    railTop: Boolean,
    railBottom: Boolean,
    title: String,
    titleColor: Color,
    pill: String?,
    pillColor: Color,
    /** 节次，如「03-04 节」。单独一行。 */
    sections: String,
    /** 教室位置，如「开元校区 XD415」。单独一行，空则不渲染。 */
    place: String,
    highlight: Boolean = false,
    footer: String? = null,
) {
    val surface = cardBackground()
    val muted = LocalExtraColors.current.muted
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.width(TIME_COLUMN).padding(top = Dim.controlPadV)) {
            Text(
                startTime,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                // 还没到的课时间压淡；被高亮的那一行（上课中 / 下次首节）照常提亮
                color = if (rail == Rail.Next && !highlight) muted else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                endTime,
                style = MaterialTheme.typography.labelSmall,
                color = muted.copy(alpha = 0.7f),
                maxLines = 1,
                softWrap = false,
            )
        }

        // 线路：圆点锚定在卡片标题的中线上（卡片内边距 9dp + 首行半高约 10dp）
        Canvas(Modifier.width(RAIL_COLUMN).fillMaxHeight()) {
            val cx = size.width / 2f
            val cy = 19.dp.toPx()
            val line = railColor.copy(alpha = if (rail == Rail.Past) 0.45f else 0.9f)
            if (railTop) drawLine(line, Offset(cx, 0f), Offset(cx, cy), 3.dp.toPx())
            if (railBottom) drawLine(line, Offset(cx, cy), Offset(cx, size.height), 3.dp.toPx())
            when (rail) {
                // 上课中：明显更大的圆环，标出「此刻就在这一节」
                Rail.Now -> {
                    drawCircle(railColor.copy(alpha = 0.18f), 9.dp.toPx(), Offset(cx, cy))
                    drawCircle(railColor, 5.dp.toPx(), Offset(cx, cy))
                    drawCircle(surface, 2.dp.toPx(), Offset(cx, cy))
                }
                Rail.Past -> {
                    drawCircle(line, 4.dp.toPx(), Offset(cx, cy))
                    drawCircle(surface.copy(alpha = 0.85f), 1.6.dp.toPx(), Offset(cx, cy))
                }
                Rail.Next -> {
                    drawCircle(surface, 5.dp.toPx(), Offset(cx, cy))
                    drawCircle(railColor.copy(alpha = 0.55f), 5.dp.toPx(), Offset(cx, cy), style = Stroke(2.dp.toPx()))
                }
            }
        }

        Spacer(Modifier.width(Dim.md))

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = Dim.md)
                .clip(Dim.innerShape)
                .background(railColor.copy(alpha = if (highlight) 0.13f else 0.05f))
                .border(
                    width = if (highlight) 1.5.dp else 1.dp,
                    color = railColor.copy(alpha = if (highlight) 0.5f else 0.16f),
                    shape = Dim.innerShape,
                )
                .padding(horizontal = Dim.controlPadH, vertical = Dim.controlPadV),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor,
                    // 课程名只占一行，长了自动截断 —— 两行会把时间轴撑得参差不齐
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!pill.isNullOrBlank()) {
                    Spacer(Modifier.width(Dim.md))
                    Box(
                        modifier = Modifier
                            .clip(Dim.pillShape)
                            .background(pillColor.copy(alpha = 0.13f))
                            .padding(horizontal = Dim.md, vertical = Dim.hair),
                    ) {
                        Text(pill, style = MaterialTheme.typography.labelSmall, color = pillColor, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(Dim.hair))
            // 节次一行
            Text(
                sections,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // 教室一行（没排教室的课不渲染空行）
            if (place.isNotBlank()) {
                Spacer(Modifier.height(Dim.hair))
                Text(
                    place,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (footer != null) {
                Spacer(Modifier.height(Dim.xs))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(5.dp).background(railColor, CircleShape))
                    Spacer(Modifier.width(Dim.xs))
                    Text(
                        footer,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = railColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * 把当天课程铺成时间轴，并在正确位置插入「现在」。
 *
 * 具体规则见 [todayAxis]，这里只做节点 → 行模型的映射。
 */
private fun buildRows(entries: List<TimelineEntry>, now: Int): List<Row> {
    val lessons = entries.map { it.lesson }
    return todayAxis(lessons, now).map { node ->
        when (node) {
            is AxisNode.LessonNode -> Row.Lesson(node.entry)
            is AxisNode.NowNode -> Row.Now(node.atMinute, node.free)
        }
    }
}
