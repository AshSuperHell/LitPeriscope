package com.luolit.app.feature.schedule

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ui.feice.mochi.anim.mochiReduceMotion
import ui.feice.mochi.anim.mochiSpring
import ui.feice.mochi.utils.MochiHapticProfile
import ui.feice.mochi.utils.rememberMochiHaptics


@Immutable
internal data class DayCursor(val week: Int, val day: Int)

@Stable
internal class DayCursorState {
    var cursor by mutableStateOf<DayCursor?>(null)
    val pendingWeeks = ArrayDeque<Int>()

    fun moveTo(to: DayCursor, from: DayCursor, onWeekSelected: (Int) -> Unit) {
        cursor = to
        if (to.week != from.week) {
            pendingWeeks.addLast(to.week)
            onWeekSelected(to.week)
        }
    }

    fun reset() {
        cursor = null
        pendingWeeks.clear()
    }
}

//通过 dragAnchor 把退出项与新进入项的进度隔离开：提交切换时退出项延续拖拽姿态，新进入项直接从 0f 优雅入场，避免 1 帧回弹闪烁。
@Stable
internal class DaySwipeState(private val scope: CoroutineScope) {
    val progress = Animatable(0f)
    var reduceMotion = false

    var isDragging by mutableStateOf(false)
        private set

    var dragAnchor by mutableStateOf<Any?>(null)
        private set

    private var job: Job? = null

    fun beginDrag(anchor: Any?) {
        job?.cancel()
        isDragging = true
        dragAnchor = anchor
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) { progress.snapTo(0f) }
    }

    fun dragTo(value: Float) {
        job?.cancel()
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) { progress.snapTo(value) }
    }

    fun release(committed: Boolean) {
        isDragging = false
        job?.cancel()
        job = scope.launch {
            if (committed && !reduceMotion) {
                delay(EXIT_CLEANUP_DELAY_MS)
                if (!isDragging) {
                    dragAnchor = null
                    progress.snapTo(0f)
                }
            } else {
                if (reduceMotion) {
                    progress.snapTo(0f)
                } else {
                    progress.animateTo(0f, RELEASE_BOUNCE_SPEC)
                }
                if (!isDragging) {
                    dragAnchor = null
                }
            }
        }
    }

    fun progressFor(itemKey: Any): Float = if (dragAnchor == itemKey) progress.value else 0f
}

@Composable
internal fun rememberDaySwipeState(): DaySwipeState {
    val scope = rememberCoroutineScope()
    return remember(scope) { DaySwipeState(scope) }
}

internal fun Modifier.scheduleStepSwipe(
    state: DaySwipeState,
    canPrevious: Boolean,
    canNext: Boolean,
    previousLabel: String,
    nextLabel: String,
    anchorKey: Any? = null,
    onStep: (Int) -> Unit,
): Modifier = composed {
    val latestCanPrevious by rememberUpdatedState(canPrevious)
    val latestCanNext by rememberUpdatedState(canNext)
    val latestAnchorKey by rememberUpdatedState(anchorKey)
    val latestOnStep by rememberUpdatedState(onStep)
    val haptics = rememberMochiHaptics(MochiHapticProfile.IosLike)
    val flingVelocityPx = with(LocalDensity.current) { STEP_FLING_VELOCITY.toPx() }
    val reduceMotion = mochiReduceMotion()
    SideEffect { state.reduceMotion = reduceMotion }

    this
        .semantics {
            customActions = buildList {
                if (canPrevious) add(CustomAccessibilityAction(previousLabel) { onStep(-1); true })
                if (canNext) add(CustomAccessibilityAction(nextLabel) { onStep(1); true })
            }
        }
        .pointerInput(state) {
            val tracker = VelocityTracker()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                tracker.resetTracking()
                tracker.addPointerInputChange(down)
                var verticalYielded = false
                var lockedChange: PointerInputChange? = null
                var initialTotalDx = 0f

                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                    if (!change.pressed || change.isConsumed) return@awaitEachGesture
                    tracker.addPointerInputChange(change)
                    val dx = change.position.x - down.position.x
                    val dy = change.position.y - down.position.y
                    when (decideWeekAxisLock(dx, dy, viewConfiguration.touchSlop, verticalYielded)) {
                        AxisLockDecision.Horizontal -> {
                            change.consume()
                            lockedChange = change
                            initialTotalDx = dx
                            break
                        }

                        AxisLockDecision.YieldVertical -> {
                            val finalEvent = awaitPointerEvent(PointerEventPass.Final)
                            val finalChange = finalEvent.changes.firstOrNull { it.id == down.id }
                            if (finalChange == null || !finalChange.pressed || finalChange.isConsumed) {
                                return@awaitEachGesture
                            }
                            verticalYielded = true
                        }

                        AxisLockDecision.Undecided -> Unit
                    }
                }

                val start = lockedChange
                val widthPx = size.width.toFloat()
                var totalDx = initialTotalDx
                var released = false
                var ended = false
                var armed = false
                state.beginDrag(latestAnchorKey)

                fun follow() {
                    val p = stepDragProgress(totalDx, widthPx, latestCanPrevious, latestCanNext)
                    val nowArmed = abs(p) >= 1f
                    if (nowArmed && !armed) haptics.threshold()
                    armed = nowArmed
                    state.dragTo(p)
                }

                try {
                    follow()
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == start.id } ?: break
                        if (!change.pressed) {
                            val stepX = change.positionChange().x
                            if (stepX != 0f) {
                                totalDx += stepX
                                tracker.addPointerInputChange(change)
                            }
                            released = true
                            break
                        }
                        if (change.isConsumed) break
                        totalDx += change.positionChange().x
                        tracker.addPointerInputChange(change)
                        change.consume()
                        follow()
                    }
                    val velocity = if (released) tracker.calculateVelocity().x else 0f
                    val delta = if (released) {
                        weekSwipeTargetOf(
                            dragPx = totalDx,
                            velocityPx = velocity,
                            widthPx = widthPx,
                            flingVelocityPx = flingVelocityPx,
                            canPrevious = latestCanPrevious,
                            canNext = latestCanNext,
                        )
                    } else {
                        0
                    }
                    ended = true
                    val committed = delta != 0
                    state.release(committed = committed)
                    if (committed) {
                        haptics.tick()
                        latestOnStep(delta)
                    }
                } finally {
                    if (!ended) state.release(committed = false)
                }
            }
        }
}

