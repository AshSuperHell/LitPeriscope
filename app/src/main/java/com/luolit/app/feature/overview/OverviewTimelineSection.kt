package com.luolit.app.feature.overview

import android.graphics.Paint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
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
 * 两支共用 [TimelineAxis]：紧凑卡片默认上下排列、重叠时横向并排，点开一张看完整内容。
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

/** 状态轴里一个可点击的日程项。id 是它在 nodes 里的下标，用来记住当前点开的卡片。 */
internal data class TimelineAxisEvent(
    val id: Int,
    val node: TimelineNodeUi.Lesson,
)

/** 同一时间段互相重叠的一组日程；columns 按时间贪心分列，重叠的卡片横向并排。 */
internal data class TimelineAxisCluster(
    val events: List<TimelineAxisEvent>,
    val columns: List<List<TimelineAxisEvent>>,
)

internal sealed interface TimelineAxisRow {
    data class Now(val node: TimelineNodeUi.Now) : TimelineAxisRow
    data class Events(val cluster: TimelineAxisCluster) : TimelineAxisRow
}

/**
 * 把 mapper 给的节点拆成「现在」分隔行与重叠分组。
 *
 * 分组按开始时间串联：只要下一项开始早于当前组的最大结束时间，就属于同一个重叠组；
 * 组内再像日程排期图一样按结束时间贪心分列，真正并行的卡片才横着并排。
 */
internal fun timelineAxisRows(nodes: List<TimelineNodeUi>): List<TimelineAxisRow> {
    val rows = ArrayList<TimelineAxisRow>()
    val current = ArrayList<TimelineAxisEvent>()
    var clusterEnd = Int.MIN_VALUE
    fun flush() {
        if (current.isEmpty()) return
        // 先拷一份快照再清空 current，否则 cluster.events 会跟着被清空
        rows += TimelineAxisRow.Events(layoutTimelineCluster(current.toList()))
        current.clear()
        clusterEnd = Int.MIN_VALUE
    }
    nodes.forEachIndexed { index, node ->
        when (node) {
            is TimelineNodeUi.Now -> {
                flush()
                rows += TimelineAxisRow.Now(node)
            }
            is TimelineNodeUi.Lesson -> {
                if (current.isNotEmpty() && node.startMinute >= clusterEnd) flush()
                current += TimelineAxisEvent(index, node)
                val end = maxOf(node.endMinute, node.startMinute)
                if (end > clusterEnd) clusterEnd = end
            }
        }
    }
    flush()
    return rows
}

private fun layoutTimelineCluster(events: List<TimelineAxisEvent>): TimelineAxisCluster {
    val columns = ArrayList<MutableList<TimelineAxisEvent>>()
    val columnEnds = ArrayList<Int>()
    events.sortedBy { it.node.startMinute }.forEach { event ->
        val start = event.node.startMinute
        val end = maxOf(event.node.endMinute, start)
        val existing = columnEnds.indexOfFirst { it <= start }
        val column = if (existing >= 0) {
            columnEnds[existing] = end
            existing
        } else {
            columnEnds.add(end)
            columns.add(mutableListOf())
            columnEnds.lastIndex
        }
        columns[column].add(event)
    }
    return TimelineAxisCluster(events, columns)
}

/**
 * 今天 / 下次上课的日程轴。
 *
 * 左侧两根纵轴按真实时间比例铺满整段日程（与旧版一致，午休等长空档会被折叠），
 * 右侧卡片不再按持续时长拉伸：不重叠的日程显示完整内容，时间真正重叠的日程
 * 折叠成只显示名字的小卡片并横向并列；点开其中一张只放大它自己显示完整内容，
 * 点其他位置还原。
 */
private val AXIS_LABEL_WIDTH = 26.dp
private val AXIS_INSET = 17.dp
private val AXIS_TRACK_GAP = 4.dp
private val AXIS_CONTENT_GAP = 6.dp
private const val AXIS_DP_PER_MINUTE = 0.62f
private val TIMELINE_CARD_HEIGHT = 36.dp
private val TIMELINE_CARD_GAP = 6.dp

