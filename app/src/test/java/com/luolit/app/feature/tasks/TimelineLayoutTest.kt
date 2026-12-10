package com.luolit.app.feature.tasks

import com.luolit.app.model.ScheduledTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineLayoutTest {
    @Test
    fun `同类型共用一条轨道而重叠任务自动错开`() {
        val groups = timelineGroups(
            listOf(
                ScheduledTask(name = "单词", category = "学习", startDay = 1, endDay = 4, time = "08:00"),
                ScheduledTask(name = "复习", category = "学习", startDay = 2, endDay = 3, time = "08:00"),
                ScheduledTask(name = "阅读", category = "学习", startDay = 5, time = "08:00"),
                ScheduledTask(name = "散步", category = "生活", startDay = 2),
            ),
        )
        val lanes = layoutTimeline(groups, 1f)
        assertEquals(2, lanes.size)
        val learning = lanes.first { it.name == "学习" }.bars.associateBy { it.task.task.name }
        assertEquals(learning.getValue("单词").top, learning.getValue("阅读").top, .001f)
        assertTrue(learning.getValue("复习").top >= learning.getValue("单词").top + timelineBarHeight(1f))
    }

    @Test
    fun `放大同时增加日期栏宽和定时任务的分钟间隔`() {
        val groups = timelineGroups(
            listOf(
                ScheduledTask(name = "早餐", category = "生活", startDay = 1, time = "08:00"),
                ScheduledTask(name = "晚餐", category = "生活", startDay = 1, time = "18:00"),
            ),
        )
        val overview = layoutTimeline(groups, 1f).single()
        val detailed = layoutTimeline(groups, 10f).single()
        assertEquals(100f, timelineDayWidth(700f, 1f), .001f)
        assertTrue(timelineDayWidth(700f, 4f) > timelineDayWidth(700f, 1f))
        assertNull(timelineTimeStep(overview.timedHeight))
        assertTrue(timelineTimeStep(detailed.timedHeight)!! <= 120)
        assertEquals(10f / 24 * detailed.timedHeight, detailed.timeAt(1080) - detailed.timeAt(480), .001f)
    }

    @Test
    fun `缩放锚点留在原来的类型轨道内`() {
        val groups = timelineGroups(
            listOf(
                ScheduledTask(name = "复习", category = "A", startDay = 1, time = "08:00"),
                ScheduledTask(name = "跑步", category = "B", startDay = 1, time = "20:00"),
            ),
        )
        val overview = layoutTimeline(groups, 1f)
        val enlarged = layoutTimeline(groups, 8f)
        val second = overview[1]
        val y = timelineAnchorY(overview, enlarged, (second.top + second.bottom) / 2)
        assertEquals((enlarged[1].top + enlarged[1].bottom) / 2, y, .001f)
    }
}
