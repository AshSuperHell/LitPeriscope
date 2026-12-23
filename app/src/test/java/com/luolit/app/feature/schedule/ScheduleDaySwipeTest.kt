package com.luolit.app.feature.schedule

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 日视图横滑切日 / 日期条切周的判定。手感要真机测，这里锁住「翻到哪、跳不跳周末、边界、回声」。
 */
class ScheduleDaySwipeTest {

    private val lesson = ScheduleLessonUi(
        course = "高数", teacher = "", place = "", startTime = "08:00", endTime = "09:40",
        sectionLabel = "01-02 节", startSection = 1, ongoing = false, done = false, colorIndex = 0,
    )

    /** 一周 7 天；[withLessons] 里的星期有课，[today] 是今天。 */
    private fun week(withLessons: Set<Int> = setOf(1, 2, 3, 4, 5), today: Int? = null) =
        ScheduleWeekPageUi(
            no = 1,
            monthLabel = "9月",
            days = (1..7).map { wd ->
                ScheduleDayUi(
                    date = "d$wd", weekday = wd, weekdayLabel = weekdayLabel(wd), dateLabel = "",
                    isToday = wd == today,
                    lessons = if (wd in withLessons) listOf(lesson) else emptyList(),
                )
            },
        )

    @Test
    fun `周末无课跳过 有课或是今天才显示`() {
        assertEquals(listOf(0, 1, 2, 3, 4), visibleDayIndicesOf(week().days))
        assertEquals(listOf(0, 1, 2, 3, 4, 6), visibleDayIndicesOf(week(setOf(1, 7)).days))
        assertEquals(listOf(0, 1, 2, 3, 4, 5), visibleDayIndicesOf(week(today = 6).days))
    }

    @Test
    fun `周内按可见日步进`() {
        val pages = listOf(week())
        assertEquals(DayCursor(0, 1), dayCursorStep(DayCursor(0, 0), 1, pages, 0))
        assertEquals(DayCursor(0, 3), dayCursorStep(DayCursor(0, 4), -1, pages, 0))
    }

    @Test
    fun `周五左滑跳过空周末进下周一 周一右滑回上周最后可见日`() {
        val pages = listOf(week(setOf(1, 2, 3, 4, 5, 6)), week())
        assertEquals(DayCursor(0, 5), dayCursorStep(DayCursor(0, 4), 1, pages, 1))
        assertEquals(DayCursor(1, 0), dayCursorStep(DayCursor(0, 5), 1, pages, 1))
        assertEquals(DayCursor(0, 5), dayCursorStep(DayCursor(1, 0), -1, pages, 1))
    }

    @Test
    fun `边界返回空`() {
        val pages = listOf(week(), week(), week(emptySet()))
        assertNull(dayCursorStep(DayCursor(0, 0), -1, pages, 1))
        assertNull(dayCursorStep(DayCursor(1, 4), 1, pages, 1))
        assertNull(weekCursorStep(DayCursor(0, 2), -1, pages, 1))
        assertNull(weekCursorStep(DayCursor(1, 2), 1, pages, 1))
    }

    @Test
    fun `日期条切周保持星期几 被隐藏时取最近可见日`() {
        val pages = listOf(week(setOf(1, 6)), week())
        assertEquals(DayCursor(1, 2), weekCursorStep(DayCursor(0, 2), 1, pages, 1))
        assertEquals(DayCursor(1, 4), weekCursorStep(DayCursor(0, 5), 1, pages, 1))
    }

    @Test
    fun `默认日含今天落今天 否则首个可见日`() {
        assertEquals(3, defaultDayIndexOf(week(today = 4).days))
        assertEquals(0, defaultDayIndexOf(week().days))
        assertEquals(0, defaultDayIndexOf(emptyList()))
        assertEquals(DayCursor(1, 3), todayCursorOf(listOf(week(), week(today = 4))))
        assertNull(todayCursorOf(listOf(week())))
    }

    @Test
    fun `空光标跟随当前周默认日 越界夹回`() {
        val pages = listOf(week(), week(today = 3))
        assertEquals(DayCursor(1, 2), resolveDayCursor(null, 1, pages))
        assertEquals(DayCursor(1, 6), resolveDayCursor(DayCursor(5, 9), 0, pages))
        assertNull(resolveDayCursor(null, 0, emptyList()))
    }

