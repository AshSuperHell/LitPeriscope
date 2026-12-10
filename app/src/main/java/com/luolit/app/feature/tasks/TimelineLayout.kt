package com.luolit.app.feature.tasks

import com.luolit.app.model.ScheduledTask
import com.luolit.app.model.TimeSlot

internal const val MinimumTimelineZoom = .5f

/** 上限 16：一天约 2.3 个图宽，1 小时约 110dp，够改单日时段。 */
internal const val MaximumTimelineZoom = 16f

/**
 * 一天窄于这个宽度就进入**粗视图**：定时任务按「整天」画满一格，不按真实时刻。
 *
 * 理由：周视图下一天约 99dp，两小时只有 8dp，按真实时刻画出来是一堆看不出内容的小方块。
 * 粗视图只回答「哪几天有这个任务」，时刻写在文字里；放大到一天一屏以上再按真实时刻画。
 */
internal const val CoarseDayWidth = 200f

private const val RowHeight = 22f
private const val RowGap = 6f
private const val LanePadding = 6f
private const val LaneMinHeight = 34f

private const val MinutesPerDay = 1440

/**
 * 一段「连续且时段相同」的日子。
 *
 * 卡片画的是段，不是任务：某一天单独改了时段，那天就从中间断开，各自成为一张卡片。
 */
internal data class TimelineSegment(
    val task: ScheduledTask,
    val fromDay: Long,
    val toDay: Long,
    val slot: TimeSlot,
) {
    val allDay: Boolean get() = slot.allDay

    /** 绝对分钟：从 epoch 第 0 天 0 点算起，横轴是这一条连续时间线。 */
    val startAbs: Int get() = (fromDay * MinutesPerDay + (slot.startMinute ?: 0)).toInt()

    val endAbs: Int
        get() {
            val start = slot.startMinute
            val end = slot.endMinute
            return when {
                start == null -> ((toDay + 1) * MinutesPerDay).toInt()
                end == null || end <= start -> startAbs + 1
                else -> (toDay * MinutesPerDay + end).toInt()
            }
        }
}

internal data class TimelineGroup(val name: String, val segments: List<TimelineSegment>, val shared: Boolean = false)

/** 一条横向的条：所在小行 + 绝对起止分钟。 */
internal data class TimelineBar(
    val segment: TimelineSegment,
    val row: Int,
    val timeTop: Float? = null,
    val height: Float = RowHeight,
    val column: Int = 0,
    val columnCount: Int = 1,
) {
    /**
     * 粗视图下这根条占满整天（含跨天），否则按真实时刻。
     *
     * 粗视图是「哪几天有」，不是「几点到几点」；按真实时刻画只会得到一排看不清的小方块。
     */
    fun spanAbs(coarse: Boolean): IntRange =
        if (coarse) (segment.fromDay * 1440).toInt()..((segment.toDay + 1) * 1440).toInt()
        else segment.startAbs..segment.endAbs
}

internal data class TimelineLane(
    val name: String,
    val top: Float,
    val bottom: Float,
    val rowCount: Int,
    val allDayRows: Int,
    val bars: List<TimelineBar>,
    val rowScale: Float = 1f,
    val timedTop: Float = bottom,
    val timedHeight: Float = 0f,
) {
    fun rowTop(row: Int): Float = top + LanePadding + row * (RowHeight + RowGap) * rowScale
    fun barTop(bar: TimelineBar): Float = bar.timeTop ?: rowTop(bar.row)
    fun timeAt(minute: Int): Float = timedTop + timedHeight * minute / MinutesPerDay
}

/**
 * 把一个任务切成可绘制的段。
 *
 * **横轴是连续时间**，所以规则和以前不同：
 *  - 定时任务：**每天一段**。一个「每天 08:00–10:00、连排七天」的任务必须画成七根短条，
 *    画成一整根就等于说「这七天一直在忙」。
 *  - 全天任务：连续的整天合并成一段（它就是「这一天整天」），不逐天拆。
 *
 * 另外，单日改过时段的那天自然会和前后断开，因为它的 `TimeSlot` 不一样。
 *
 * @param coarse 粗视图：连续且时段相同的日子合成一段。粗视图里每段都占满整天，
 *   逐天拆会让同一个任务在屏幕上重复出现七八次，看着像七八个任务。
 */
internal fun timelineSegments(
    task: ScheduledTask,
    coarse: Boolean = false,
    window: LongRange? = null,
): List<TimelineSegment> {
    val out = ArrayList<TimelineSegment>()
    val days = (window?.let { task.occurrenceDays(it.first, it.last) } ?: task.occurrenceDays()).iterator()
    if (!days.hasNext()) return out
    var from = days.next()
    var previous = from
    var slot = task.slotOn(from)
    while (days.hasNext()) {
        val day = days.next()
        val next = task.slotOn(day)
        // 全天总是合并；定时任务只在粗视图合并
        val merge = day == previous + 1 && next == slot && (coarse || slot.allDay)
        if (!merge) {
            out += TimelineSegment(task, from, previous, slot)
            from = day
            slot = next
        }
        previous = day
    }
    out += TimelineSegment(task, from, previous, slot)
    return out
}

