package com.luolit.app.feature.overview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 时间轴的比例映射。
 *
 * 最容易错的不是「课与课之间谁高谁低」，而是**当前时间不在课程范围内**：
 * 凌晨打开概览时，今天第一节课在 16:30，`now` 早于轴的起点；
 * 如果把它塞进最后一段，会画到课程轴底部，和「下一节 · 15 小时 23 分后」直接矛盾。
 */
class TimelineLayoutTest {

    private val spans = listOf(16 * 60 + 30 to 18 * 60 + 10)
    private val layout = TimelineLayout(
        timeSlotsOfSpans(dayBoundsOfSpans(spans), spans),
    )

    @Test
    fun `现在早于当天第一节课时落在轴顶部`() {
        assertEquals(0f, layout.fractionOf(1 * 60 + 7), 0.0001f)
    }

    @Test
    fun `现在晚于当天最后一节课时落在轴底部`() {
        assertEquals(1f, layout.fractionOf(23 * 60), 0.0001f)
    }

    @Test
    fun `现在落在课程区间内时按真实位置映射`() {
        val start = layout.fractionOf(16 * 60 + 30)
        val end = layout.fractionOf(18 * 60 + 10)
        assertTrue("课程起点应在轴中间：$start", start > 0f && start < 1f)
        assertTrue("课程终点应晚于起点：$end", end > start)
    }
}