    @Test
    fun `快滑跨周两次 旧回声不把光标拽走`() {
        val pending = ArrayDeque(listOf(3, 2))
        val cursor = DayCursor(2, 6)
        assertEquals(cursor, syncDayCursor(cursor, 3, pending))
        assertEquals(cursor, syncDayCursor(cursor, 2, pending))
        assertTrue(pending.isEmpty())
    }

    @Test
    fun `外部换周 光标置空跟随新周默认日`() {
        val pending = ArrayDeque<Int>()
        assertNull(syncDayCursor(DayCursor(2, 3), 5, pending))
        assertEquals(DayCursor(5, 3), syncDayCursor(DayCursor(5, 3), 5, pending))
    }

    @Test
    fun `拖动进度 允许方向封顶1 边界方向阻尼`() {
        val w = 1000f
        assertEquals(0.5f, stepDragProgress(-100f, w, true, true), 1e-4f)
        assertEquals(1f, stepDragProgress(-900f, w, true, true), 1e-4f)
        assertEquals(-1f, stepDragProgress(900f, w, true, true), 1e-4f)
        val blocked = stepDragProgress(-5000f, w, true, false)
        assertTrue(blocked > 0f && blocked < BLOCKED_PROGRESS_CAP)
        assertEquals(0f, stepDragProgress(-100f, 0f, true, true), 0f)
    }

    @Test
    fun `右界与周视图一致`() {
        assertEquals(10, dayMaxWeekOf(lastLessonWeekIndex = 10, cursorWeek = 3))
        assertEquals(15, dayMaxWeekOf(lastLessonWeekIndex = 10, cursorWeek = 15))
        assertEquals(0, dayMaxWeekOf(lastLessonWeekIndex = -1, cursorWeek = 0))
    }

    @Test
    fun `光标方向 同周与跨周判断正确`() {
        assertEquals(1, dayCursorDirection(DayCursor(1, 0), DayCursor(1, 2)))
        assertEquals(-1, dayCursorDirection(DayCursor(1, 3), DayCursor(1, 1)))
        assertEquals(1, dayCursorDirection(DayCursor(1, 4), DayCursor(2, 0)))
        assertEquals(-1, dayCursorDirection(DayCursor(2, 0), DayCursor(1, 4)))
        assertEquals(0, dayCursorDirection(DayCursor(2, 3), DayCursor(2, 3)))
    }

    @Test
    fun `气泡拖拽偏移 同周拉丝 跨周与边界蓄力`() {
        assertEquals(DayBubbleOffsets(0f, 0f), dayBubbleDragOffsets(0f, true, true))

        val forward = dayBubbleDragOffsets(0.5f, hasSameWeekPrevious = true, hasSameWeekNext = true)
        assertEquals(0.5f * DRAG_HEAD_LEAD, forward.head, 1e-4f)
        assertEquals(0.5f * DRAG_TAIL_LEAD, forward.tail, 1e-4f)

        val backward = dayBubbleDragOffsets(-0.5f, hasSameWeekPrevious = true, hasSameWeekNext = true)
        assertEquals(-0.5f * DRAG_HEAD_LEAD, backward.head, 1e-4f)
        assertEquals(-0.5f * DRAG_TAIL_LEAD, backward.tail, 1e-4f)

        val edgeNext = dayBubbleDragOffsets(0.5f, hasSameWeekPrevious = true, hasSameWeekNext = false)
        assertEquals(0.5f * EDGE_HEAD_LEAN, edgeNext.head, 1e-4f)
        assertEquals(0.5f * EDGE_TAIL_LEAN, edgeNext.tail, 1e-4f)

        val edgePrev = dayBubbleDragOffsets(-0.5f, hasSameWeekPrevious = false, hasSameWeekNext = true)
        assertEquals(-0.5f * EDGE_HEAD_LEAN, edgePrev.head, 1e-4f)
        assertEquals(-0.5f * EDGE_TAIL_LEAN, edgePrev.tail, 1e-4f)
    }

