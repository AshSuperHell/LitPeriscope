package com.luolit.app.feature.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课表区域连续横轴左右滑切周的判定。
 *
 * 手势手感要真机测，但「松手翻不翻、坐标挪多少、边界阻尼上限、当前该渲染哪几周」都是纯函数，
 * 在这里锁住：方向写反、边界漏判或阻尼露出尾部空周都不会崩，只会体验错乱。
 */
class ScheduleWeekSwipeTest {

    private val width = 1000f
    private val fling = 1000f

    private fun target(
        drag: Float,
        velocity: Float = 0f,
        canPrevious: Boolean = true,
        canNext: Boolean = true,
    ) = weekSwipeTargetOf(
        dragPx = drag,
        velocityPx = velocity,
        widthPx = width,
        flingVelocityPx = fling,
        canPrevious = canPrevious,
        canNext = canNext,
    )

    @Test
    fun `手指左滑是下一周 右滑是上一周`() {
        assertEquals(1, target(drag = -300f))
        assertEquals(-1, target(drag = 300f))
    }

    @Test
    fun `拖得不够远又没甩就回弹`() {
        assertEquals(0, target(drag = -(width * COMMIT_FRACTION) + 1f))
        assertEquals(0, target(drag = 0f, velocity = -5000f))
    }

    @Test
    fun `顺着方向快速一甩 距离不够也翻`() {
        assertEquals(1, target(drag = -40f, velocity = -1500f))
        assertEquals(-1, target(drag = 40f, velocity = 1500f))
    }

    @Test
    fun `拖远了又往回甩算反悔`() {
        assertEquals(0, target(drag = -400f, velocity = 1500f))
    }

    @Test
    fun `最后一个有课的周不能再翻下一周 但能翻回上一周`() {
        assertEquals(0, target(drag = -600f, velocity = -3000f, canNext = false))
        assertEquals(-1, target(drag = 600f, canNext = false))
    }

    @Test
    fun `第一周不能再翻上一周`() {
        assertEquals(0, target(drag = 600f, canPrevious = false))
        assertEquals(1, target(drag = -600f, canPrevious = false))
    }

    @Test
    fun `还没量出宽度时不翻`() {
        assertEquals(
            0,
            weekSwipeTargetOf(-600f, -3000f, widthPx = 0f, flingVelocityPx = fling, canPrevious = true, canNext = true),
        )
    }

    @Test
    fun `区间内横轴坐标跟手一比一且单次拖动不超过一周`() {
        assertEquals(1.25f, weekAxisDragPosition(1f, dragPx = -250f, widthPx = width, minPage = 0, maxPage = 3), 0.0001f)
        assertEquals(0.75f, weekAxisDragPosition(1f, dragPx = 250f, widthPx = width, minPage = 0, maxPage = 3), 0.0001f)
        assertEquals(2f, weekAxisDragPosition(1f, dragPx = -2500f, widthPx = width, minPage = 0, maxPage = 3), 0.0001f)
        assertEquals(0f, weekAxisDragPosition(1f, dragPx = 2500f, widthPx = width, minPage = 0, maxPage = 3), 0.0001f)
    }

    @Test
    fun `越界拖动只给阻尼位移且不超过上限`() {
        val leftSmall = weekAxisDragPosition(0f, dragPx = 100f, widthPx = width, minPage = 0, maxPage = 2)
        val leftHuge = weekAxisDragPosition(0f, dragPx = 100_000f, widthPx = width, minPage = 0, maxPage = 2)
        assertTrue("左界向左偏", leftSmall < 0f && leftHuge < leftSmall)
        assertTrue("比手指挪得少且不超过上限", -leftSmall < 0.1f && -leftHuge < RUBBER_FRACTION)

        val rightSmall = weekAxisDragPosition(2f, dragPx = -100f, widthPx = width, minPage = 0, maxPage = 2)
        val rightHuge = weekAxisDragPosition(2f, dragPx = -100_000f, widthPx = width, minPage = 0, maxPage = 2)
        assertTrue("右界向右偏", rightSmall > 2f && rightHuge > rightSmall)
        assertTrue("比手指挪得少且不超过上限", rightSmall - 2f < 0.1f && rightHuge - 2f < RUBBER_FRACTION)
    }

    @Test
    fun `还没量出宽度时横轴坐标不动`() {
        assertEquals(1.5f, weekAxisDragPosition(1.5f, dragPx = -400f, widthPx = 0f, minPage = 0, maxPage = 3), 0.0001f)
    }