internal fun isDayVisible(day: ScheduleDayUi): Boolean =
    day.weekday in 1..5 || day.lessons.isNotEmpty() || day.isToday

internal fun visibleDayIndicesOf(days: List<ScheduleDayUi>): List<Int> =
    days.indices.filter { isDayVisible(days[it]) }.ifEmpty { days.indices.toList() }

internal fun defaultDayIndexOf(days: List<ScheduleDayUi>): Int {
    val today = days.indexOfFirst { it.isToday }
    if (today >= 0) return today
    return visibleDayIndicesOf(days).firstOrNull() ?: 0
}

internal fun resolveDayCursor(
    cursor: DayCursor?,
    weekIndex: Int,
    pages: List<ScheduleWeekPageUi>,
): DayCursor? {
    if (pages.isEmpty()) return null
    if (cursor == null) {
        val w = weekIndex.coerceIn(0, pages.lastIndex)
        return DayCursor(w, defaultDayIndexOf(pages[w].days))
    }
    val w = cursor.week.coerceIn(0, pages.lastIndex)
    val days = pages[w].days
    return DayCursor(w, if (days.isEmpty()) 0 else cursor.day.coerceIn(0, days.lastIndex))
}

//外部换周（下拉、周视图横滑、回到本周）时清队列并清空光标，跟随新周默认日。
internal fun syncDayCursor(
    cursor: DayCursor?,
    incomingWeek: Int,
    pendingWeeks: ArrayDeque<Int>,
): DayCursor? {
    if (resolveGestureEchoSync(incomingWeek, pendingWeeks)) return cursor
    pendingWeeks.clear()
    return if (cursor != null && cursor.week == incomingWeek) cursor else null
}

internal fun dayCursorStep(
    cursor: DayCursor,
    delta: Int,
    pages: List<ScheduleWeekPageUi>,
    maxWeek: Int,
): DayCursor? {
    if (pages.isEmpty() || delta == 0 || cursor.week !in pages.indices) return null
    val visible = visibleDayIndicesOf(pages[cursor.week].days)
    val sameWeek = if (delta > 0) visible.firstOrNull { it > cursor.day } else visible.lastOrNull { it < cursor.day }
    if (sameWeek != null) return DayCursor(cursor.week, sameWeek)
    val w = cursor.week + delta.sign
    if (w < 0 || w > maxWeek.coerceIn(0, pages.lastIndex)) return null
    val next = visibleDayIndicesOf(pages[w].days)
    if (next.isEmpty()) return null
    return DayCursor(w, if (delta > 0) next.first() else next.last())
}

