package com.luolit.app.feature.schedule

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ui.feice.mochi.anim.mochiReduceMotion
import ui.feice.mochi.anim.mochiSpring

/**
 * 周视图课表内部的「连续横轴」左右滑切周：外层卡片、左侧时间纵轴和分隔线保持静止，
 * 只有右侧的日期表头与课表列在裁剪视口内按连续周坐标滑动。
 *
 * **手势范围只有课表卡片内部**。大标题、控制行、卡片外页边距和日视图都不接管，
 * 那里仍归 `MochiTabScaffold` 的左右滑切标签页。
 *
 * 为什么不会和切标签页抢：外层 `MochiTabPageTransition` 在 Main 阶段用无方向过滤的
 * `awaitHorizontalTouchSlopOrCancellation`（1.0× touchSlop）并无条件 `consume()`。
 * 这里用 `awaitFirstDown(requireUnconsumed = false)` 紧盯手势，在 `0.75× touchSlop` 且未明显偏纵向时
 * 先行 `consume()` 锁定横轴，斜着偏横的快速拇指滑动也不会被外层抢走；
 * 真正偏纵向时先让出 Main 阶段，再到 Final 阶段确认是否被列表/下拉刷新消费：已被消费就退出，
 * 未被消费（列表已到顶且不滚动）则继续监听，避免竖拖中途歪一下漏给外层切页。
 *
 * 到了边界（第 0 周 / 最后一个有课的周）也照样消费、只给橡皮筋阻尼回弹，**不把手势漏给外层**，
 * 同时也不把尾部空周露出来。
 */
internal fun Modifier.weekAxisSwipe(
    state: WeekAxisState,
    currentPage: Int,
    pageCount: Int,
    maxSwipePage: Int,
    canPrevious: Boolean,
    canNext: Boolean,
    onWeekSelected: (Int) -> Unit,
    isPageActive: Boolean = true,
): Modifier = composed {
    val latestPageCount by rememberUpdatedState(pageCount)
    val latestMaxSwipePage by rememberUpdatedState(maxSwipePage)
    val latestOnWeekSelected by rememberUpdatedState(onWeekSelected)
    val flingVelocityPx = with(LocalDensity.current) { FLING_VELOCITY.toPx() }
    val latestFlingVelocity by rememberUpdatedState(flingVelocityPx)
    // 系统「减少动画」开着时不播滑动过渡，直接落位
    val reduceMotion = mochiReduceMotion()
    SideEffect {
        state.reduceMotion = reduceMotion
        state.isPageActive = isPageActive
    }

    LaunchedEffect(currentPage, pageCount) {
        state.syncToPage(currentPage, pageCount)
    }

    this
        .semantics {
            // 读屏用户没法左右滑，给两个自定义动作兜底
            customActions = buildList {
                if (canPrevious) add(CustomAccessibilityAction("上一周") { onWeekSelected(currentPage - 1); true })
                if (canNext) add(CustomAccessibilityAction("下一周") { onWeekSelected(currentPage + 1); true })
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
                    when (
                        decideWeekAxisLock(
                            dx = dx,
                            dy = dy,
                            touchSlopPx = viewConfiguration.touchSlop,
                            verticalAlreadyYielded = verticalYielded,
                        )
                    ) {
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
                val effectiveWidthPx = state.viewportWidthPx.takeIf { it > 0f } ?: size.width.toFloat()
                val dragStart = state.beginDrag(latestPageCount)
                var dragDeltaX = 0f
                var totalDx = initialTotalDx
                var released = false
                var ended = false

                fun follow() = state.dragTo(
                    weekAxisDragPosition(
                        startPosition = dragStart.startPosition,
                        dragPx = dragDeltaX,
                        widthPx = effectiveWidthPx,
                        minPage = 0,
                        maxPage = latestMaxSwipePage,
                    ),
                )

                try {
                    follow()
                    val activeId = start.id
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == activeId } ?: break
                        if (!change.pressed) {
                            val stepX = change.positionChange().x
                            if (stepX != 0f) {
                                dragDeltaX += stepX
                                totalDx += stepX
                                tracker.addPointerInputChange(change)
                            }
                            released = true
                            break
                        }
                        if (change.isConsumed) {
                            break
                        }
                        val stepX = change.positionChange().x
                        dragDeltaX += stepX
                        totalDx += stepX
                        tracker.addPointerInputChange(change)
                        change.consume()
                        follow()
                    }
                    val velocity = if (released) tracker.calculateVelocity().x else 0f
                    val upper = latestMaxSwipePage.coerceAtLeast(0)
                    val canPrev = dragStart.anchorPage > 0
                    val canNextNow = dragStart.anchorPage < upper
                    val delta = if (released) {
                        weekSwipeTargetOf(
                            dragPx = totalDx,
                            velocityPx = velocity,
                            widthPx = effectiveWidthPx,
                            flingVelocityPx = latestFlingVelocity,
                            canPrevious = canPrev,
                            canNext = canNextNow,
                        )
                    } else {
                        0
                    }
                    val targetPage = (dragStart.anchorPage + delta).coerceIn(0, upper)
                    ended = true
                    state.endDrag(
                        targetPage = targetPage,
                        anchorPage = dragStart.anchorPage,
                        widthPx = effectiveWidthPx,
                        velocityPx = velocity,
                        onPageSelected = latestOnWeekSelected,
                    )
                } finally {
                    if (!ended && state.isDragging) {
                        state.cancelDrag()
                    }
                }
            }
        }
}

