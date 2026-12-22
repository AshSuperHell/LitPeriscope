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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ui.feice.mochi.anim.mochiReduceMotion
import ui.feice.mochi.anim.mochiSpring

/*
 * 日视图的左右滑：**识别 → 提交**，内容不跟手平移（与周视图的连续横轴刻意不同）。
 *
 * - 日卡片横滑 = 切日（按「可见日」步进，周末无课跳过；越过周首/周尾跨到相邻周）；
 * - 日期条横滑 = 切前后一周，尽量保持星期几；
 * - 拖动中只输出一个有符号进度（[DaySwipeState.progress]），界面拿它做透明度与日期条预告高亮；
 * - 轴锁、翻不翻、快滑回声过滤直接复用 `ScheduleWeekSwipe.kt` 的纯函数。
 */

/** 日视图光标：第几周（`weeks` 下标）的第几天（该周 `days` 的完整下标，不是可见下标）。 */
@Immutable
internal data class DayCursor(val week: Int, val day: Int)

/**
 * 光标与跨周回声队列。
 *
 * - 写：手势 / 点日期条（[moveTo]）、外部换周时 [syncDayCursor] 置空、离开标签 / 回到今天时 [reset]；
 * - 读：日期条、日卡片、「回到今天」显隐；
 * - 清：[reset] 清回声队列；回声被 [syncDayCursor] 消费或外部换周时也清。
 *
 * [cursor] 为 `null` 表示「跟随 `state.weekIndex` 的默认日」，见 [resolveDayCursor]。
 */
@Stable
internal class DayCursorState {
    var cursor by mutableStateOf<DayCursor?>(null)
    val pendingWeeks = ArrayDeque<Int>()

    /** 手势或点击把光标挪到 [to]；跨周时先登记回声再通知外部换周。 */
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

/** 拖动进度：有符号，正 = 朝「下一个」，|1| = 到达提交阈值；边界方向阻尼封顶。 */
@Stable
internal class DaySwipeState(private val scope: CoroutineScope) {
    val progress = Animatable(0f)
    var reduceMotion = false
    private var job: Job? = null

    fun dragTo(value: Float) {
        job?.cancel()
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) { progress.snapTo(value) }
    }

    fun release() {
        job?.cancel()
        job = scope.launch {
            if (reduceMotion) progress.snapTo(0f) else progress.animateTo(0f, PROGRESS_SPEC)
        }
    }
}

@Composable
internal fun rememberDaySwipeState(): DaySwipeState {
    val scope = rememberCoroutineScope()
    return remember(scope) { DaySwipeState(scope) }
}

/**
 * 离散横滑：锁轴逻辑与 [weekAxisSwipe] 一致（`0.75× touchSlop` 先行 consume 抢在外层切标签之前，
 * 偏纵时到 Final 阶段确认是否被列表消费），锁定后不平移任何内容，只更新 [state] 的进度；
 * 松手按 [weekSwipeTargetOf] 判定，非 0 时回调 [onStep]（-1 / +1）。边界方向照样消费，不漏给外层。
 */
internal fun Modifier.scheduleStepSwipe(
    state: DaySwipeState,
    canPrevious: Boolean,
    canNext: Boolean,
    previousLabel: String,
    nextLabel: String,
    onStep: (Int) -> Unit,
): Modifier = composed {
    val latestCanPrevious by rememberUpdatedState(canPrevious)
    val latestCanNext by rememberUpdatedState(canNext)
    val latestOnStep by rememberUpdatedState(onStep)
    val haptic = LocalHapticFeedback.current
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

                val start = lockedChange ?: return@awaitEachGesture
                val widthPx = size.width.toFloat()
                var totalDx = initialTotalDx
                var released = false
                var ended = false
                var armed = false

                fun follow() {
                    val p = stepDragProgress(totalDx, widthPx, latestCanPrevious, latestCanNext)
                    val nowArmed = abs(p) >= 1f
                    if (nowArmed && !armed) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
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
                    state.release()
                    if (delta != 0) latestOnStep(delta)
                } finally {
                    if (!ended) state.release()
                }
            }
        }
}

/** 日视图里哪些天要显示：工作日总显示；周末有课才显示；今天即使没课也显示。 */
internal fun isDayVisible(day: ScheduleDayUi): Boolean =
    day.weekday in 1..5 || day.lessons.isNotEmpty() || day.isToday

/** 一周里可见日的完整下标；全被过滤掉（理论上不会）时退回全部。 */
internal fun visibleDayIndicesOf(days: List<ScheduleDayUi>): List<Int> =
    days.indices.filter { isDayVisible(days[it]) }.ifEmpty { days.indices.toList() }

/** 某周的默认日：含今天落今天，否则第一个可见日。 */
internal fun defaultDayIndexOf(days: List<ScheduleDayUi>): Int {
    val today = days.indexOfFirst { it.isToday }
    if (today >= 0) return today
    return visibleDayIndicesOf(days).firstOrNull() ?: 0
}

/** 把可空光标落成有效光标：`null` = 当前周默认日；越界时夹回范围。无数据返回 `null`。 */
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

/**
 * 外部 `weekIndex` 变化时光标怎么办：
 * 1. 是快滑跨周留下的旧回声（队列 > 1 且队首等于它）→ 出队、光标不动；
 * 2. 与光标同周 → 清队列、光标不动；
 * 3. 否则是外部换周（下拉 / 周视图横滑 / 回到本周）→ 清队列、光标置空（跟随新周默认日）。
 */
internal fun syncDayCursor(
    cursor: DayCursor?,
    incomingWeek: Int,
    pendingWeeks: ArrayDeque<Int>,
): DayCursor? {
    if (resolveGestureEchoSync(incomingWeek, pendingWeeks)) return cursor
    pendingWeeks.clear()
    return if (cursor != null && cursor.week == incomingWeek) cursor else null
}

/**
 * 光标按可见日挪一格（[delta] 取符号）；越过周首/周尾跨到相邻周的首/尾可见日。
 * 跨出 `0..maxWeek` 返回 `null`（边界）。
 */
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

/** 日期条横滑：切到相邻周的同一星期几；那天被隐藏时取星期最接近的可见日。越界返回 `null`。 */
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

/** 日视图横滑的右界：与周视图一致，停在最后一个有课的周；手选进尾部空周时停在光标所在周。 */
internal fun dayMaxWeekOf(lastLessonWeekIndex: Int, cursorWeek: Int): Int =
    maxOf(lastLessonWeekIndex, cursorWeek).coerceAtLeast(0)

/** 今天所在的光标；学期里找不到今天时为 `null`。 */
internal fun todayCursorOf(pages: List<ScheduleWeekPageUi>): DayCursor? {
    pages.forEachIndexed { w, page ->
        val d = page.days.indexOfFirst { it.isToday }
        if (d >= 0) return DayCursor(w, d)
    }
    return null
}

/**
 * 拖动进度：`-dragPx / (宽 × COMMIT_FRACTION)`，正 = 手指左滑 = 下一个。
 * 允许的方向封顶 ±1；不允许的方向只给阻尼，封顶 [BLOCKED_PROGRESS_CAP]。
 */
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

/** 边界方向拖动进度的阻尼上限。 */
internal const val BLOCKED_PROGRESS_CAP = 0.3f

/** 拖到阈值时内容最多变暗多少（透明度降幅）。 */
internal const val STEP_DIM_FRACTION = 0.25f

/** 顺手一甩就提交的速度阈值（与周视图同口径）。 */
private val STEP_FLING_VELOCITY = 400.dp

private val PROGRESS_SPEC = mochiSpring<Float>(durationMillis = 260, bounce = 0.0)