private data class AxisPlacement(
    val id: Int,
    val node: TimelineNodeUi.Lesson,
    val column: Int,
    val columnCount: Int,
    val overlapping: Boolean,
)

@Composable
private fun TimelineAxis(nodes: List<TimelineNodeUi>, nowMinute: Int?) {
    val scheme = MochiTheme.colorScheme
    val density = LocalDensity.current
    val lessonNodes = remember(nodes) { nodes.filterIsInstance<TimelineNodeUi.Lesson>() }
    if (lessonNodes.isEmpty()) return

    val rows = remember(nodes) { timelineAxisRows(nodes) }
    val clusters = remember(rows) {
        rows.filterIsInstance<TimelineAxisRow.Events>().map { it.cluster }
    }
    val placements = remember(clusters) {
        val byId = clusters.flatMap { cluster ->
            val count = cluster.columns.size
            val overlapping = cluster.events.size > 1
            cluster.columns.flatMapIndexed { column, events ->
                events.map { event ->
                    AxisPlacement(
                        id = event.id,
                        node = event.node,
                        column = column,
                        columnCount = count,
                        overlapping = overlapping,
                    )
                }
            }
        }.associateBy { it.id }
        clusters.map { cluster ->
            cluster.events
                .sortedBy { it.node.startMinute }
                .mapNotNull { byId[it.id] }
        }
    }
    val layout = remember(nodes) {
        val spans = lessonNodes.map { it.startMinute to it.endMinute }
        TimelineLayout(timeSlotsOfSpans(dayBoundsOfSpans(spans), spans))
    }
    val bounds = remember(nodes) {
        dayBoundsOfSpans(lessonNodes.map { it.startMinute to it.endMinute })
    }
    val baseHeightPx = with(density) {
        (layout.effectiveMinutes * AXIS_DP_PER_MINUTE).dp.coerceIn(180.dp, 560.dp).toPx()
    }
    val tickStepMinutes = remember(baseHeightPx, density) {
        when {
            baseHeightPx / density.density >= 360f -> 60
            baseHeightPx / density.density >= 200f -> 120
            else -> 180
        }
    }
    val labelPaint = remember(scheme.onSurfaceVariant, density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = scheme.onSurfaceVariant.copy(alpha = 0.78f).toArgb()
            textSize = with(density) { 8.5.sp.toPx() }
            textAlign = Paint.Align.RIGHT
        }
    }
    val hasCourseTrack = remember(nodes) { lessonNodes.any { !it.isExam } }
    val hasExamTrack = remember(nodes) { lessonNodes.any { it.isExam } }
    val tracksWidth = AXIS_INSET * ((if (hasCourseTrack) 1 else 0) + (if (hasExamTrack) 1 else 0)) +
        AXIS_TRACK_GAP * (if (hasCourseTrack && hasExamTrack) 1 else 0)
    var openId by remember(nodes) { mutableStateOf<Int?>(null) }
    val clearSource = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxWidth()) {
        // 背景层在内容下面：点卡片时由卡片接收，点纵轴/空白处才落到这里还原
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable(
                    interactionSource = clearSource,
                    indication = null,
                    onClick = { openId = null },
                ),
        )
        Canvas(Modifier.matchParentSize()) {
            val labelWidthPx = AXIS_LABEL_WIDTH.toPx()
            val trackWidthPx = AXIS_INSET.toPx()
            val trackGapPx = AXIS_TRACK_GAP.toPx()
            val tracksStartX = labelWidthPx
            fun trackX(isExam: Boolean): Float =
                tracksStartX + if (hasCourseTrack && hasExamTrack && isExam) trackWidthPx + trackGapPx else 0f
            val trackColor = scheme.surfaceVariant.copy(alpha = 0.7f)
            // 横向时间刻度与网格：把真实时间距离画出来，避免长考试之间一大片空白没有参照
            var tick = ((bounds.startMinute + tickStepMinutes - 1) / tickStepMinutes) * tickStepMinutes
            while (tick <= bounds.endMinute) {
                // 折叠空档不画刻度：否则 11:40 之后的 12:00–18:00 会全挤在底边
                val y = layout.fractionOf(tick) * baseHeightPx
                if (!layout.isCollapsedAt(tick) && y in 0f..size.height) {
                    drawLine(
                        color = scheme.outlineVariant.copy(alpha = 0.32f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                    val baseline = (y + 3.dp.toPx()).coerceAtLeast(labelPaint.textSize)
                    drawContext.canvas.nativeCanvas.drawText(
                        formatAxisMinute(tick),
                        labelWidthPx - 4.dp.toPx(),
                        baseline,
                        labelPaint,
                    )
                }
                tick += tickStepMinutes
            }
            if (hasCourseTrack) {
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(tracksStartX, 0f),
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
            lessonNodes.forEach { node ->
                val (from, to) = layout.rangeOf(node.startMinute, node.endMinute)
                val top = from * baseHeightPx
                val barHeight = ((to - from) * baseHeightPx).coerceAtLeast(4.dp.toPx())
                val x = trackX(node.isExam) + barInset
                val color = timelineNodeColor(node, scheme)
                val alpha = nodeAlpha(node)
                drawRoundRect(
                    color = color.copy(alpha = alpha),
                    topLeft = Offset(x, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(5.dp.toPx()),
                )
                if (node.isExam) {
                    clipRect(left = x, top = top, right = x + barWidth, bottom = top + barHeight) {
                        var sx = x - barHeight
                        while (sx < x + barWidth) {
                            drawLine(
                                color = Color.White.copy(alpha = 0.55f),
                                start = Offset(sx, top + barHeight),
                                end = Offset(sx + barHeight, top),
                                strokeWidth = 1.dp.toPx(),
                            )
                            sx += 5.dp.toPx()
                        }
                    }
                }
            }
            if (nowMinute != null) {
                val y = layout.fractionOf(nowMinute) * baseHeightPx
                drawLine(
                    color = scheme.onSurface.copy(alpha = 0.66f),
                    start = Offset(tracksStartX, y),
                    end = Offset(tracksStartX + tracksWidth.toPx(), y),
                    strokeWidth = 2.dp.toPx(),
                )
            }
        }
        Layout(
            modifier = Modifier.fillMaxWidth(),
            content = {
                placements.flatten().forEach { placement ->
                    val selected = placement.id == openId
                    if (!placement.overlapping || selected) {
                        DetailTimelineCard(
                            node = placement.node,
                            onClick = { openId = null },
                        )
                    } else {
                        CompactTimelineCard(
                            node = placement.node,
                            onClick = { openId = placement.id },
                        )
                    }
                }
            },
        ) { measurables, constraints ->
            val contentStartDp = AXIS_LABEL_WIDTH + tracksWidth + AXIS_CONTENT_GAP
            val contentWidth = (constraints.maxWidth - with(density) {
                contentStartDp.toPx()
            }).coerceAtLeast(1f).toInt()
            val railStart = with(density) { contentStartDp.toPx() }.roundToInt()
            val gapPx = with(density) { TIMELINE_CARD_GAP.toPx() }
            val placementsFlat = placements.flatten()
            val measured = arrayOfNulls<androidx.compose.ui.layout.Placeable>(measurables.size)
            val positions = arrayOfNulls<Pair<Int, Int>>(measurables.size)
            var measureIndex = 0
            var previousClusterBottom = 0f
            var maxBottom = baseHeightPx

            placements.forEach { cluster ->
                if (cluster.isEmpty()) return@forEach
                val columnCount = cluster.maxOf { it.columnCount }
                val clusterMeasureStart = measureIndex
                val colWidth = if (cluster.any { it.overlapping && it.id != openId }) {
                    ((contentWidth - gapPx * (columnCount - 1)) / columnCount).roundToInt()
                } else {
                    contentWidth
                }
                // 先测量这一组所有卡片，拿到真实高度后再按列避让摆放
                val clusterMeasured = ArrayList<Pair<Int, androidx.compose.ui.layout.Placeable>>()
                cluster.forEach { placement ->
                    val selected = placement.id == openId
                    val fullWidth = !placement.overlapping || selected
                    val width = if (fullWidth) contentWidth else colWidth
                    val placeable = measurables[measureIndex].measure(
                        androidx.compose.ui.unit.Constraints(
                            minWidth = width,
                            maxWidth = width,
                            minHeight = 0,
                            maxHeight = androidx.compose.ui.unit.Constraints.Infinity,
                        ),
                    )
                    clusterMeasured += (measureIndex to placeable)
                    measureIndex += 1
                }
                val columnBottoms = FloatArray(columnCount)
                var clusterBottom = previousClusterBottom
                cluster.zip(clusterMeasured).forEach { (placement, measuredPair) ->
                    val (index, placeable) = measuredPair
                    val idealY = layout.fractionOf(placement.node.startMinute) * baseHeightPx
                    val selected = placement.id == openId
                    val fullWidth = !placement.overlapping || selected
                    val x = if (fullWidth) {
                        railStart
                    } else {
                        railStart + ((colWidth + gapPx) * placement.column).roundToInt()
                    }
                    val y = if (fullWidth) {
                        val top = maxOf(idealY, previousClusterBottom, columnBottoms.maxOrNull() ?: 0f)
                        val bottom = top + placeable.height + gapPx
                        for (i in columnBottoms.indices) columnBottoms[i] = bottom
                        top
                    } else {
                        val top = maxOf(idealY, previousClusterBottom, columnBottoms[placement.column])
                        columnBottoms[placement.column] = top + placeable.height + gapPx
                        top
                    }
                    clusterBottom = maxOf(clusterBottom, columnBottoms.maxOrNull() ?: 0f)
                    measured[index] = placeable
                    positions[index] = x to y.roundToInt()
                }
                previousClusterBottom = clusterBottom
                maxBottom = maxOf(maxBottom, clusterBottom)
                // 防御：组顺序与子项测量顺序一致
                check(measureIndex >= clusterMeasureStart)
            }
            val height = (maxBottom + with(density) { 4.dp.toPx() }).roundToInt()
            layout(constraints.maxWidth, height) {
                measured.forEachIndexed { index, placeable ->
                    val position = positions[index] ?: return@forEachIndexed
                    placeable?.placeRelative(position.first, position.second)
                }
            }
        }
    }
}

private fun formatAxisMinute(minute: Int): String =
    "%02d:%02d".format(minute / 60, minute % 60)

private fun nodeAlpha(node: TimelineNodeUi.Lesson): Float = when (node.phase) {
    LessonPhase.Done -> 0.38f
    LessonPhase.Ongoing -> 1f
    LessonPhase.Upcoming -> 0.8f
}

/** 折叠态：固定一行高度，只显示名字，不再被课程时长撑出大块空白。 */
@Composable
private fun CompactTimelineCard(
    node: TimelineNodeUi.Lesson,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    val color = timelineNodeColor(node, scheme)
    val done = node.phase == LessonPhase.Done
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(TIMELINE_CARD_HEIGHT)
            .clip(RoundedCornerShape(9.dp))
            .background(color.copy(alpha = timelineNodeFill(node)))
            .then(if (node.isExam) Modifier.examStripes(color) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = node.course,
            style = emph(MochiTheme.textStyles.labelMedium, FontWeight.SemiBold),
            color = when {
                node.isExam || node.phase == LessonPhase.Ongoing -> color
                done -> scheme.onSurfaceVariant
                else -> scheme.onSurface
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 普通态 / 点击放大态：占满整行，显示时间、备注、地点与状态等完整内容。 */
@Composable
private fun DetailTimelineCard(
    node: TimelineNodeUi.Lesson,
    onClick: () -> Unit,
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
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = timelineNodeFill(node)))
            .then(if (node.isExam) Modifier.examStripes(color) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = node.course,
                style = emph(MochiTheme.textStyles.body, FontWeight.SemiBold),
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
                Spacer(Modifier.width(8.dp))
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
                maxLines = 2,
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

private fun timelineNodeColor(node: TimelineNodeUi.Lesson, scheme: MochiColorScheme): Color =
    if (node.isExam) scheme.error else CoursePalette.tint(node.colorIndex, scheme.isDark)

private fun timelineNodeFill(node: TimelineNodeUi.Lesson): Float = when {
    node.isExam -> 0.14f
    node.phase == LessonPhase.Done -> 0.05f
    node.phase == LessonPhase.Ongoing -> 0.16f
    else -> 0.09f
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
