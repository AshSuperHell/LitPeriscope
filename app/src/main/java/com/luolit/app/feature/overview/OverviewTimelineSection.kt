package com.luolit.app.feature.overview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.component.LitStatusPill
import com.luolit.app.core.designsystem.component.emph
import com.luolit.app.core.designsystem.component.litCardPadding
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.theme.CoursePalette
import com.luolit.app.core.model.Lesson
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiColorScheme
import ui.feice.mochi.theme.MochiTheme

/**
 * 课程状态卡：折叠态回答「我现在该干什么」，展开态是行程表。
 *
 * 默认**折叠**。首屏最要紧的是一眼看到结论（在上什么 / 还剩多久），
 * 展开是「我想看细节」时才做的动作；默认展开会把后面几张卡全推到屏幕外。
 *
 * 展开两支：
 *  - 有课 / 下一节：今天的时间轴，**正在上的那节课就是「现在」**；
 *  - 空闲（课上完 / 今天没课）：**下次上课**那天的课表 —— 此刻用户关心的是下一次，
 *    不是今天的流水账。
 *
 * 两支共用 [TimelineAxis]：左侧按真实时间绘制且重叠色块真实相交；卡片按内容自然高度，
 * 重叠卡片横向并列。
 */
@Composable
internal fun TimelineCard(card: OverviewCardUi.Timeline) {
    val scheme = MochiTheme.colorScheme
    // 折叠态为空（tone != 0）就是 FREE：此时没有「当前这门课」的颜色
    val free = card.headline.tone != 0
    val canExpand = !free || card.nodes.isNotEmpty() || card.panelMeta.isNotBlank()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val accent = when {
        card.colorIndex < 0 -> scheme.onSurfaceVariant
        else -> CoursePalette.tint(card.colorIndex, scheme.isDark)
    }

    // 正在上课时整张卡带一点该课的颜色：首屏第一眼就能分清「现在有课」和「现在空闲」，
    // 不用先读标题。空闲 / 下一节保持白卡，颜色留给真正发生的事。
    MochiListCard(
        colors = if (card.hasOngoing) {
            MochiListDefaults.colors(
                container = accent.copy(alpha = if (scheme.isDark) 0.18f else 0.10f),
            )
        } else {
            MochiListDefaults.colors()
        },
    ) {
        Column(Modifier.litCardPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .then(if (canExpand) Modifier.tapToToggle { expanded = !expanded } else Modifier)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (free) {
                    FreeWordmark()
                    Spacer(Modifier.width(12.dp))
                } else {
                    // 进行中实心、下一节半透明：同一个点是「现在」，亮度和状态走
                    Box(
                        Modifier
                            .size(9.dp)
                            .background(accent.copy(alpha = if (card.hasOngoing) 1f else 0.55f), CircleShape),
                    )
                    Spacer(Modifier.width(10.dp))
                }

                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = card.headline.title,
                            style = emph(MochiTheme.textStyles.body, FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        // 徽标跟标题同一行：结论放在 detail 末尾会被省略号吃掉，
                        // 而那正是最要紧的那个数
                        if (card.headline.badge.isNotBlank()) {
                            Spacer(Modifier.width(10.dp))
                            LitStatusPill(card.headline.badge, accent)
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = card.hint,
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                        // 允许两行：课程名长的会在行尾被截成「后…」，两行比删信息好
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (canExpand) {
                    Spacer(Modifier.width(8.dp))
                    LitIcon(
                        name = if (expanded) "chevron-up" else "chevron-down",
                        size = 18.dp,
                        tint = scheme.onSurfaceVariant,
                        contentDescription = if (expanded) "收起" else "展开",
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
                Column {
                    Spacer(Modifier.height(14.dp))
                    PanelHeader(title = card.panelTitle, meta = card.panelMeta)
                    Spacer(Modifier.height(10.dp))
                    if (card.nodes.isNotEmpty()) {
                        TimelineAxis(card.nodes, card.axisNowMinute)
                    }
                    if (card.moreHint.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = card.moreHint,
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 彩色 FREE 字标。
 *
 * 用课程色的前四个给字母上色：不需要渐变 API，任何主题下都自动协调，
 * 也不会像纯色徽章那样在浅色主题里糊成一片。
 */
@Composable
private fun FreeWordmark() {
    val palette = CoursePalette.of(MochiTheme.colorScheme.isDark)
    Row(verticalAlignment = Alignment.CenterVertically) {
        "FREE".forEachIndexed { i, letter ->
            Text(
                text = letter.toString(),
                style = emph(MochiTheme.textStyles.titleLarge, FontWeight.Black),
                color = palette[i.mod(palette.size)],
            )
        }
    }
}

/** 展开区顶部：「今天」+「4 节」这类。 */
@Composable
private fun PanelHeader(title: String, meta: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            style = emph(MochiTheme.textStyles.footnote, FontWeight.SemiBold),
            color = MochiTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = meta,
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

private val AXIS_INSET = 17.dp
private val AXIS_TRACK_GAP = 4.dp
private val AXIS_CONTENT_GAP = 8.dp
private val AXIS_COLUMN_GAP = 6.dp
private val AXIS_CLUSTER_GAP = 8.dp
private val TIMELINE_CARD_HEIGHT = 88.dp
private val TIMELINE_CARD_GAP = 8.dp
private val TIMELINE_STAGGER_MAX = 56.dp
private val TIMELINE_NOW_ROW_HEIGHT = 28.dp

private data class AxisCluster(
    val columns: List<List<TimelineNodeUi.Lesson>>,
)

private sealed interface AxisBlock {
    data class Events(val cluster: AxisCluster) : AxisBlock
    data class Now(val node: TimelineNodeUi.Now) : AxisBlock
}

/** 按真实时间区间分重叠组，组内贪心分列：只有真正重叠的卡片才横向并列。 */
private fun axisClusters(lessons: List<TimelineNodeUi.Lesson>): List<AxisCluster> {
    val sorted = lessons.sortedBy { it.startMinute }
    val out = ArrayList<AxisCluster>()
    var i = 0
    while (i < sorted.size) {
        val start = i
        var end = maxOf(sorted[i].endMinute, sorted[i].startMinute)
        val group = ArrayList<TimelineNodeUi.Lesson>()
        while (i < sorted.size) {
            val node = sorted[i]
            if (i > start && node.startMinute >= end) break
            group += node
            val nodeEnd = maxOf(node.endMinute, node.startMinute)
            if (nodeEnd > end) end = nodeEnd
            i++
        }
        val columnEnds = ArrayList<Int>()
        val columns = ArrayList<MutableList<TimelineNodeUi.Lesson>>()
        group.forEach { node ->
            val nodeEnd = maxOf(node.endMinute, node.startMinute)
            val existing = columnEnds.indexOfFirst { it <= node.startMinute }
            val column = if (existing >= 0) {
                columnEnds[existing] = nodeEnd
                existing
            } else {
                columnEnds.add(nodeEnd)
                columns.add(mutableListOf())
                columnEnds.lastIndex
            }
            columns[column].add(node)
        }
        out += AxisCluster(columns = columns)
    }
    return out
}

/** 保留「现在」在时间顺序中的位置，遇到 Now 就切断重叠组。 */
private fun axisBlocks(nodes: List<TimelineNodeUi>): List<AxisBlock> {
    val blocks = ArrayList<AxisBlock>()
    val pending = ArrayList<TimelineNodeUi.Lesson>()
    fun flush() {
        if (pending.isEmpty()) return
        axisClusters(pending.toList()).forEach { blocks += AxisBlock.Events(it) }
        pending.clear()
    }
    nodes.forEach { node ->
        when (node) {
            is TimelineNodeUi.Now -> {
                flush()
                blocks += AxisBlock.Now(node)
            }
            is TimelineNodeUi.Lesson -> pending += node
        }
    }
    flush()
    return blocks
}

private data class PlacedTimelineCard(
    val node: TimelineNodeUi.Lesson,
    val column: Int,
    val columnCount: Int,
    val y: Dp,
)

private data class TimelineGeometry(
    val cards: List<PlacedTimelineCard>,
    val nowRows: List<Pair<TimelineNodeUi.Now, Dp>>,
    val height: Dp,
)

/**
 * 紧凑纵向排期几何：
 *  - 不同重叠组上下紧挨，不留按真实时长撑出的空档；
 *  - 同组不同列按各自开始时间在重叠组内轻微错位；
 *  - 「现在」作为一条横向分隔行插在时间顺序的位置；
 *  - 同一列内卡片按先后直接向下堆叠，高度为内容高度。
 */
private fun timelineGeometry(blocks: List<AxisBlock>): TimelineGeometry {
    val cards = ArrayList<PlacedTimelineCard>()
    val nowRows = ArrayList<Pair<TimelineNodeUi.Now, Dp>>()
    var top = 0.dp
    blocks.forEach { block ->
        when (block) {
            is AxisBlock.Now -> {
                nowRows += block.node to top
                top += TIMELINE_NOW_ROW_HEIGHT + AXIS_CLUSTER_GAP
            }
            is AxisBlock.Events -> {
                val cluster = block.cluster
                val all = cluster.columns.flatten()
                if (all.isEmpty()) return@forEach
                val clusterStart = all.minOf { it.startMinute }
                val clusterEnd = all.maxOf { maxOf(it.endMinute, it.startMinute) }
                val span = (clusterEnd - clusterStart).coerceAtLeast(1)
                var clusterBottom = top
                cluster.columns.forEachIndexed { columnIndex, column ->
                    val firstStart = column.minOfOrNull { it.startMinute } ?: clusterStart
                    val stagger = TIMELINE_STAGGER_MAX * ((firstStart - clusterStart).toFloat() / span)
                    var cursor = top + stagger
                    column.sortedBy { it.startMinute }.forEach { node ->
                        cards += PlacedTimelineCard(
                            node = node,
                            column = columnIndex,
                            columnCount = cluster.columns.size,
                            y = cursor,
                        )
                        cursor += TIMELINE_CARD_HEIGHT + TIMELINE_CARD_GAP
                    }
                    val bottom = cursor - TIMELINE_CARD_GAP
                    if (bottom > clusterBottom) clusterBottom = bottom
                }
                top = clusterBottom + AXIS_CLUSTER_GAP
            }
        }
    }
    val height = if (cards.isEmpty() && nowRows.isEmpty()) 0.dp else top - AXIS_CLUSTER_GAP
    return TimelineGeometry(cards = cards, nowRows = nowRows, height = height)
}

/**
 * 今天 / 下次上课的时间轴。
 *
 * 左侧课程 / 考试两根纵轴连续绘制；每个色块与对应卡片同高、同纵向位置，
 * 重叠日程的色块也在同一根轴上按错位关系相交。右侧卡片按内容自然高度排布，
 * 时间真正重叠的卡片横向并列，不重叠的卡片占满整行。
 * 今天的时间轴还会在当前时刻画出「现在」小横条：空闲时插在时间顺序分隔行里，
 * 上课/考试进行中时随进度在对应色块内向下移动。
 */
@Composable
private fun TimelineAxis(nodes: List<TimelineNodeUi>, nowMinute: Int?) {
    val scheme = MochiTheme.colorScheme
    val lessons = remember(nodes) { nodes.filterIsInstance<TimelineNodeUi.Lesson>() }
    if (lessons.isEmpty() && nodes.none { it is TimelineNodeUi.Now }) return
    val blocks = remember(nodes) { axisBlocks(nodes) }
    val geometry = remember(blocks) { timelineGeometry(blocks) }
    val hasCourseTrack = remember(nodes) { lessons.any { !it.isExam } }
    val hasExamTrack = remember(nodes) { lessons.any { it.isExam } }
    val tracksWidth = AXIS_INSET * ((if (hasCourseTrack) 1 else 0) + (if (hasExamTrack) 1 else 0)) +
        AXIS_TRACK_GAP * (if (hasCourseTrack && hasExamTrack) 1 else 0)
    BoxWithConstraints(Modifier.fillMaxWidth().height(geometry.height)) {
        Canvas(Modifier.matchParentSize()) {
            val trackWidthPx = AXIS_INSET.toPx()
            val trackGapPx = AXIS_TRACK_GAP.toPx()
            fun trackX(isExam: Boolean): Float =
                if (hasCourseTrack && hasExamTrack && isExam) trackWidthPx + trackGapPx else 0f
            val trackColor = scheme.surfaceVariant.copy(alpha = 0.7f)
            if (hasCourseTrack) {
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(0f, 0f),
                    size = Size(trackWidthPx, size.height),
                    cornerRadius = CornerRadius(9.dp.toPx()),
                )
            }
            if (hasExamTrack) {
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(trackX(true), 0f),
                    size = Size(trackWidthPx, size.height),
                    cornerRadius = CornerRadius(9.dp.toPx()),
                )
            }
            val barInset = 4.dp.toPx()
            val barWidth = trackWidthPx - barInset * 2
            val cardHeightPx = TIMELINE_CARD_HEIGHT.toPx()
            geometry.cards.forEach { card ->
                val top = card.y.toPx()
                val x = trackX(card.node.isExam) + barInset
                val color = timelineNodeColor(card.node, scheme)
                drawRoundRect(
                    color = color.copy(alpha = nodeAlpha(card.node)),
                    topLeft = Offset(x, top),
                    size = Size(barWidth, cardHeightPx),
                    cornerRadius = CornerRadius(5.dp.toPx()),
                )
                if (card.node.isExam) {
                    clipRect(left = x, top = top, right = x + barWidth, bottom = top + cardHeightPx) {
                        var sx = x - cardHeightPx
                        while (sx < x + barWidth) {
                            drawLine(
                                color = Color.White.copy(alpha = 0.55f),
                                start = Offset(sx, top + cardHeightPx),
                                end = Offset(sx + cardHeightPx, top),
                                strokeWidth = 1.dp.toPx(),
                            )
                            sx += 5.dp.toPx()
                        }
                    }
                }
            }
            if (nowMinute != null) {
                val ongoing = geometry.cards.firstOrNull { it.node.phase == LessonPhase.Ongoing }
                if (ongoing != null) {
                    val span = (ongoing.node.endMinute - ongoing.node.startMinute).coerceAtLeast(1)
                    val progress = ((nowMinute - ongoing.node.startMinute).toFloat() / span).coerceIn(0f, 1f)
                    val y = ongoing.y.toPx() + cardHeightPx * progress
                    drawLine(
                        color = scheme.onSurface.copy(alpha = 0.72f),
                        start = Offset(0f, y),
                        end = Offset(tracksWidth.toPx(), y),
                        strokeWidth = 2.dp.toPx(),
                    )
                }
            }
        }
        val contentStart = tracksWidth + AXIS_CONTENT_GAP
        val contentWidth = (maxWidth - contentStart).coerceAtLeast(1.dp)
        geometry.cards.forEach { card ->
            val count = card.columnCount
            val columnWidth = if (count <= 1) {
                contentWidth
            } else {
                (contentWidth - AXIS_COLUMN_GAP * (count - 1)) / count.toFloat()
            }
            val x = contentStart + (columnWidth + AXIS_COLUMN_GAP) * card.column
            TimelineBlockCard(
                node = card.node,
                modifier = Modifier
                    .offset(x = x, y = card.y)
                    .width(columnWidth)
                    .height(TIMELINE_CARD_HEIGHT),
            )
        }
        geometry.nowRows.forEach { (node, y) ->
            NowRow(
                node = node,
                modifier = Modifier
                    .offset(y = y)
                    .fillMaxWidth()
                    .height(TIMELINE_NOW_ROW_HEIGHT),
            )
        }
    }
}

/** 空闲时的「现在」小横条：一条横线 + 当前时间胶囊，随着时间在日程之间移动。 */
@Composable
private fun NowRow(node: TimelineNodeUi.Now, modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(scheme.outlineVariant.copy(alpha = 0.75f)),
        )
        LitStatusPill(text = "现在 ${node.clock}", color = scheme.primary)
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(scheme.outlineVariant.copy(alpha = 0.75f)),
        )
    }
}

private fun nodeAlpha(node: TimelineNodeUi.Lesson): Float = when (node.phase) {
    LessonPhase.Done -> 0.38f
    LessonPhase.Ongoing -> 1f
    LessonPhase.Upcoming -> 0.8f
}

private fun timelineNodeColor(node: TimelineNodeUi.Lesson, scheme: MochiColorScheme): Color =
    if (node.isExam) scheme.error else CoursePalette.tint(node.colorIndex, scheme.isDark)

private fun timelineNodeFill(node: TimelineNodeUi.Lesson): Float = when {
    node.isExam -> 0.14f
    node.phase == LessonPhase.Done -> 0.05f
    node.phase == LessonPhase.Ongoing -> 0.16f
    else -> 0.09f
}

/** 卡片固定紧凑高度，直接显示完整内容；不再被持续时长拉出空白。 */
@Composable
private fun TimelineBlockCard(
    node: TimelineNodeUi.Lesson,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    val color = timelineNodeColor(node, scheme)
    val done = node.phase == LessonPhase.Done
    val meta = buildList {
        add("${node.startTime}–${node.endTime}")
        if (node.isExam && node.sectionLabel.isNotBlank()) add(node.sectionLabel)
        if (node.place.isNotBlank()) add(node.place)
    }.joinToString(" · ")
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = timelineNodeFill(node)))
            .then(if (node.isExam) Modifier.examStripes(color) else Modifier)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = node.course,
                style = emph(MochiTheme.textStyles.footnote, FontWeight.SemiBold),
                color = when {
                    node.isExam || node.phase == LessonPhase.Ongoing -> color
                    done -> scheme.onSurfaceVariant
                    else -> scheme.onSurface
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (node.pill.isNotBlank()) {
                Spacer(Modifier.width(6.dp))
                LitStatusPill(
                    text = node.pill,
                    color = when {
                        node.isExam -> scheme.error
                        node.phase == LessonPhase.Ongoing -> color
                        done -> scheme.onSurfaceVariant
                        else -> scheme.primary
                    },
                )
            }
        }
        if (meta.isNotBlank()) {
            Text(
                text = meta,
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        node.footer?.takeIf { it.isNotBlank() }?.let { footer ->
            Text(
                text = footer,
                style = emph(MochiTheme.textStyles.footnote, FontWeight.SemiBold),
                color = color,
                maxLines = 1,
            )
        }
    }
}

/** 考试块的斜纹：红色细线斜着铺满，扫一眼就知道这不是普通课。 */
private fun Modifier.examStripes(color: Color): Modifier = drawBehind {
    val step = 8.dp.toPx()
    var x = -size.height
    while (x < size.width) {
        drawLine(
            color = color.copy(alpha = 0.28f),
            start = Offset(x, size.height),
            end = Offset(x + size.height, 0f),
            strokeWidth = 1.dp.toPx(),
        )
        x += step
    }
}

// ---------------------------------------------------------------------------
// 时间轴几何：真实时长 + 空档折叠
// ---------------------------------------------------------------------------

/**
 * 课表纵向时间范围（分钟）。
 *
 * 不写死 8:00–18:00：教务完全可能排早于 8 点或晚于 18 点的课，
 * 硬裁剪会把课直接吃掉。这里取「课程实际最早开始 / 最晚结束」再留出余量。
 */
data class DayBounds(
    val startMinute: Int,
    val endMinute: Int,
) {
    val totalMinutes: Int get() = (endMinute - startMinute).coerceAtLeast(0)

    fun fractionOf(minute: Int): Float =
        if (totalMinutes <= 0) 0f
        else ((minute - startMinute).toFloat() / totalMinutes).coerceIn(0f, 1f)

    /** 整点刻度：只列出真正落在范围内的整点。 */
    fun hourMarks(): List<Int> {
        if (endMinute <= startMinute) return emptyList()
        val first = ((startMinute + 59) / 60) * 60
        val out = ArrayList<Int>()
        var m = first
        while (m <= endMinute) {
            out.add(m)
            m += 60
        }
        return out
    }
}

/** 课表里的一段占位：要么是真实时长的区间，要么是被折叠的空白。 */
data class TimeSlot(
    val from: Int,
    val to: Int,
    /** 被折叠的空白段：高度固定为一小截，不按真实时长铺开。 */
    val collapsed: Boolean,
)

/** 折叠空档的判定阈值：超过 40 分钟没课就压缩。 */
private const val COLLAPSE_MIN_GAP = 40

/**
 * 把时间轴切成「课程区间」与「空白区间」，并标出哪些空白要被压缩。
 *
 * 午休 11:30–14:30 这种大空档如果按真实比例铺开，会把整张课表撑成两大片空白。
 * 压缩后只留一小截，视觉上仍然看得出「这里有一段空」，但不占地方。
 */
fun timeSlotsOf(bounds: DayBounds, lessons: List<Lesson>): List<TimeSlot> =
    timeSlotsOfSpans(bounds, lessons.map { it.startMinute to it.endMinute })

/**
 * 同 [timeSlotsOf]，但接受任意「开始-结束」区间。
 *
 * 概览时间轴要把课程和当天的考试混在一根轴上，不能只传 [Lesson]。
 * 名字不能重载成 timeSlotsOf：泛型擦除后两者 JVM 签名相同。
 */
fun timeSlotsOfSpans(bounds: DayBounds, spans: List<Pair<Int, Int>>): List<TimeSlot> {
    if (bounds.totalMinutes <= 0) return emptyList()

    // 占用区间，裁到范围内并合并重叠
    val busy = spans.mapNotNull { (rawFrom, rawTo) ->
        val from = rawFrom.coerceIn(bounds.startMinute, bounds.endMinute)
        val to = rawTo.coerceIn(bounds.startMinute, bounds.endMinute)
        if (to > from) from to to else null
    }.sortedBy { it.first }.fold(mutableListOf<Pair<Int, Int>>()) { acc, (from, to) ->
        val last = acc.lastOrNull()
        if (last != null && from <= last.second) {
            // 与上一段重叠或相接：合并
            acc[acc.lastIndex] = last.first to maxOf(last.second, to)
        } else {
            acc.add(from to to)
        }
        acc
    }

    val out = ArrayList<TimeSlot>()
    var cursor = bounds.startMinute
    for ((from, to) in busy) {
        if (from > cursor) out.add(gapSlot(cursor, from))
        out.add(TimeSlot(from, to, collapsed = false))
        cursor = to
    }
    if (cursor < bounds.endMinute) out.add(gapSlot(cursor, bounds.endMinute))
    return out
}

private fun gapSlot(from: Int, to: Int): TimeSlot {
    val span = to - from
    return TimeSlot(from, to, collapsed = span >= COLLAPSE_MIN_GAP)
}

/**
 * 折叠空档固定占多少分钟的高度当量（仅用于换算，不是真实时间）。
 *
 * 取 22 而不是极小值：午休那一段要留出可见的间距，
 * 否则上午最后一节的结束时间和下午第一节的开始时间会挤在一起。
 */
private const val COLLAPSED_GAP_HEIGHT_MINUTES = 22

/**
 * 时间轴布局：把分钟映射成纵向位置。
 *
 * 真实区间按真实时长走，被折叠的空档按固定高度当量计算，
 * 这样午休那一段只占一点点，课程之间不会出现大片空白。
 */
class TimelineLayout(
    private val slots: List<TimeSlot>,
) {
    /** 每段在「有效分钟坐标」里的起点。 */
    private val starts: IntArray = IntArray(slots.size)
    /** 整条时间轴的有效分钟总长。 */
    val effectiveMinutes: Int

    init {
        var acc = 0
        slots.forEachIndexed { i, slot ->
            starts[i] = acc
            acc += effectiveSpan(slot)
        }
        effectiveMinutes = acc.coerceAtLeast(1)
    }

    private fun effectiveSpan(slot: TimeSlot): Int =
        if (slot.collapsed) COLLAPSED_GAP_HEIGHT_MINUTES else (slot.to - slot.from)

    /** 某个时刻在整条轴上的 0..1 位置。 */
    fun fractionOf(minute: Int): Float {
        if (slots.isEmpty()) return 0f
        // 早于范围起点（比如凌晨看下午的课）必须贴顶，晚于终点贴底。
        // 不能落进「最后一段再按 0 比例」——那会把凌晨画到课程轴底部。
        if (minute <= slots.first().from) return 0f
        if (minute >= slots.last().to) return 1f
        val idx = slots.indexOfFirst { minute >= it.from && minute < it.to }
            .takeIf { it >= 0 } ?: slots.lastIndex
        val slot = slots[idx]
        val span = effectiveSpan(slot)
        val ratio = if (slot.to <= slot.from) 0f
        else ((minute - slot.from).toFloat() / (slot.to - slot.from)).coerceIn(0f, 1f)
        val pos = starts[idx] + span * ratio
        return (pos / effectiveMinutes).coerceIn(0f, 1f)
    }

    /** 某段区间的上下边界（0..1），用于摆课程卡。 */
    fun rangeOf(fromMinute: Int, toMinute: Int): Pair<Float, Float> =
        fractionOf(fromMinute) to fractionOf(toMinute)

    /** 刻度是否落在折叠区里——折叠区不画刻度，避免刻度挤在一起。 */
    fun isCollapsedAt(minute: Int): Boolean =
        slots.any { it.collapsed && minute > it.from && minute < it.to }
}

/** 默认作息参考范围，但会被实际课程撑开。 */
private const val DEFAULT_DAY_START = 8 * 60
private const val DEFAULT_DAY_END = 18 * 60 + 10

/** 上下各留一点边距，避免顶部/底部刻度贴边被裁。 */
private const val TOP_PADDING_MINUTES = 15
private const val BOTTOM_PADDING_MINUTES = 25

/**
 * 按当周课程算出纵向时间范围。
 *
 * 有课时以课程实际时间向外留余量；没课时退回默认作息。
 */
fun dayBoundsOf(lessons: List<Lesson>): DayBounds =
    dayBoundsOfSpans(lessons.map { it.startMinute to it.endMinute })

/** 同 [dayBoundsOf]，但接受任意「开始-结束」区间（课程 + 当天考试）。 */
fun dayBoundsOfSpans(spans: List<Pair<Int, Int>>): DayBounds {
    if (spans.isEmpty()) {
        return DayBounds(DEFAULT_DAY_START, DEFAULT_DAY_END)
    }
    val earliest = spans.minOf { it.first }
    val latest = spans.maxOf { it.second }
    val start = (minOf(DEFAULT_DAY_START, earliest) - TOP_PADDING_MINUTES)
        .let { if (it < 0) 0 else it }
    val end = maxOf(DEFAULT_DAY_END, latest) + BOTTOM_PADDING_MINUTES
    return DayBounds(start, end)
}