    @Test
    fun `气泡聚焦度 落点1 中点0_5 远距离0`() {
        assertEquals(1f, dayBubbleFocus(2f, 2), 1e-4f)
        assertEquals(0.5f, dayBubbleFocus(1.5f, 2), 1e-4f)
        assertEquals(0.5f, dayBubbleFocus(2.5f, 2), 1e-4f)
        assertEquals(0f, dayBubbleFocus(0.9f, 2), 1e-4f)
        assertEquals(0f, dayBubbleFocus(3f, 2), 1e-4f)
    }

    @Test
    fun `日期条槽位矩形 多列位置与缩放对称`() {
        assertEquals(Rect.Zero, daySlotRect(0f, 0, 500f, 60f, 4f))
        assertEquals(Rect.Zero, daySlotRect(0f, 5, 0f, 60f, 4f))
        assertEquals(Rect.Zero, daySlotRect(0f, 5, 500f, 0f, 4f))

        // 5 列，宽 516，间距 4 -> cellW = (516 - 16) / 5 = 100
        val first5 = daySlotRect(0f, 5, 516f, 60f, 4f)
        val last5 = daySlotRect(4f, 5, 516f, 60f, 4f)
        assertEquals(0f, first5.left, 1e-4f)
        assertEquals(100f, first5.right, 1e-4f)
        assertEquals(416f, last5.left, 1e-4f)
        assertEquals(516f, last5.right, 1e-4f)

        // 6 列，宽 620，间距 4 -> cellW = (620 - 20) / 6 = 100
        val sixth = daySlotRect(5f, 6, 620f, 60f, 4f)
        assertEquals(520f, sixth.left, 1e-4f)
        assertEquals(620f, sixth.right, 1e-4f)

        // 7 列，宽 724，间距 4 -> cellW = (724 - 24) / 7 = 100
        val seventh = daySlotRect(6f, 7, 724f, 60f, 4f)
        assertEquals(624f, seventh.left, 1e-4f)
        assertEquals(724f, seventh.right, 1e-4f)

        // 缩放围绕中心对称
        val scaled = daySlotRect(2f, 5, 516f, 60f, 4f, scaleX = 1.2f, scaleY = 0.8f)
        val base = daySlotRect(2f, 5, 516f, 60f, 4f)
        assertEquals(base.center.x, scaled.center.x, 1e-4f)
        assertEquals(base.center.y, scaled.center.y, 1e-4f)
        assertEquals(120f, scaled.width, 1e-4f)
        assertEquals(48f, scaled.height, 1e-4f)
    }

    @Test
    fun `日期条连续周轴 拖拽方向与可见周间距正确且边界不露空周`() {
        val nextAxis = stripAxisTargetPosition(week = 2, progress = 0.5f)
        assertEquals(2f + 0.5f * STRIP_DRAG_WIDTH_FRACTION, nextAxis, 1e-4f)
        assertEquals(listOf(2, 3), visibleAxisPageIndices(nextAxis, pageCount = 6, maxSwipeIndex = 4))

        val prevAxis = stripAxisTargetPosition(week = 2, progress = -0.5f)
        assertEquals(2f - 0.5f * STRIP_DRAG_WIDTH_FRACTION, prevAxis, 1e-4f)
        assertEquals(listOf(1, 2), visibleAxisPageIndices(prevAxis, pageCount = 6, maxSwipeIndex = 4))

        // 相邻两周在轴上的坐标差恒为 1（换算像素即 1.0W，不可能重叠）
        assertEquals(1f, (3 - nextAxis) - (2 - nextAxis), 1e-4f)
        assertEquals(1f, (2 - prevAxis) - (1 - prevAxis), 1e-4f)

        // 边界方向阻尼不露出第 0 周之前或 maxSwipeIndex 之后的空周
        val leftEdge = stripAxisTargetPosition(week = 0, progress = -0.2f)
        assertEquals(listOf(0), visibleAxisPageIndices(leftEdge, pageCount = 6, maxSwipeIndex = 4))
        val rightEdge = stripAxisTargetPosition(week = 4, progress = 0.2f)
        assertEquals(listOf(4), visibleAxisPageIndices(rightEdge, pageCount = 6, maxSwipeIndex = 4))
    }
}