    @Test
    fun `横轴可见页静止只渲染一周 拖动渲染相邻两周`() {
        assertEquals(emptyList<Int>(), visibleAxisPageIndices(0f, pageCount = 0, maxSwipeIndex = 0))
        assertEquals(listOf(1), visibleAxisPageIndices(1f, pageCount = 4, maxSwipeIndex = 2))
        assertEquals(listOf(1, 2), visibleAxisPageIndices(1.3f, pageCount = 4, maxSwipeIndex = 2))
        assertEquals(listOf(0, 1), visibleAxisPageIndices(0.7f, pageCount = 4, maxSwipeIndex = 2))
    }

    @Test
    fun `边界阻尼时不露出负页或尾部空周`() {
        assertEquals(listOf(0), visibleAxisPageIndices(-0.08f, pageCount = 4, maxSwipeIndex = 1))
        assertEquals(listOf(1), visibleAxisPageIndices(1.08f, pageCount = 4, maxSwipeIndex = 1))
        // 从下拉手动选中尾部空周 3（maxSwipeIndex 随之为 3），仍能显示自己并往回滑到 2
        assertEquals(listOf(3), visibleAxisPageIndices(3f, pageCount = 4, maxSwipeIndex = 3))
        assertEquals(listOf(2, 3), visibleAxisPageIndices(2.6f, pageCount = 4, maxSwipeIndex = 3))
    }

    @Test
    fun `离开课表标签页且不在本周时自动回到本周`() {
        assertTrue(shouldResetWeekOnLeave(wasShown = true, isShown = false, isCurrentWeek = false, hasWeeks = true))
        assertFalse(shouldResetWeekOnLeave(wasShown = true, isShown = false, isCurrentWeek = true, hasWeeks = true))
        assertFalse(shouldResetWeekOnLeave(wasShown = true, isShown = false, isCurrentWeek = false, hasWeeks = false))
    }

    @Test
    fun `留在后台或切入课表时不误复位周次`() {
        assertFalse(shouldResetWeekOnLeave(wasShown = false, isShown = false, isCurrentWeek = false, hasWeeks = true))
        assertFalse(shouldResetWeekOnLeave(wasShown = false, isShown = true, isCurrentWeek = false, hasWeeks = true))
        assertFalse(shouldResetWeekOnLeave(wasShown = true, isShown = true, isCurrentWeek = false, hasWeeks = true))
    }

    @Test
    fun `轴锁在阈值内保持未定 提前锁定横滑 并允许斜滑接管`() {
        val slop = 24f
        assertEquals(AxisLockDecision.Undecided, decideWeekAxisLock(dx = 10f, dy = 4f, touchSlopPx = slop))
        // 0.75 * 24 = 18，抢在外层 24px 无条件横滑之前先锁定
        assertEquals(AxisLockDecision.Horizontal, decideWeekAxisLock(dx = -18f, dy = 8f, touchSlopPx = slop))
        // 自然略斜的拇指横滑（|dx|=20, |dy|=25 -> 20*1.6=32 >= 25）
        assertEquals(AxisLockDecision.Horizontal, decideWeekAxisLock(dx = -20f, dy = 25f, touchSlopPx = slop))
        // 单帧跳变已达 touchSlop，兜底锁定横滑
        assertEquals(AxisLockDecision.Horizontal, decideWeekAxisLock(dx = 24f, dy = 60f, touchSlopPx = slop))
        // 明显偏纵向时先让出给列表/下拉刷新
        assertEquals(AxisLockDecision.YieldVertical, decideWeekAxisLock(dx = 4f, dy = 28f, touchSlopPx = slop))
        // 让出未被消费后若横移达到 0.75 * slop，仍锁回课表横滑
        assertEquals(
            AxisLockDecision.Undecided,
            decideWeekAxisLock(dx = 12f, dy = 32f, touchSlopPx = slop, verticalAlreadyYielded = true),
        )
        assertEquals(
            AxisLockDecision.Horizontal,
            decideWeekAxisLock(dx = -18f, dy = 32f, touchSlopPx = slop, verticalAlreadyYielded = true),
        )
    }

    @Test
    fun `连续快滑时过滤旧目标回声 不影响最新目标和外部跳转`() {
        val pending = ArrayDeque<Int>()
        // 连续快滑 15 -> 16 -> 17
        pending.addLast(16)
        pending.addLast(17)
        // 16 是旧的中间回声，应丢弃
        assertTrue(resolveGestureEchoSync(incomingPage = 16, pendingGesturePages = pending))
        assertEquals(listOf(17), pending.toList())
        // 17 是当前最新目标，不应按旧回声丢弃
        assertFalse(resolveGestureEchoSync(incomingPage = 17, pendingGesturePages = pending))
        // 外部跳转 14 也不应被过滤
        assertFalse(resolveGestureEchoSync(incomingPage = 14, pendingGesturePages = pending))
    }
}