/** 按类型分组；没有类型的排最后。 */
internal fun timelineGroups(
    tasks: List<ScheduledTask>,
    coarse: Boolean = false,
    shared: Boolean = false,
    window: LongRange? = null,
): List<TimelineGroup> =
    (if (shared) mapOf("" to tasks) else tasks.groupBy { it.category }).entries
        .sortedWith(compareBy({ it.key.isEmpty() }, { it.key }))
        .map { (name, group) ->
            TimelineGroup(
                name,
                group.flatMap { timelineSegments(it, coarse, window) }.sortedWith(
                    compareBy({ it.startAbs }, { it.task.name }),
                ),
                shared = shared,
            )
        }

/**
 * 计算每条分类带的几何。
 *
 * 总览按重叠分行，细视图在每个分类内按一天的时刻排定时卡片。
 * 全天任务保留在分类顶部。同日定时卡片重叠时，分割当日列宽以保留真实起止时刻。
 *
 * @param coarse 粗视图：定时任务也按整天占位分槽。不然同一天的两件事在画面上
 *   会整格重叠 —— 粗视图里它们本来就是同一块宽度。
 */
internal fun layoutTimeline(
    groups: List<TimelineGroup>,
    coarse: Boolean = false,
    zoom: Float = 1f,
): List<TimelineLane> {
    var cursor = 0f
    val rowScale = zoom.coerceIn(.8f, 1.5f)
    val rowHeight = RowHeight * rowScale
    val stride = (RowHeight + RowGap) * rowScale

    return groups.map { group ->
        val laneTop = cursor
        val allDay = group.segments.filter { it.allDay }.sortedBy { it.startAbs }
        val timed = group.segments.filterNot { it.allDay }.sortedBy { it.startAbs }

        fun span(segment: TimelineSegment): Pair<Int, Int> =
            if (coarse) {
                (segment.fromDay * 1440).toInt() to ((segment.toDay + 1) * 1440).toInt()
            } else {
                segment.startAbs to segment.endAbs
            }

        val allDayRows = packRows(allDay, ::span)
        val timedRows = packRows(timed, ::span)
        val allDayRowCount = (allDayRows.values.maxOrNull() ?: -1) + 1
        val timedRowCount = (timedRows.values.maxOrNull() ?: -1) + 1
        val timedTop = laneTop + LanePadding + allDayRowCount * stride
        val timedHeight = if (!coarse && zoom > 1f && (group.shared || timed.isNotEmpty())) 102f * zoom else 0f
        val rows = (allDayRowCount + if (timedHeight > 0f) 0 else timedRowCount).coerceAtLeast(1)
        val bars = buildList {
            allDay.forEach { segment -> add(TimelineBar(segment, allDayRows.getValue(segment), height = rowHeight)) }
            if (timedHeight == 0f) {
                timed.forEach { segment ->
                    add(TimelineBar(segment, allDayRowCount + timedRows.getValue(segment), height = rowHeight))
                }
            } else {
                timed.groupBy { it.fromDay }.values.forEach { day ->
                    addAll(layoutTimedDay(day, timedTop, timedHeight, rowHeight))
                }
            }
        }
        val bottom = maxOf(
            laneTop + LaneMinHeight,
            laneTop + (rows - 1) * stride + rowHeight + LanePadding * 2,
            if (timedHeight > 0f) timedTop + timedHeight + LanePadding else laneTop,
            (bars.maxOfOrNull { (it.timeTop ?: laneTop) + it.height } ?: laneTop) + LanePadding,
        )

        TimelineLane(
            name = group.name,
            top = laneTop,
            bottom = bottom,
            rowCount = rows,
            allDayRows = allDayRowCount,
            bars = bars,
            rowScale = rowScale,
            timedTop = timedTop,
            timedHeight = timedHeight,
        ).also { cursor = bottom }
    }
}

