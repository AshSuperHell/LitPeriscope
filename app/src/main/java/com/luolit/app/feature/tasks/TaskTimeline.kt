package com.luolit.app.feature.tasks

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.theme.CoursePalette
import com.luolit.app.model.ScheduledTask
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay
import androidx.compose.runtime.produceState
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * 分组排期图。
 *
 * 横轴是日期，纵轴共享同一根时刻轴。类型通过卡片颜色区分。
 *
 * 排期模式下可以点卡片编辑、横拖换日期与顺序。
 */
@Composable
internal fun TaskTimeline(
    tasks: List<ScheduledTask>,
    selectedDay: Long,
    today: Long,
    editable: Boolean,
    onSelectDay: (Long) -> Unit,
    onOpenTask: (ScheduledTask, Long) -> Unit,
    onMoveTask: (ScheduledTask, Long, Long, Float) -> Unit,
) {
    var leftDay by rememberSaveable { mutableDoubleStateOf(mondayOf(selectedDay).toDouble()) }
    var top by rememberSaveable { mutableFloatStateOf(0f) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var previewYear by rememberSaveable { mutableStateOf<Int?>(null) }

    /*
     * 「现在」这根线要自己走，不能只在重组时取一次时间。
     *
     * 对齐到整分钟再睡到下一分钟：线每次跳一整分钟，不会出现毫秒抖动导致的
     * 反复重组；同时最多延迟 1 秒就跨过分钟边界，肉眼看是连续移动。
     */
    val nowAbs by produceState(initialValue = nowAbsMinute()) {
        while (true) {
            val now = LocalDateTime.now()
            val nextMinute = now.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
            delay(ChronoUnit.MILLIS.between(now, nextMinute).coerceAtLeast(200L))
            value = nowAbsMinute()
        }
    }

    val textMeasurer = rememberTextMeasurer()
    val tickStyle = MochiTheme.textStyles.labelSmall.copy(fontFeatureSettings = "tnum")
    val allDayStyle = MochiTheme.textStyles.labelMedium
    val tickSize = remember(textMeasurer, tickStyle) { textMeasurer.measure("00:00", style = tickStyle).size }
    val allDaySize = remember(textMeasurer, allDayStyle) { textMeasurer.measure("全天", style = allDayStyle).size }
    val (labelsWidth, tickHalfHeight) = with(LocalDensity.current) {
        val width = (maxOf(tickSize.width, allDaySize.width).toDp() + AxisLabelPadding * 2).coerceAtLeast(48.dp)
        width.value to tickSize.height.toDp().value / 2f
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 580.dp
        val viewport = TimelineViewport(maxWidth.value, zoom, labelsWidth)
        val axisWidth = viewport.axisWidth
        val chartWidth = viewport.chartWidth
        val dayWidth = viewport.dayWidth
        val coarse = viewport.coarse
        // 粗视图要把连续同日的段合成一条，否则一个「每天 8 点」的任务会在屏幕上出现七次
        val window = visibleTaskDays(leftDay, chartWidth / dayWidth)
        val groups = remember(tasks, coarse, window) { timelineGroups(tasks, coarse, shared = true, window = window) }
        val scheme = MochiTheme.colorScheme
        val taskColors = remember(tasks, scheme.isDark) {
            tasks.mapIndexed { index, task ->
                task.id to (task.colorArgb?.let { Color(it) } ?: CoursePalette.tint(index, scheme.isDark))
            }.toMap()
        }
        val lanes = remember(groups, coarse, zoom) { layoutTimeline(groups, coarse, zoom) }
        val contentHeight = lanes.lastOrNull()?.bottom ?: 0f
        val maxBodyHeight = if (wide) 380f else 300f
        val bodyHeight = contentHeight.coerceIn(120f, maxBodyHeight)
        val maxTop = (contentHeight - bodyHeight).coerceAtLeast(0f)
        val visibleTop = top.coerceIn(0f, maxTop)

        fun navigateTo(day: Long) {
            onSelectDay(day)
            val span = chartWidth / dayWidth
            leftDay = if (span >= 7) mondayOf(day).toDouble() else day + .5 - span / 2
        }

        LaunchedEffect(selectedDay, maxWidth, labelsWidth) {
            if (selectedDay + 1 <= leftDay || selectedDay >= leftDay + chartWidth / dayWidth) {
                navigateTo(selectedDay)
            }
        }

        val transform: (Float, Offset, Offset) -> Unit = { factor, delta, focus ->
            val previous = TimelineViewport(maxWidth.value, zoom, labelsWidth)
            val nextZoom = (zoom * factor).coerceIn(MinimumTimelineZoom, MaximumTimelineZoom)
            val next = TimelineViewport(maxWidth.value, nextZoom, labelsWidth)
            val y = (focus.y - HeaderHeight).coerceIn(0f, bodyHeight)
            val anchorDay = leftDay + previous.chartX(focus.x).toDouble() / previous.dayWidth
            leftDay = (anchorDay - (next.chartX(focus.x) + delta.x).toDouble() / next.dayWidth)
                .coerceIn(MinimumDay, MaximumDay - next.chartWidth / next.dayWidth)
            val nextCoarse = next.coarse
            val nextWindow = visibleTaskDays(leftDay, next.chartWidth / next.dayWidth)
            val nextLanes = if (nextZoom == zoom && nextWindow == window) {
                lanes
            } else {
                val nextGroups = if (nextCoarse == coarse && nextWindow == window) groups else {
                    timelineGroups(tasks, nextCoarse, shared = true, window = nextWindow)
                }
                layoutTimeline(nextGroups, nextCoarse, nextZoom)
            }
            val nextHeight = nextLanes.lastOrNull()?.bottom ?: 0f
            val nextMaxTop = (nextHeight - nextHeight.coerceIn(120f, maxBodyHeight)).coerceAtLeast(0f)
            top = (timelineAnchorY(lanes, nextLanes, visibleTop + y) - y - delta.y).coerceIn(0f, nextMaxTop)
            zoom = nextZoom
        }
        val viewingYear = previewYear

        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (viewingYear != null) {
                    TimelineButton("上一年", icon = LitIcons.ChevronBack, enabled = viewingYear > TaskFirstDate.year) {
                        previewYear = viewingYear - 1
                    }
                    TaskDateField(
                        day = LocalDate.ofEpochDay(selectedDay).withYear(viewingYear).toEpochDay(),
                        modifier = Modifier.semantics { contentDescription = "年览日期" },
                        format = { "${it.year}年" },
                    ) { day ->
                        previewYear = LocalDate.ofEpochDay(day).year
                        navigateTo(day)
                    }
                    TimelineButton("下一年", icon = LitIcons.ChevronBack, reverse = true, enabled = viewingYear < TaskLastDate.year) {
                        previewYear = viewingYear + 1
                    }
                } else {
                    TimelineButton("往前一周", icon = LitIcons.ChevronBack) {
                        navigateTo(selectedDay - 7)
                    }
                    TaskDateField(
                        day = selectedDay,
                        modifier = Modifier.semantics { contentDescription = "排期日期" },
                        format = { "${it.month}/${it.day}" },
                        onDayChange = ::navigateTo,
                    )
                    TimelineButton("往后一周", icon = LitIcons.ChevronBack, reverse = true) {
                        navigateTo(selectedDay + 7)
                    }
                }
                Box(Modifier.weight(1f))
                TimelineButton("定位到今天", icon = LitIcons.Pin) {
                    previewYear = null
                    navigateTo(today)
                }
                TimelineButton("当日视图", text = "当日") {
                    previewYear = null
                    // 横向显示完整的一天。
                    zoom = 7f
                    top = 0f
                    leftDay = selectedDay.toDouble()
                }
                TimelineButton("适配整周", text = "周") {
                    previewYear = null
                    zoom = 1f
                    top = 0f
                    leftDay = mondayOf(selectedDay).toDouble()
                }
                TimelineButton("年视图", text = "年", selected = viewingYear != null) {
                    previewYear = if (viewingYear == null) {
                        LocalDate.ofEpochDay(selectedDay).year.coerceIn(TaskFirstDate.year, TaskLastDate.year)
                    } else null
                }
            }

            if (viewingYear != null) {
                TaskYearPreview(viewingYear, tasks, selectedDay, today) { date ->
                    previewYear = null
                    zoom = 1f
                    top = 0f
                    leftDay = mondayOf(date).toDouble()
                    onSelectDay(date)
                }
            } else Box(
                Modifier.fillMaxWidth().height((HeaderHeight + bodyHeight).dp)
                    .timelineGestures(axisWidth, transform, allowVerticalPan = maxTop > 0),
            ) {
                Box(
                    Modifier.offset(x = axisWidth.dp).width(chartWidth.dp).fillMaxSize().clipToBounds(),
                ) {
                    TimelineGrid(
                        leftDay, visibleTop, dayWidth, chartWidth, selectedDay, today, lanes, nowAbs,
                    )
                    TimelineDateHeader(leftDay, dayWidth, chartWidth, selectedDay, today, onSelectDay)
                    Box(Modifier.offset(y = HeaderHeight.dp).fillMaxWidth().height(bodyHeight.dp).clipToBounds()) {
                        lanes.forEach { lane ->
                            lane.bars.forEach { bar ->
                                val segment = bar.segment
                                key(segment.task.id, segment.fromDay, segment.toDay) {
                                    TimelineBarView(
                                        bar = bar,
                                        lane = lane,
                                        color = taskColors.getValue(segment.task.id),
                                        active = bar.timeTop?.let { cardTop ->
                                            val nowDay = Math.floorDiv(nowAbs, 1440).toLong()
                                            val nowY = lane.timeAt(Math.floorMod(nowAbs, 1440))
                                            nowDay in segment.fromDay..segment.toDay && nowY >= cardTop &&
                                                nowY < cardTop + bar.height
                                        } == true,
                                        visibleTop = visibleTop,
                                        leftDay = leftDay,
                                        dayWidth = dayWidth,
                                        graphWidth = chartWidth,
                                        editable = editable,
                                        onOpenTask = onOpenTask,
                                        onMoveTask = onMoveTask,
                                    )
                                }
                            }
                        }
                    }
                }
                if (!coarse) TimelineLabels(lanes, visibleTop, axisWidth, bodyHeight, tickStyle, tickHalfHeight)
            }
        }
    }
}

