package com.openlit.litkoi.feature.overview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
