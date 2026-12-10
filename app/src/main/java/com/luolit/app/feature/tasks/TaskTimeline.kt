package com.luolit.app.feature.tasks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.model.ScheduledTask
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.picker.MochiDate
import ui.feice.mochi.picker.MochiDateField
import ui.feice.mochi.picker.toLocalDate
import ui.feice.mochi.theme.MochiTheme
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

@Composable
internal fun TaskTimeline(
    tasks: List<ScheduledTask>,
    selectedDay: Long,
    today: Long,
    onSelectDay: (Long) -> Unit,
) {
    val groups = remember(tasks) { timelineGroups(tasks) }
    var leftDay by rememberSaveable { mutableDoubleStateOf(mondayOf(selectedDay).toDouble()) }
    var top by rememberSaveable { mutableFloatStateOf(0f) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    val lanes = remember(groups, zoom) { layoutTimeline(groups, zoom) }

    MochiListSection(header = "分组排期") {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp)) {
            val axisWidth = if (maxWidth >= 580.dp) 128f else 80f
            val chartWidth = (maxWidth.value - axisWidth).coerceAtLeast(1f)
            val dayWidth = timelineDayWidth(chartWidth, zoom)
            val contentHeight = lanes.lastOrNull()?.bottom ?: 0f
            val bodyHeight = contentHeight.coerceIn(94f, if (maxWidth >= 580.dp) 286f else 234f)
            val maxTop = (contentHeight - bodyHeight).coerceAtLeast(0f)
            val visibleTop = top.coerceIn(0f, maxTop)
            val scheme = MochiTheme.colorScheme

            fun navigateTo(day: Long) {
                onSelectDay(day)
                val span = chartWidth / dayWidth
                leftDay = if (span >= 7) mondayOf(day).toDouble() else day + .5 - span / 2
            }

            LaunchedEffect(selectedDay) {
                if (selectedDay + 1 <= leftDay || selectedDay >= leftDay + chartWidth / dayWidth) {
                    navigateTo(selectedDay)
                }
            }

            val transform: (Float, Offset, Offset) -> Unit = { factor, delta, focus ->
                val nextZoom = (zoom * factor).coerceIn(MinimumTimelineZoom, MaximumTimelineZoom)
                val oldDayWidth = timelineDayWidth(chartWidth, zoom)
                val nextDayWidth = timelineDayWidth(chartWidth, nextZoom)
                val x = (focus.x - axisWidth).coerceIn(0f, chartWidth)
                val y = (focus.y - HeaderHeight).coerceIn(0f, bodyHeight)
                val anchorDay = leftDay + x.toDouble() / oldDayWidth
                leftDay = (anchorDay - (x + delta.x).toDouble() / nextDayWidth)
                    .coerceIn(MinimumDay, MaximumDay - chartWidth / nextDayWidth)

                val nextLanes = if (nextZoom == zoom) lanes else layoutTimeline(groups, nextZoom)
                val nextHeight = nextLanes.lastOrNull()?.bottom ?: 0f
                top = (timelineAnchorY(lanes, nextLanes, visibleTop + y) - y - delta.y)
                    .coerceIn(0f, (nextHeight - bodyHeight).coerceAtLeast(0f))
                zoom = nextZoom
            }
            val center = Offset(axisWidth + chartWidth / 2, HeaderHeight + bodyHeight / 2)

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TimelineButton("往前一周", icon = LitIcons.ChevronBack) {
                        navigateTo(selectedDay - 7)
                    }
                    MochiDateField(
                        date = MochiDate.fromLocalDate(LocalDate.ofEpochDay(selectedDay)),
                        onDateChange = { navigateTo(it.toLocalDate().toEpochDay()) },
                        format = { "${it.month}/${it.day}" },
                    )
                    TimelineButton("往后一周", icon = LitIcons.ChevronBack, reverse = true) {
                        navigateTo(selectedDay + 7)
                    }
                    Box(Modifier.weight(1f))
                    TimelineButton("今天", text = "今天") { navigateTo(today) }
                    TimelineButton("缩小排期", text = "−", enabled = zoom > MinimumTimelineZoom) {
                        transform(1 / 1.5f, Offset.Zero, center)
                    }
                    TimelineButton("放大排期", text = "+", enabled = zoom < MaximumTimelineZoom) {
                        transform(1.5f, Offset.Zero, center)
                    }
                }

                val dates = floor(leftDay).toLong() until ceil(leftDay + chartWidth / dayWidth).toLong()
                val chartLanes = lanes.filter { it.bottom > visibleTop && it.top < visibleTop + bodyHeight }
                val palette = listOf(scheme.primary, scheme.tertiary, scheme.secondary)
                Box(
                    Modifier.fillMaxWidth().height((HeaderHeight + bodyHeight).dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(scheme.surfaceContainerHigh)
                        .timelineGestures(axisWidth, transform, allowVerticalPan = maxTop > 0),
                ) {
                    Box(
                        Modifier.offset(x = axisWidth.dp).width(chartWidth.dp).fillMaxSize().clipToBounds(),
                    ) {
                        TimelineGrid(dates, chartLanes, leftDay, visibleTop, dayWidth, selectedDay, today)
                        dates.forEach { day ->
                            val start = ((day - leftDay) * dayWidth).toFloat()
                            val left = start.coerceAtLeast(0f)
                            val width = minOf(start + dayWidth, chartWidth) - left
                            if (width > 2) {
                                val date = LocalDate.ofEpochDay(day)
                                val label = if (dayWidth >= 37) "${date.monthValue}/${date.dayOfMonth}" else date.dayOfMonth.toString()
                                Box(
                                    Modifier.offset(x = left.dp).width(width.dp).height(HeaderHeight.dp)
                                        .selectable(day == selectedDay, role = Role.Tab, onClick = { onSelectDay(day) })
                                        .semantics { contentDescription = "${date.monthValue}月${date.dayOfMonth}日" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (width >= (if (dayWidth >= 37) 33 else 20)) {
                                        Text(
                                            label,
                                            style = MochiTheme.textStyles.labelMedium,
                                            color = if (day == selectedDay) scheme.primary else scheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                        Box(Modifier.offset(y = HeaderHeight.dp).fillMaxWidth().height(bodyHeight.dp).clipToBounds()) {
                            chartLanes.forEach { lane ->
                                val color = palette[Math.floorMod(lane.name.hashCode(), palette.size)]
                                lane.bars.forEach { bar ->
                                    val task = bar.task.task
                                    if (task.overlaps(dates.first, dates.last)) {
                                        TimelineSegment(
                                            task, color, bar.top - visibleTop, zoom, leftDay, dayWidth,
                                            chartWidth, selectedDay, onSelectDay,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Box(Modifier.width(axisWidth.dp).fillMaxSize().background(scheme.surfaceContainerHigh)) {
                        Text(
                            "类型 / 时间",
                            modifier = Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 8.dp),
                            style = MochiTheme.textStyles.labelMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Box(Modifier.offset(y = HeaderHeight.dp).fillMaxWidth().height(bodyHeight.dp).clipToBounds()) {
                            chartLanes.forEach { lane ->
                                LaneLabels(lane, visibleTop, axisWidth, palette[Math.floorMod(lane.name.hashCode(), palette.size)])
                            }
                        }
                    }
                }
                if (tasks.none { it.overlaps(dates.first, dates.last) }) {
                    Text("当前日期范围暂无排期", style = MochiTheme.textStyles.footnote, color = scheme.onSurfaceVariant)
                }
                Text(
                    "双指缩放，拖动查看 · ${(zoom * 100).roundToInt()}%",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TimelineGrid(
    dates: LongRange,
    lanes: List<TimelineLane>,
    leftDay: Double,
    top: Float,
    dayWidth: Float,
    selectedDay: Long,
    today: Long,
) {
    val scheme = MochiTheme.colorScheme
    Canvas(Modifier.fillMaxSize()) {
        val header = HeaderHeight.dp.toPx()
        val column = dayWidth.dp.toPx()
        val selectedX = ((selectedDay - leftDay) * column).toFloat()
        drawRect(scheme.primary.copy(alpha = .09f), Offset(selectedX, 0f), Size(column, size.height))
        for (day in dates) {
            val x = ((day - leftDay) * column).toFloat()
            drawLine(scheme.outlineVariant.copy(alpha = .6f), Offset(x, 0f), Offset(x, size.height))
        }
        val todayX = ((today - leftDay) * column).toFloat()
        drawLine(scheme.primary.copy(alpha = .8f), Offset(todayX, 0f), Offset(todayX, size.height), 1.5.dp.toPx())
        drawLine(scheme.outlineVariant, Offset(0f, header), Offset(size.width, header))
        for (lane in lanes) {
            val bottom = header + (lane.bottom - top).dp.toPx()
            if (bottom in header..size.height) {
                drawLine(scheme.outlineVariant, Offset(0f, bottom), Offset(size.width, bottom))
            }
            timelineTimeStep(lane.timedHeight)?.let { step ->
                for (minute in 0 until 1440 step step) {
                    val y = header + (lane.timeAt(minute) - top).dp.toPx()
                    if (y in header..size.height) {
                        drawLine(scheme.outlineVariant.copy(alpha = .45f), Offset(0f, y), Offset(size.width, y))
                    }
                }
            }
        }
    }
}

@Composable
private fun LaneLabels(lane: TimelineLane, top: Float, width: Float, color: Color) {
    val textColor = MochiTheme.colorScheme.onSurfaceVariant
    val labelTop = (lane.top - top).coerceAtLeast(0f) + 6
    val showLabel = lane.bottom - top >= labelTop + 16
    if (showLabel) {
        Text(
            lane.name.ifEmpty { "未分类" },
            Modifier.offset(y = labelTop.dp).width((width - 10).dp).padding(start = 8.dp, end = 4.dp),
            style = MochiTheme.textStyles.labelMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    val step = timelineTimeStep(lane.timedHeight) ?: return
    for (minute in 0 until 1440 step step) {
        val offset = lane.timeAt(minute) - top - 7
        if (offset >= 0 && (!showLabel || offset >= labelTop + 17)) {
            Box(Modifier.offset(y = offset.dp).width(width.dp).padding(end = 8.dp), contentAlignment = Alignment.CenterEnd) {
                Text(
                    String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60),
                    style = MochiTheme.textStyles.labelSmall,
                    color = textColor,
                )
            }
        }
    }
}

@Composable
private fun TimelineSegment(
    task: ScheduledTask,
    color: Color,
    y: Float,
    zoom: Float,
    leftDay: Double,
    dayWidth: Float,
    graphWidth: Float,
    selectedDay: Long,
    onSelectDay: (Long) -> Unit,
) {
    val left = (((task.startDay - leftDay) * dayWidth).toFloat() + 2).coerceIn(0f, graphWidth)
    val right = (((task.endDay + 1 - leftDay) * dayWidth).toFloat() - 2).coerceIn(0f, graphWidth)
    val width = right - left
    if (width <= 1) return
    val action by rememberUpdatedState(onSelectDay)
    val foreground = MochiTheme.colorScheme.onSurface
    val barHeight = timelineBarHeight(zoom)
    Box(
        Modifier.offset(x = left.dp, y = y.dp).width(width.dp).height(barHeight.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(color.copy(alpha = .35f))
            .pointerInput(leftDay, dayWidth, left, task.id) {
                detectTapGestures { position ->
                    val day = floor(leftDay + (left + position.x / density) / dayWidth).toLong()
                    action(day.coerceIn(task.startDay, task.endDay))
                }
            }
            .semantics {
                contentDescription = listOf(task.name, task.time.ifBlank { "全天" }).joinToString("，")
                onClick {
                    action(selectedDay.coerceIn(task.startDay, task.endDay))
                    true
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            for (day in task.completedDays) {
                val start = (((day - leftDay) * dayWidth).toFloat() - left).dp.toPx()
                val end = (start + dayWidth.dp.toPx()).coerceAtMost(size.width)
                val x = start.coerceAtLeast(0f)
                if (end > x) {
                    drawRect(color.copy(alpha = .82f), Offset(x, 0f), Size(end - x, size.height))
                }
            }
        }
        if (width >= 45 && barHeight >= 14) {
            val label = if (zoom >= 2 && task.time.isNotEmpty()) "${task.time}  ${task.name}" else task.name
            Text(
                label, Modifier.padding(horizontal = 5.dp), style = MochiTheme.textStyles.labelSmall,
                color = foreground, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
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
    return pointerInput(axisWidth) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var pinching = false
            var panMode = 0
            var movement = Offset.Zero
            val slop = viewConfiguration.touchSlop
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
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
                    if (pointer.isConsumed) break
                    val delta = pointer.positionChange()
                    movement += delta
                    if (panMode == 0 && movement.getDistance() > slop) {
                        if (abs(movement.x) > abs(movement.y)) {
                            panMode = 1
                        } else if (canPanVertically && down.position.x < axisWidth * density) {
                            panMode = 2
                        } else {
                            break
                        }
                    }
                    if (panMode != 0 && delta != Offset.Zero) {
                        val pan = if (panMode == 1) Offset(delta.x, 0f) else Offset(0f, delta.y)
                        currentTransform(1f, pan / density, pointer.position / density)
                        pointer.consume()
                    }
                }
            } while (event.changes.any { it.pressed })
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
    onClick: () -> Unit,
) {
    MochiButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.semantics { contentDescription = label },
        style = MochiButtonStyle.Text,
        minHeight = 42.dp,
        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 5.dp),
    ) {
        if (icon != null) {
            LitIcon(icon, modifier = Modifier.rotate(if (reverse) 180f else 0f), size = 17.dp)
        } else if (text != null) {
            Text(text)
        }
    }
}

private fun mondayOf(day: Long): Long = day - (LocalDate.ofEpochDay(day).dayOfWeek.value - 1)

private const val HeaderHeight = 34f
private val MinimumDay = LocalDate.of(1900, 1, 1).toEpochDay().toDouble()
private val MaximumDay = LocalDate.of(2101, 1, 1).toEpochDay().toDouble()