@Composable
private fun TimelineLabels(
    lanes: List<TimelineLane>,
    top: Float,
    width: Float,
    height: Float,
    tickStyle: TextStyle,
    tickHalfHeight: Float,
) {
    val scheme = MochiTheme.colorScheme
    Box(Modifier.offset(y = HeaderHeight.dp).width(width.dp).height(height.dp).clipToBounds()) {
        lanes.forEach { lane ->
            val y = lane.top - top
            val bottom = lane.bottom - top
            if (bottom <= 0f || y >= height) return@forEach
            val labelY = y + 6f
            if (lane.allDayRows > 0 && labelY >= 0f && labelY < height) {
                Text(
                    "全天",
                    Modifier.offset(y = labelY.dp).padding(horizontal = AxisLabelPadding),
                    style = MochiTheme.textStyles.labelMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (lane.timedHeight > 0f) {
                for (minute in 0 until 1440 step timelineVerticalTickMinutes(lane.timedHeight)) {
                    val tickY = lane.timeAt(minute) - top
                    if (tickY in tickHalfHeight..(height - tickHalfHeight)) {
                        Text(
                            ScheduledTask.formatMinute(minute),
                            Modifier.align(Alignment.TopEnd).offset(y = (tickY - tickHalfHeight).dp).padding(end = AxisLabelPadding),
                            style = tickStyle,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineDateHeader(
    leftDay: Double,
    dayWidth: Float,
    visibleWidth: Float,
    selectedDay: Long,
    today: Long,
    onSelectDay: (Long) -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    for (day in floor(leftDay).toLong() until ceil(leftDay + visibleWidth / dayWidth).toLong()) {
        val rawX = ((day - leftDay) * dayWidth).toFloat()
        val x = rawX.coerceAtLeast(0f)
        val width = minOf(visibleWidth, rawX + dayWidth) - x
        if (width < 16f) continue
        val date = LocalDate.ofEpochDay(day)
        Box(
            Modifier.offset(x = x.dp).width(width.dp).height(HeaderHeight.dp)
                .semantics { contentDescription = "${date.monthValue}月${date.dayOfMonth}日" }
                .clickable { onSelectDay(day) },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (width >= 38f) "${date.monthValue}/${date.dayOfMonth}" else date.dayOfMonth.toString(),
                style = MochiTheme.textStyles.labelMedium.let {
                    if (day == today || day == selectedDay) it.copy(fontWeight = FontWeight.Bold) else it
                },
                color = if (day == selectedDay) scheme.primary else scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TimelineGrid(
    leftDay: Double,
    top: Float,
    dayWidth: Float,
    chartWidth: Float,
    selectedDay: Long,
    today: Long,
    lanes: List<TimelineLane>,
    nowAbs: Int,
) {
    val scheme = MochiTheme.colorScheme
    Canvas(Modifier.fillMaxSize()) {
        val header = HeaderHeight.dp.toPx()
        val dayPx = dayWidth.dp.toPx()
        val chartPx = chartWidth.dp.toPx()
        val selectedX = ((selectedDay - leftDay) * dayPx).toFloat()
        drawRect(scheme.primary.copy(alpha = .09f), Offset(selectedX, 0f), Size(dayPx, size.height))

        // 日期列边界。
        val startDay = floor(leftDay).toLong()
        val endDay = ceil(leftDay + chartWidth / dayWidth).toLong()
        var day = startDay
        while (day <= endDay) {
            val x = ((day - leftDay) * dayPx).toFloat()
            drawLine(scheme.outlineVariant.copy(alpha = .55f), Offset(x, 0f), Offset(x, size.height))
            day++
        }
        val todayX = ((today - leftDay) * dayPx).toFloat()
        drawLine(scheme.primary.copy(alpha = .35f), Offset(todayX, 0f), Offset(todayX, size.height), 1.dp.toPx())
        val nowDayX = ((Math.floorDiv(nowAbs, 1440) - leftDay) * dayPx).toFloat()
        val nowStart = nowDayX.coerceAtLeast(0f)
        val nowEnd = (nowDayX + dayPx).coerceAtMost(chartPx)

        drawLine(scheme.outlineVariant, Offset(0f, header), Offset(size.width, header))
        for (lane in lanes) {
            val bottom = header + (lane.bottom - top).dp.toPx()
            if (bottom in header..size.height) {
                drawLine(scheme.outlineVariant, Offset(0f, bottom), Offset(size.width, bottom))
            }
            if (lane.timedHeight > 0f) {
                for (minute in 0 until 1440 step timelineVerticalTickMinutes(lane.timedHeight)) {
                    val y = header + (lane.timeAt(minute) - top).dp.toPx()
                    if (y in header..size.height) {
                        drawLine(scheme.outlineVariant.copy(alpha = .35f), Offset(0f, y), Offset(size.width, y))
                    }
                }
                val nowY = header + (lane.timeAt(Math.floorMod(nowAbs, 1440)) - top).dp.toPx()
                if (nowEnd > nowStart && nowY in header..size.height) {
                    drawLine(scheme.error.copy(alpha = .8f), Offset(nowStart, nowY), Offset(nowEnd, nowY), 1.5.dp.toPx())
                }
            }
        }
    }
}

/**
 * 一条横向的条。
 *
 * 文字：够宽 → 名称 + 时段；只够放名称 → 名称；再窄就不画字，点开看详情。
 */
@Composable
private fun TimelineBarView(
    bar: TimelineBar,
    lane: TimelineLane,
    color: Color,
    active: Boolean,
    visibleTop: Float,
    leftDay: Double,
    dayWidth: Float,
    graphWidth: Float,
    editable: Boolean,
    onOpenTask: (ScheduledTask, Long) -> Unit,
    onMoveTask: (ScheduledTask, Long, Long, Float) -> Unit,
) {
    val segment = bar.segment
    val task = segment.task
    val detailed = bar.timeTop != null
    val columnWidth = dayWidth / bar.columnCount
    val rawX = ((segment.fromDay - leftDay) * dayWidth).toFloat() + bar.column * columnWidth
    val rawWidth = if (detailed) columnWidth else (segment.toDay - segment.fromDay + 1) * dayWidth
    val inset = minOf(3f, rawWidth / 6)
    /*
     * 跨出视野的条必须裁剪，不能整根丢弃。
     *
     * 一个从 8 号排到 15 号的全天任务，在「日」视图下起点在屏幕左边几万 dp 外，
     * 按原样 `x + width < 0` 判越界会把它彻底判死 —— 用户只看到学习带空了。
     */
    val x = (rawX + inset).coerceAtLeast(0f)
    val width = (rawX + rawWidth - inset).coerceAtMost(graphWidth) - x
    if (width <= 0f) return
    val y = lane.barTop(bar) - visibleTop
    if (y + bar.height < 0f) return

    val timeLabel = segment.slot.label
    val doneDays = remember(segment.fromDay, segment.toDay, task.completedDays) {
        task.completedDays.filter { it in segment.fromDay..segment.toDay }
    }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var draggedDay by remember { mutableStateOf<Long?>(null) }
    val currentOpenTask by rememberUpdatedState(onOpenTask)
    val currentMoveTask by rememberUpdatedState(onMoveTask)
    val gestureModifier = if (editable) Modifier.pointerInput(task, segment.fromDay, segment.toDay, leftDay, dayWidth, x) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val tapDeadline = SystemClock.uptimeMillis() + viewConfiguration.longPressTimeoutMillis
            fun dayAt(offsetX: Float): Long =
                floor(leftDay + (x + offsetX / density) / dayWidth)
                    .toLong().coerceIn(segment.fromDay, segment.toDay)

            val from = dayAt(down.position.x)
            val slop = viewConfiguration.touchSlop
            var dragging = false
            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || change.isConsumed || event.changes.count { it.pressed } > 1) break
                    if (change.changedToUp()) {
                        if (SystemClock.uptimeMillis() < tapDeadline) {
                            change.consume()
                            currentOpenTask(task, from)
                        }
                        break
                    }
                    val movement = change.position - down.position
                    if (movement.getDistance() > slop) {
                        if (abs(movement.x) > abs(movement.y)) {
                            dragging = true
                            draggedDay = from
                            dragOffset = movement.x
                            change.consume()
                        }
                        break
                    }
                }
            }
            if (dragging) {
                try {
                    val finished = drag(down.id) { change ->
                        dragOffset += change.positionChange().x
                        change.consume()
                    }
                    if (finished) {
                        val target = leftDay + (x + (down.position.x + dragOffset) / density) / dayWidth
                        val to = floor(target).toLong()
                        if (to in MinimumDay.toLong() until MaximumDay.toLong()) {
                            currentMoveTask(task, from, to, (target - to).toFloat())
                        }
                    }
                } finally {
                    dragOffset = 0f
                    draggedDay = null
                }
            }
        }
    } else Modifier

    val days = segment.fromDay..segment.toDay
    val slices = draggedDay?.let { day ->
        timelineDragSlices(days, day, x, width, ((day - leftDay) * dayWidth).toFloat(), dayWidth)
    } ?: listOf(TimelineDragSlice(days, x, width))
    Box(
        Modifier.offset(x = x.dp, y = y.dp).width(width.dp).height(bar.height.dp)
            .then(gestureModifier)
            .zIndex(if (draggedDay == null) 0f else 1f)
            .semantics {
                contentDescription = listOf(task.name, timeLabel).joinToString("，")
                if (doneDays.isNotEmpty()) {
                    stateDescription = if (segment.fromDay == segment.toDay) "已完成" else "已完成 ${doneDays.size} 天"
                }
                if (editable) {
                    onClick {
                        val day = floor(leftDay + (x + width / 2f) / dayWidth).toLong()
                        onOpenTask(task, day.coerceIn(segment.fromDay, segment.toDay))
                        true
                    }
                }
            },
    ) {
        slices.forEach { slice ->
            key(slice.days, slice.moving) {
                TimelineCard(
                    modifier = Modifier.offset(x = (slice.left - x).dp)
                        .zIndex(if (slice.moving) 1f else 0f)
                        .graphicsLayer { translationX = if (slice.moving) dragOffset else 0f },
                    slice = slice,
                    barHeight = bar.height,
                    name = task.name,
                    timeLabel = timeLabel,
                    doneDays = doneDays,
                    detailed = detailed,
                    color = color,
                    active = active,
                    leftDay = leftDay,
                    dayWidth = dayWidth,
                )
            }
        }
    }
}

@Composable
private fun TimelineCard(
    modifier: Modifier,
    slice: TimelineDragSlice,
    barHeight: Float,
    name: String,
    timeLabel: String,
    doneDays: List<Long>,
    detailed: Boolean,
    color: Color,
    active: Boolean,
    leftDay: Double,
    dayWidth: Float,
) {
    val x = slice.left
    val width = slice.width
    val checkmarks = doneDays.mapNotNull { day ->
        if (day !in slice.days) return@mapNotNull null
        val cellLeft = if (detailed) x else maxOf(x, ((day - leftDay) * dayWidth).toFloat())
        val cellRight = if (detailed) x + width else minOf(x + width, ((day + 1 - leftDay) * dayWidth).toFloat())
        val size = minOf(13f, barHeight - 3f, cellRight - cellLeft - 2f)
        if (size >= 5f) (cellRight - x - size - 1f) to size else null
    }
    val labelWidth = checkmarks.minOfOrNull { it.first } ?: width
    val scheme = MochiTheme.colorScheme
    val shape = RoundedCornerShape(4.dp)
    val fill by animateColorAsState(
        color.copy(alpha = if (active) .33f else .23f).compositeOver(scheme.surface),
        animationSpec = tween(180),
        label = "任务卡片背景",
    )
    val brightOutline = if (abs(color.luminance() - scheme.surface.luminance()) < .20f) {
        lerp(color, scheme.primary, .70f)
    } else color
    val outline by animateColorAsState(
        if (active || slice.moving) brightOutline else Color.Transparent,
        animationSpec = tween(180),
        label = "任务描边",
    )
    Box(
        modifier.width(width.dp).height(barHeight.dp).clip(shape).background(fill).border(1.5.dp, outline, shape),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (labelWidth >= 28) {
            Column(Modifier.width(labelWidth.dp).padding(horizontal = 4.dp)) {
                Text(name, style = MochiTheme.textStyles.labelSmall, color = scheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detailed && labelWidth >= 48 && barHeight >= 36) {
                    Text(timeLabel, style = MochiTheme.textStyles.labelSmall, color = scheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        checkmarks.forEach { (left, size) ->
            LitIcon(LitIcons.Checkmark, modifier = Modifier.align(Alignment.CenterStart).offset(x = left.dp),
                tint = scheme.onSurface, size = size.dp)
        }
    }
}
@Composable
private fun Modifier.timelineGestures(
    axisWidth: Float,
    transform: (Float, Offset, Offset) -> Unit,
    allowVerticalPan: Boolean,
): Modifier {
    val currentTransform by rememberUpdatedState(transform)
    val canPanVertically by rememberUpdatedState(allowVerticalPan)
    val currentAxisWidth by rememberUpdatedState(axisWidth)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var pinching = false
            var panMode = 0
            var movement = Offset.Zero
            val slop = viewConfiguration.touchSlop
            var lastEvent = down
            while (lastEvent.pressed) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                lastEvent = event.changes.first()
                if (event.changes.count { it.pressed } >= 2) {
                    pinching = true
                    val focus = event.calculateCentroid(useCurrent = false)
                    if (focus != Offset.Unspecified) {
                        currentTransform(event.calculateZoom(), event.calculatePan() / density, focus / density)
                    }
                    event.changes.forEach { it.consume() }
                } else if (pinching) {
                    event.changes.forEach { it.consume() }
                } else {
                    val pointer = awaitPointerEvent(PointerEventPass.Main).changes.first()
                    if (pointer.isConsumed || panMode < 0) continue
                    val delta = pointer.positionChange()
                    movement += delta
                    if (panMode == 0 && movement.getDistance() > slop) {
                        panMode = when {
                            abs(movement.x) > abs(movement.y) -> 1
                            canPanVertically && (currentAxisWidth == 0f || down.position.x < currentAxisWidth * density) -> 2
                            else -> -1
                        }
                    }
                    if (panMode > 0 && delta != Offset.Zero) {
                        val pan = if (panMode == 1) Offset(delta.x, 0f) else Offset(0f, delta.y)
                        currentTransform(1f, pan / density, pointer.position / density)
                        pointer.consume()
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineButton(
    label: String,
    text: String? = null,
    icon: String? = null,
    reverse: Boolean = false,
    enabled: Boolean = true,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    MochiButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.semantics {
            contentDescription = label
            if (selected) this.selected = true
        },
        style = if (selected) MochiButtonStyle.Tonal else MochiButtonStyle.Text,
        minHeight = 42.dp,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
    ) {
        if (icon != null) {
            LitIcon(icon, modifier = Modifier.rotate(if (reverse) 180f else 0f), size = 17.dp)
        } else if (text != null) {
            Text(text)
        }
    }
}

private fun visibleTaskDays(leftDay: Double, span: Float): LongRange =
    (floor(leftDay).toLong() - 1)..(ceil(leftDay + span).toLong() + 1)

private fun mondayOf(day: Long): Long = day - (LocalDate.ofEpochDay(day).dayOfWeek.value - 1)

/** 「现在」在整根横轴上的绝对分钟（从 epoch 第 0 天 0 点算起）。 */
private fun nowAbsMinute(): Int {
    val now = LocalDateTime.now()
    val day = now.toLocalDate().toEpochDay()
    return (day * 1440 + now.hour * 60 + now.minute).toInt()
}

private const val HeaderHeight = 34f
private val AxisLabelPadding = 6.dp
private val MinimumDay = TaskFirstDate.toEpochDay().toDouble()
private val MaximumDay = TaskLastDate.plusDays(1).toEpochDay().toDouble()