internal fun weekCursorStep(
    cursor: DayCursor,
    delta: Int,
    pages: List<ScheduleWeekPageUi>,
    maxWeek: Int,
): DayCursor? {
    if (pages.isEmpty() || delta == 0 || cursor.week !in pages.indices) return null
    val w = cursor.week + delta.sign
    if (w < 0 || w > maxWeek.coerceIn(0, pages.lastIndex)) return null
    val days = pages[w].days
    if (days.isEmpty()) return null
    val weekday = pages[cursor.week].days.getOrNull(cursor.day)?.weekday ?: 1
    val visible = visibleDayIndicesOf(days)
    val day = visible.firstOrNull { days[it].weekday == weekday }
        ?: visible.minByOrNull { abs(days[it].weekday - weekday) }
        ?: 0
    return DayCursor(w, day)
}

internal fun dayMaxWeekOf(lastLessonWeekIndex: Int, cursorWeek: Int): Int =
    maxOf(lastLessonWeekIndex, cursorWeek).coerceAtLeast(0)

internal fun todayCursorOf(pages: List<ScheduleWeekPageUi>): DayCursor? {
    pages.forEachIndexed { w, page ->
        val d = page.days.indexOfFirst { it.isToday }
        if (d >= 0) return DayCursor(w, d)
    }
    return null
}

internal fun stepDragProgress(
    dragPx: Float,
    widthPx: Float,
    canPrevious: Boolean,
    canNext: Boolean,
): Float {
    if (widthPx <= 0f || dragPx == 0f) return 0f
    val raw = -dragPx / (widthPx * COMMIT_FRACTION)
    val allowed = if (raw > 0f) canNext else canPrevious
    if (allowed) return raw.coerceIn(-1f, 1f)
    val over = abs(raw)
    return raw.sign * BLOCKED_PROGRESS_CAP * (1f - 1f / (over + 1f))
}

internal data class DayBubbleOffsets(val head: Float, val tail: Float)

internal fun dayCursorDirection(from: DayCursor, to: DayCursor): Int = when {
    to.week != from.week -> if (to.week > from.week) 1 else -1
    to.day != from.day -> if (to.day > from.day) 1 else -1
    else -> 0
}

internal fun dayBubbleDragOffsets(
    progress: Float,
    hasSameWeekPrevious: Boolean,
    hasSameWeekNext: Boolean,
): DayBubbleOffsets {
    if (progress == 0f) return DayBubbleOffsets(0f, 0f)
    val sameWeek = (progress > 0f && hasSameWeekNext) || (progress < 0f && hasSameWeekPrevious)
    return if (sameWeek) {
        DayBubbleOffsets(head = progress * DRAG_HEAD_LEAD, tail = progress * DRAG_TAIL_LEAD)
    } else {
        DayBubbleOffsets(head = progress * EDGE_HEAD_LEAN, tail = progress * EDGE_TAIL_LEAN)
    }
}

internal fun dayBubbleFocus(bubblePos: Float, slotIndex: Int): Float =
    (1f - abs(bubblePos - slotIndex)).coerceIn(0f, 1f)

internal fun daySlotRect(
    slot: Float,
    slotCount: Int,
    widthPx: Float,
    heightPx: Float,
    gapPx: Float,
    scaleX: Float = 1f,
    scaleY: Float = 1f,
): Rect {
    if (slotCount <= 0 || widthPx <= 0f || heightPx <= 0f) return Rect.Zero
    val cellW = (widthPx - gapPx * (slotCount - 1)).coerceAtLeast(0f) / slotCount
    val cx = slot * (cellW + gapPx) + cellW / 2f
    val cy = heightPx / 2f
    val w = cellW * scaleX
    val h = heightPx * scaleY
    return Rect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
}

internal fun stripAxisTargetPosition(
    week: Int,
    progress: Float,
    dragWidthFraction: Float = STRIP_DRAG_WIDTH_FRACTION,
): Float = week + progress * dragWidthFraction

internal const val BLOCKED_PROGRESS_CAP = 0.3f

internal const val STRIP_DRAG_WIDTH_FRACTION = 0.28f

internal const val DRAG_HEAD_LEAD = 0.68f

internal const val DRAG_TAIL_LEAD = 0.24f

internal const val EDGE_HEAD_LEAN = 0.26f

internal const val EDGE_TAIL_LEAN = 0.08f

internal const val CARD_DRAG_DIM_FRACTION = 0.16f

internal const val CARD_DRAG_SCALE_DROP = 0.025f

internal const val CARD_SHELL_SCALE_DROP = 0.008f

private const val EXIT_CLEANUP_DELAY_MS = 260L

private val STEP_FLING_VELOCITY = 400.dp

//取消拖拽时的回弹弹簧：零过冲，避免回弹闪出反方向邻周。
private val RELEASE_BOUNCE_SPEC = mochiSpring<Float>(durationMillis = 320, bounce = 0.0)