/**
 * 裁剪后的横轴视口：根据 [WeekAxisState.position] 只组合并平移可见的 1～2 周。
 *
 * 表头和主体各自挂一条轨道，共用同一个 [axisState] 与 [viewportWidthPx]，
 * 拖动时星期日期头与下方课表列像素级同步滑动，静止时只组合 1 周。
 */
@Composable
internal fun WeekAxisTrack(
    axisState: WeekAxisState,
    pages: List<ScheduleWeekPageUi>,
    maxSwipeIndex: Int,
    modifier: Modifier = Modifier,
    fillHeight: Boolean = false,
    measureViewport: Boolean = false,
    pageContent: @Composable (ScheduleWeekPageUi) -> Unit,
) {
    val visibleIndices by remember(axisState, pages.size, maxSwipeIndex) {
        derivedStateOf {
            visibleAxisPageIndices(
                position = axisState.position.value,
                pageCount = pages.size,
                maxSwipeIndex = maxSwipeIndex,
            )
        }
    }
    Box(
        modifier = modifier
            .clipToBounds()
            .then(
                if (measureViewport) {
                    Modifier.onSizeChanged { axisState.viewportWidthPx = it.width.toFloat() }
                } else {
                    Modifier
                },
            ),
    ) {
        visibleIndices.forEach { pageIndex ->
            key(pageIndex) {
                Box(
                    modifier = (if (fillHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
                        .graphicsLayer {
                            translationX = (pageIndex - axisState.position.value) * size.width
                        },
                ) {
                    pageContent(pages[pageIndex])
                }
            }
        }
    }
}

/** 在 [ScheduleContent] 里持有横轴状态，切视图/重组期间保持连续位置。 */
@Composable
internal fun rememberWeekAxisState(initialPage: Int): WeekAxisState {
    val scope = rememberCoroutineScope()
    return remember(scope) { WeekAxisState(initialPage = initialPage, scope = scope) }
}

/**
 * 周视图连续横轴的坐标状态与动画控制器。
 *
 * - 写：手势（[beginDrag] / [dragTo] / [endDrag]）与外部切周（[syncToPage]）；
 * - 读：[WeekAxisTrack] 的 `graphicsLayer` 与表头月份标签的 `derivedStateOf`；
 * - 清：[isDragging] 在 [endDrag] 立即复位；[settledTargetPage] 保证手势提交后
 *   `LaunchedEffect` 不会打断刚启动的弹簧收尾动画，实现 0 帧闪烁。
 */
@Stable
internal class WeekAxisState(
    initialPage: Int,
    private val scope: CoroutineScope,
) {
    val position = Animatable(initialPage.toFloat())

    /** 横轴视口宽度（px），由主体轨道的 `onSizeChanged` 写入。 */
    var viewportWidthPx = 0f

    /** 跟随 Mochi 的「减少动画」，由 [weekAxisSwipe] 在每次组合后写入。 */
    var reduceMotion = false

    /** 当前课表标签是否可见；不可见时外部切周直接吸附到位，不在后台白跑动画。 */
    var isPageActive = true

    var isDragging = false
        private set

    private var settledTargetPage = initialPage
    private val pendingGesturePages = ArrayDeque<Int>()
    private var motionJob: Job? = null

    fun beginDrag(pageCount: Int): WeekDragStart {
        motionJob?.cancel()
        isDragging = true
        val upper = (pageCount - 1).coerceAtLeast(0)
        return WeekDragStart(
            anchorPage = settledTargetPage.coerceIn(0, upper),
            startPosition = position.value,
        )
    }

    fun dragTo(targetPosition: Float) {
        motionJob?.cancel()
        motionJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            position.snapTo(targetPosition)
        }
    }

    fun endDrag(
        targetPage: Int,
        anchorPage: Int,
        widthPx: Float,
        velocityPx: Float,
        onPageSelected: (Int) -> Unit,
    ) {
        isDragging = false
        settledTargetPage = targetPage
        if (targetPage != anchorPage) {
            pendingGesturePages.addLast(targetPage)
            onPageSelected(targetPage)
        }
        motionJob?.cancel()
        motionJob = scope.launch {
            if (reduceMotion) {
                position.snapTo(targetPage.toFloat())
                return@launch
            }
            val safeWidth = widthPx.takeIf { it > 0f } ?: viewportWidthPx
            val rawVelocity = if (safeWidth > 0f) {
                (-velocityPx / safeWidth).coerceIn(-MAX_FLING_PAGES_PER_SEC, MAX_FLING_PAGES_PER_SEC)
            } else {
                0f
            }
            // 只有速度朝向目标时才继承初速度，避免边界回弹时反向过冲
            val initialVelocity = if ((targetPage - position.value) * rawVelocity > 0f) rawVelocity else 0f
            position.animateTo(
                targetValue = targetPage.toFloat(),
                animationSpec = SETTLE_SPEC,
                initialVelocity = initialVelocity,
            )
        }
    }

    fun cancelDrag() {
        isDragging = false
        val target = settledTargetPage
        motionJob?.cancel()
        motionJob = scope.launch {
            if (reduceMotion) {
                position.snapTo(target.toFloat())
            } else {
                position.animateTo(target.toFloat(), SETTLE_SPEC)
            }
        }
    }

    fun syncToPage(pageIndex: Int, pageCount: Int) {
        if (pageCount <= 0 || isDragging) return
        val target = pageIndex.coerceIn(0, pageCount - 1)
        if (resolveGestureEchoSync(target, pendingGesturePages)) {
            return
        }
        if (target == settledTargetPage) {
            pendingGesturePages.clear()
            if (motionJob?.isActive != true && abs(position.value - target) > 0.001f) {
                motionJob = scope.launch { position.snapTo(target.toFloat()) }
            }
            return
        }
        pendingGesturePages.clear()
        settledTargetPage = target
        motionJob?.cancel()
        motionJob = scope.launch {
            if (reduceMotion || viewportWidthPx <= 0f || !isPageActive) {
                position.snapTo(target.toFloat())
                return@launch
            }
            val distance = target - position.value
            if (abs(distance) <= 1.5f) {
                position.animateTo(target.toFloat(), SETTLE_SPEC)
            } else {
                // 跨多周跳转时从目标近侧切入，避免一口气组合中间所有周，同时保留横轴方向感
                val dir = sign(distance)
                position.snapTo(target - dir * JUMP_APPROACH_FRACTION)
                position.animateTo(target.toFloat(), SETTLE_SPEC)
            }
        }
    }
}

internal data class WeekDragStart(
    val anchorPage: Int,
    val startPosition: Float,
)

/** 手势方向锁定决策。 */
internal enum class AxisLockDecision {
    Undecided,
    Horizontal,
    YieldVertical,
}

/**
 * 2D 轴锁判定：在 `0.75× touchSlop` 处先抢占横滑，防止外层 `MochiTabPageTransition`
 * 无条件消费；明显偏纵时先让出，交由 Final 阶段判断是否被列表/下拉刷新接管。
 *
 * 周视图连续横轴与日视图离散横滑共用。
 */
internal fun decideWeekAxisLock(
    dx: Float,
    dy: Float,
    touchSlopPx: Float,
    verticalAlreadyYielded: Boolean = false,
): AxisLockDecision {
    if (touchSlopPx <= 0f) return AxisLockDecision.Undecided
    val absX = abs(dx)
    val absY = abs(dy)
    val horizontalSlop = touchSlopPx * HORIZONTAL_SLOP_FACTOR
    if (verticalAlreadyYielded) {
        return if (absX >= horizontalSlop) AxisLockDecision.Horizontal else AxisLockDecision.Undecided
    }
    if (absX >= horizontalSlop && absX * VERTICAL_LOCK_RATIO >= absY) {
        return AxisLockDecision.Horizontal
    }
    // 兜底：横向位移已到系统 touchSlop，抢在外层无条件 consume 前先锁定课表横滑
    if (absX >= touchSlopPx) {
        return AxisLockDecision.Horizontal
    }
    if (absY >= touchSlopPx && absY > absX * VERTICAL_LOCK_RATIO) {
        return AxisLockDecision.YieldVertical
    }
    return AxisLockDecision.Undecided
}

/**
 * 过滤连续快滑时的旧状态回声：若队列里仍有更新的手势目标且当前回声正是队首旧目标，
 * 则丢弃这次中间回声，避免把刚滑出的下一周拽回去。
 *
 * 周视图连续横轴与日视图跨周光标共用。
 */
internal fun resolveGestureEchoSync(
    incomingPage: Int,
    pendingGesturePages: ArrayDeque<Int>,
): Boolean {
    if (pendingGesturePages.size > 1 && pendingGesturePages.first() == incomingPage) {
        pendingGesturePages.removeFirst()
        return true
    }
    return false
}

/**
 * 拖动时的连续周坐标：区间内 1:1 跟手，单次最多偏移 1 周，越过 [minPage]..[maxPage] 只给阻尼位移。
 */
internal fun weekAxisDragPosition(
    startPosition: Float,
    dragPx: Float,
    widthPx: Float,
    minPage: Int,
    maxPage: Int,
): Float {
    if (widthPx <= 0f) return startPosition
    val deltaPages = (-dragPx / widthPx).coerceIn(-1f, 1f)
    val raw = startPosition + deltaPages
    val safeMax = maxOf(minPage, maxPage)
    return when {
        raw < minPage -> minPage - rubberBandOver(minPage - raw)
        raw > safeMax -> safeMax + rubberBandOver(raw - safeMax)
        else -> raw
    }
}

private fun rubberBandOver(over: Float): Float =
    RUBBER_FRACTION * (1f - 1f / (over / RUBBER_FRACTION + 1f))

/**
 * 当前横轴坐标下需要组合渲染的周下标（1～2 个）。
 *
 * 拖动上界取 [maxSwipeIndex] 而非 `pageCount - 1`：停在最后一个有课的周继续往左拉阻尼时，
 * 右侧尾部空周绝不会露出一角。
 */
internal fun visibleAxisPageIndices(
    position: Float,
    pageCount: Int,
    maxSwipeIndex: Int,
): List<Int> {
    if (pageCount <= 0) return emptyList()
    val lastValid = pageCount - 1
    val upperBound = maxSwipeIndex.coerceIn(0, lastValid)
    val left = floor(position).toInt()
    val right = ceil(position).toInt()
    if (left == right) return listOf(left.coerceIn(0, lastValid))
    val result = buildList(2) {
        if (left in 0..upperBound) add(left)
        if (right in 0..upperBound) add(right)
    }
    return result.ifEmpty { listOf(position.roundToInt().coerceIn(0, lastValid)) }
}

/**
 * 松手后翻到哪：1 = 下一周，-1 = 上一周，0 = 回弹。
 *
 * 拖过 [COMMIT_FRACTION] 宽，或顺着拖动方向快速一甩，就翻；往回甩算反悔；方向不允许时一律回弹。
 * 周视图连续横轴与日视图离散横滑共用。
 */
internal fun weekSwipeTargetOf(
    dragPx: Float,
    velocityPx: Float,
    widthPx: Float,
    flingVelocityPx: Float,
    canPrevious: Boolean,
    canNext: Boolean,
): Int {
    if (widthPx <= 0f || dragPx == 0f) return 0
    val fastEnough = abs(velocityPx) >= flingVelocityPx
    // 往回甩：用户反悔了
    if (fastEnough && sign(velocityPx) != sign(dragPx)) return 0
    val farEnough = abs(dragPx) >= widthPx * COMMIT_FRACTION
    if (!farEnough && !fastEnough) return 0
    // 手指往左 = 下一周
    return if (dragPx < 0f) {
        if (canNext) 1 else 0
    } else {
        if (canPrevious) -1 else 0
    }
}

/**
 * 离开课表标签页（可见 → 不可见边沿）且当前不在本周时，自动复位回本周。
 *
 * 必须判 `wasShown && !isShown`：从概览页点某一周跳进课表时课表原本就在后台（`false -> false`），
 * 若只判 `!isShown` 会把刚选好的目标周次误刷回本周。
 */
internal fun shouldResetWeekOnLeave(
    wasShown: Boolean,
    isShown: Boolean,
    isCurrentWeek: Boolean,
    hasWeeks: Boolean,
): Boolean = wasShown && !isShown && hasWeeks && !isCurrentWeek

/** 拖过多少宽度松手就翻周。 */
internal const val COMMIT_FRACTION = 0.2f

/** 横向提前锁定阈值（相对系统 touchSlop），抢在外层无条件横滑之前接管。 */
internal const val HORIZONTAL_SLOP_FACTOR = 0.75f

/** 判定为明显偏纵所需的纵横比阈值。 */
internal const val VERTICAL_LOCK_RATIO = 1.6f

/** 边界方向上阻尼位移的上限（占宽度）。 */
internal const val RUBBER_FRACTION = 0.12f

/** 顺手一甩就翻周的速度阈值。 */
private val FLING_VELOCITY = 400.dp

/** 跨多周跳转时的近侧切入距离（占宽度）。 */
private const val JUMP_APPROACH_FRACTION = 0.6f

/** 甩动收尾动画的最大初速度（页/秒）。 */
private const val MAX_FLING_PAGES_PER_SEC = 6f

/** 回弹与吸附：用 Mochi 的弹簧口径，和其它组件的动效手感一致。 */
private val SETTLE_SPEC = mochiSpring<Float>(durationMillis = 320, bounce = 0.0)
