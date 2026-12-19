package com.luolit.app.feature.overview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 状态轴的紧凑排期分组：不重叠的日程各自上下成行，时间重叠的才分列并排。
 */
class OverviewTimelineAxisTest {

    private fun node(
        start: Int,
        end: Int,
        course: String,
        isExam: Boolean = false,
    ) = TimelineNodeUi.Lesson(
        startTime = "%02d:%02d".format(start / 60, start % 60),
        endTime = "%02d:%02d".format(end / 60, end % 60),
        startMinute = start,
        endMinute = end,
        course = course,
        sectionLabel = "",
        place = "",
        phase = LessonPhase.Upcoming,
        colorIndex = 0,
        pill = "",
        footer = null,
        isExam = isExam,
    )

    @Test
    fun `不重叠的课程各自独立成行`() {
        val rows = timelineAxisRows(
            listOf(
                node(8 * 60, 9 * 60 + 40, "高等数学"),
                node(10 * 60, 11 * 60 + 40, "算法设计与分析"),
            ),
        )
        assertEquals(2, rows.size)
        rows.forEach { row ->
            val cluster = (row as TimelineAxisRow.Events).cluster
            assertEquals(1, cluster.events.size)
            assertEquals(1, cluster.columns.size)
        }
    }

    @Test
    fun `时间重叠的日程分到不同列且保留完整事件`() {
        val rows = timelineAxisRows(
            listOf(
                node(0, 8 * 60 + 50, "考试 · TEST", isExam = true),
                node(7 * 60 + 50, 10 * 60 + 40, "考试 · A1", isExam = true),
                node(10 * 60, 11 * 60 + 40, "算法设计与分析"),
            ),
        )
        val cluster = (rows.single() as TimelineAxisRow.Events).cluster
        assertEquals(3, cluster.events.size)
        assertEquals(2, cluster.columns.size)
        assertEquals(
            listOf("考试 · TEST", "算法设计与分析"),
            cluster.columns[0].map { it.node.course },
        )
        assertEquals(listOf("考试 · A1"), cluster.columns[1].map { it.node.course })
        assertTrue(cluster.events.all { it.node.course.isNotBlank() })
    }
}
