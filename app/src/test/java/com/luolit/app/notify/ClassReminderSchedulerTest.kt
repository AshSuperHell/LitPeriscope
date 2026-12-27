package com.luolit.app.notify

import com.luolit.app.core.model.Lesson
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.TimetableData
import com.luolit.app.core.model.User
import com.luolit.app.core.model.Week
import com.luolit.app.core.model.WeekDay
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 课前 15 分钟提醒调度算法测试。
 */
class ClassReminderSchedulerTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun snapshotWith(vararg lessons: Lesson): Snapshot {
        val week = Week(
            no = 14,
            monday = "2026-11-30",
            sunday = "2026-12-06",
            days = (0 until 7).map { WeekDay("2026-12-0${it + 1}", it + 1) },
            lessons = lessons.toList(),
        )
        return Snapshot(
            data = TimetableData(weeks = listOf(week)),
            user = User("张三", "B24000001"),
        )
    }

    @Test
    fun `挑选最近一节未开课的课程并在开课前15分钟触发`() {
        val l1 = Lesson("2026-11-30", 1, "08:00", "09:40", 1, 2, 2, "高等数学", "王老师", "教三 302", 14)
        val l2 = Lesson("2026-11-30", 1, "10:00", "11:40", 3, 4, 2, "大学物理", "李老师", "教二 105", 14)
        val snap = snapshotWith(l2, l1)

        val now = LocalDateTime.of(2026, 11, 30, 7, 30).atZone(zone).toInstant().toEpochMilli()
        val next = ClassReminderScheduler.findNextReminder(snap, now, zone = zone)

        assertNotNull(next)
        assertEquals("高等数学", next!!.course)
        assertEquals("教三 302", next.place)
        val expectedTrigger = LocalDateTime.of(2026, 11, 30, 7, 45).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedTrigger, next.triggerAt)
    }

    @Test
    fun `已触发或已进入15分钟窗口的课程跳过并顺延到下一节`() {
        val l1 = Lesson("2026-11-30", 1, "08:00", "09:40", 1, 2, 2, "高等数学", "王老师", "教三 302", 14)
        val l2 = Lesson("2026-11-30", 1, "10:00", "11:40", 3, 4, 2, "大学物理", "李老师", "教二 105", 14)
        val snap = snapshotWith(l1, l2)

        // 07:45 触发窗口已到，且 l1 已通知过 -> 排到 09:45（10:00 的大学物理）
        val now = LocalDateTime.of(2026, 11, 30, 7, 45).atZone(zone).toInstant().toEpochMilli()
        val next = ClassReminderScheduler.findNextReminder(
            snap,
            now,
            lastNotifiedKey = "2026-11-30|08:00|高等数学",
            zone = zone,
        )

        assertNotNull(next)
        assertEquals("大学物理", next!!.course)
    }

    @Test
    fun `空课表返回 null`() {
        assertNull(ClassReminderScheduler.findNextReminder(null, System.currentTimeMillis(), zone = zone))
    }

    @Test
    fun `长假期间每日重查可在开学前进入提醒窗口`() {
        val first = Lesson("2026-11-30", 1, "08:00", "09:40", 1, 2, 2, "第一节课", "", "", 1)
        val snapshot = snapshotWith(first)
        val start = LocalDateTime.of(2026, 11, 1, 7, 30).atZone(zone)
        assertNull(ClassReminderScheduler.findNextReminder(snapshot, start.toInstant().toEpochMilli(), zone = zone))
        val next = (1L..29L).firstNotNullOfOrNull { day ->
            ClassReminderScheduler.findNextReminder(
                snapshot, start.plusDays(day).toInstant().toEpochMilli(), zone = zone,
            )
        }
        assertEquals("第一节课", next?.course)
        assertEquals(
            LocalDateTime.of(2026, 11, 30, 7, 45).atZone(zone).toInstant().toEpochMilli(),
            next?.triggerAt,
        )
    }
}