/** 每个重叠簇独立分列。上一簇结束后的任务可以恢复整日列宽。 */
private fun layoutTimedDay(
    segments: List<TimelineSegment>,
    timedTop: Float,
    timedHeight: Float,
    minHeight: Float,
): List<TimelineBar> = buildList {
    val columnEnds = mutableListOf<Float>()
    val cluster = mutableListOf<TimelineBar>()
    fun flushCluster() {
        val ordering = columnEnds.indices.toMutableList()
        val explicit = cluster.mapNotNull { bar ->
            bar.segment.task.dayPositions[bar.segment.fromDay]?.let { bar to it }
        }.sortedBy { (_, position) -> position.revision }
        for ((bar, position) in explicit) {
            val index = (position.fraction * ordering.size).toInt().coerceIn(0, ordering.lastIndex)
            ordering.remove(bar.column)
            ordering.add(index, bar.column)
        }
        addAll(cluster.map { it.copy(column = ordering.indexOf(it.column), columnCount = columnEnds.size) })
        cluster.clear()
        columnEnds.clear()
    }
    segments.forEach { segment ->
        val start = segment.slot.startMinute ?: 0
        val duration = (segment.slot.endMinute ?: start) - start
        val top = timedTop + timedHeight * start / MinutesPerDay
        val height = (timedHeight * duration / MinutesPerDay).coerceAtLeast(minHeight)
        if (columnEnds.all { top >= it }) flushCluster()
        val column = columnEnds.indexOfFirst { top >= it }.takeIf { it >= 0 } ?: columnEnds.size
        if (column == columnEnds.size) columnEnds += top + height else columnEnds[column] = top + height
        cluster += TimelineBar(segment, row = 0, timeTop = top, height = height, column = column)
    }
    flushCluster()
}

/** 一维区间分槽：返回每段落在第几行。 */
private fun packRows(
    segments: List<TimelineSegment>,
    span: (TimelineSegment) -> Pair<Int, Int>,
): Map<TimelineSegment, Int> {
    if (segments.isEmpty()) return emptyMap()
    val rowEnd = ArrayList<Int>()
    val out = HashMap<TimelineSegment, Int>(segments.size)
    segments.forEach { segment ->
        val (start, end) = span(segment)
        val row = rowEnd.indexOfFirst { it <= start }
        if (row < 0) {
            rowEnd += end
            out[segment] = rowEnd.size - 1
        } else {
            rowEnd[row] = end
            out[segment] = row
        }
    }
    return out
}

internal fun timelineDayWidth(width: Float, zoom: Float): Float =
    width / 7 * zoom.coerceIn(MinimumTimelineZoom, MaximumTimelineZoom)

internal class TimelineViewport(width: Float, zoom: Float, labelWidth: Float) {
    val coarse = zoom <= 1f || timelineDayWidth((width - labelWidth).coerceAtLeast(1f), zoom) < CoarseDayWidth
    val axisWidth = if (coarse) 0f else labelWidth
    val chartWidth = (width - axisWidth).coerceAtLeast(1f)
    val dayWidth = timelineDayWidth(chartWidth, zoom)

    fun chartX(x: Float): Float = (x - axisWidth).coerceIn(0f, chartWidth)
}

internal data class TimelineDragSlice(
    val days: LongRange,
    val left: Float,
    val width: Float,
    val moving: Boolean = false,
)

/** 保留原条两侧，只把按下的日期格提起来。边缘处仍沿用图表的裁剪结果。 */
internal fun timelineDragSlices(
    days: LongRange,
    draggedDay: Long,
    barLeft: Float,
    barWidth: Float,
    dayLeft: Float,
    dayWidth: Float,
): List<TimelineDragSlice> {
    if (days.first == days.last) return listOf(TimelineDragSlice(days, barLeft, barWidth, moving = true))
    val barRight = barLeft + barWidth
    val from = dayLeft.coerceIn(barLeft, barRight)
    val to = (dayLeft + dayWidth).coerceIn(from, barRight)
    return buildList {
        if (from > barLeft) add(TimelineDragSlice(days.first until draggedDay, barLeft, from - barLeft))
        if (to > from) add(TimelineDragSlice(draggedDay..draggedDay, from, to - from, moving = true))
        if (barRight > to) add(TimelineDragSlice(draggedDay + 1..days.last, to, barRight - to))
    }
}

internal fun timelineVerticalTickMinutes(timedHeight: Float): Int =
    listOf(60, 120, 180, 360, 720).firstOrNull { timedHeight * it / MinutesPerDay >= 24f } ?: 720

/** 缩放时让锚点留在原来那条分类带里的同一个相对位置。 */
internal fun timelineAnchorY(old: List<TimelineLane>, new: List<TimelineLane>, y: Float): Float {
    val index = old.indexOfFirst { y >= it.top && y < it.bottom }
    if (index < 0 || index >= new.size) return y
    val before = old[index]
    val after = new[index]
    if (before.timedHeight > 0f && after.timedHeight > 0f &&
        y in before.timedTop..(before.timedTop + before.timedHeight)
    ) {
        return after.timedTop + (y - before.timedTop) / before.timedHeight * after.timedHeight
    }
    val span = before.bottom - before.top
    val within = if (span <= 0f) 0f else (y - before.top) / span
    return after.top + within * (after.bottom - after.top)
}
