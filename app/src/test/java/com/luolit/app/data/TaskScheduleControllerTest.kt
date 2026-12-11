package com.luolit.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.data.campus.TaskScheduleController
import com.luolit.app.model.ScheduledTask
import com.luolit.app.model.TaskViewMode
import com.luolit.app.model.TimeSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TaskScheduleControllerTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val first = LocalDate.of(2026, 12, 1).toEpochDay()

    @Before
    fun clearTasks() {
        context.getSharedPreferences("task_schedule", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `重复导入保留本地修改与勾选并加入新的日历实例`() {
        val firstEvent = ScheduledTask(id = "calendar:42:1000", name = "会议", startDay = first)
        val nextEvent = firstEvent.copy(id = "calendar:42:2000", startDay = first + 1, endDay = first + 1)
        val controller = TaskScheduleController(context)
        assertEquals(1, controller.importCalendarTasks(listOf(firstEvent, firstEvent)))
        controller.save(firstEvent.copy(name = "已修改的会议"))
        controller.complete(firstEvent.id, first, true)
        assertEquals(1, controller.importCalendarTasks(listOf(firstEvent, nextEvent)))

        val persisted = TaskScheduleController(context).tasks.value
        assertEquals(listOf("已修改的会议", "会议"), persisted.map { it.name })
        assertEquals(setOf(first), persisted.first().completedDays)
    }

    @Test
    fun `持续任务包括结束日且每天独立完成 重启后保留类型和勾选`() {
        val controller = TaskScheduleController(context)
        controller.save(ScheduledTask(name = " 背单词 ", startDay = first, endDay = first + 3, category = " 英语 "))
        val id = controller.tasks.value.single().id
        controller.complete(id, first, true)
        controller.complete(id, first + 3, true)
        controller.complete(id, first + 4, true)

        val task = TaskScheduleController(context).tasks.value.single()
        assertEquals("背单词", task.name)
        assertEquals("英语", task.category)
        assertTrue(task.occursOn(first + 3))
        assertFalse(task.occursOn(first + 4))
        assertEquals(setOf(first, first + 3), task.completedDays)
    }

    @Test
    fun `编辑保留范围内完成日期且修改类型不会创建重复任务`() {
        val controller = TaskScheduleController(context)
        controller.save(ScheduledTask(name = "读书", startDay = first, endDay = first + 3, category = "复习"))
        val task = controller.tasks.value.single()
        controller.complete(task.id, first, true)
        controller.complete(task.id, first + 1, true)
        controller.save(task.copy(category = "阅读", endDay = first))

        val edited = controller.tasks.value.single()
        assertEquals(task.id, edited.id)
        assertEquals("阅读", edited.category)
        assertEquals(setOf(first), edited.completedDays)
        controller.complete(edited.id, first, false)
        assertTrue(controller.tasks.value.single().completedDays.isEmpty())
        controller.delete(edited.id)
        assertTrue(TaskScheduleController(context).tasks.value.isEmpty())
    }

    @Test
    fun `任务自选颜色持久化且总进度按全部排期判断完成`() {
        val controller = TaskScheduleController(context)
        val task = ScheduledTask(id = "colored", name = "背单词", startDay = first, endDay = first + 2,
            excludedDays = setOf(first + 1), colorArgb = 0xFF526ED8.toInt())
        controller.save(task)
        controller.complete(task.id, first, true)
        assertFalse(controller.tasks.value.single().isFullyCompleted)
        assertEquals(1L, controller.tasks.value.single().completedOccurrenceCount)
        assertEquals(2L, controller.tasks.value.single().occurrenceCount)
        controller.complete(task.id, first + 2, true)
        val saved = TaskScheduleController(context).tasks.value.single()
        assertEquals(task.colorArgb, saved.colorArgb)
        assertTrue(saved.isFullyCompleted)
        assertFalse(saved.withSelectedDays(emptySet()).isFullyCompleted)
    }

    @Test
    fun `清空排期会保留任务且可在之后重新选择日期`() {
        val controller = TaskScheduleController(context)
        val initial = ScheduledTask(id = "unscheduled", name = "背单词", startDay = first, endDay = first + 4)
        controller.save(initial)
        controller.save(initial.withSelectedDays(emptySet()), initial)

        val cleared = TaskScheduleController(context).tasks.value.single()
        assertEquals(initial.id, cleared.id)
        assertEquals(initial.name, cleared.name)
        assertFalse(cleared.hasOccurrences)
        assertTrue(cleared.occurrenceDays().none())

        controller.save(cleared.withSelectedDays(setOf(first + 5, first + 8)), cleared)
        val restored = TaskScheduleController(context).tasks.value.single()
        assertEquals(initial.id, restored.id)
        assertEquals(listOf(first + 5, first + 8), restored.occurrenceDays().toList())
    }

    @Test
    fun `保存日期段与零散日期时仍保留断开的间隔`() {
        val controller = TaskScheduleController(context)
        val selected = (first..first + 9).toSet() + (first + 12..first + 14) + (first + 18)
        val initial = ScheduledTask(id = "gaps", name = "背单词", startDay = first)
        controller.save(initial)
        val draft = initial.withSelectedDays(selected)
        controller.save(draft, initial)
        val task = TaskScheduleController(context).tasks.value.single()

        assertEquals(selected, task.occurrenceDays().toSet())
        assertEquals(19L, task.scheduleDurationDays)
        assertEquals(14L, task.occurrenceCount)
        assertFalse(task.occursOn(first + 10))
        assertFalse(task.occursOn(first + 11))
    }

    @Test
    fun `单日调时和移除只更新该日且其余日期不前移`() {
        val controller = TaskScheduleController(context)
        val task = ScheduledTask(id = "days", name = "背单词", startDay = first, endDay = first + 3,
            startTime = "09:00", endTime = "10:00")
        controller.save(task)
        controller.complete(task.id, first + 1, true)
        controller.complete(task.id, first + 3, true)
        controller.setOccurrenceTime(task.id, first + 1, TimeSlot("", ""))
        controller.setOccurrenceTime(task.id, first + 2, TimeSlot("12:00", "13:00"))
        assertTrue(controller.tasks.value.single().slotOn(first + 1).allDay)
        controller.removeOccurrence(task.id, first + 1)

        val updated = TaskScheduleController(context).tasks.value.single()
        assertEquals(listOf(first, first + 2, first + 3), updated.occurrenceDays().toList())
        assertEquals(setOf(first + 3), updated.completedDays)
        assertEquals(TimeSlot("12:00", "13:00"), updated.slotOn(first + 2))
        assertEquals(TimeSlot("09:00", "10:00"), updated.slotOn(first + 3))
        assertEquals(listOf(first + 2), updated.dayTimes.map { it.day })
    }

    @Test
    fun `即时编辑用固定标识更新同一任务并保留已拖动的日期`() {
        val controller = TaskScheduleController(context)
        val initial = ScheduledTask(id = "autosave-test", name = "背", startDay = first)
        controller.save(initial)
        val named = initial.copy(name = "背单词")
        controller.save(named, initial)
        assertTrue(controller.moveOccurrence(named.id, first, first + 1, .5f))
        controller.save(named.copy(note = "十分钟"), named)

        val task = TaskScheduleController(context).tasks.value.single()
        assertEquals(initial.id, task.id)
        assertEquals("背单词", task.name)
        assertEquals("十分钟", task.note)
        assertEquals(first + 1, task.startDay)
    }

    @Test
    fun `允许普通网址与应用包名并阻止直接打开其他 URI`() {
        val task = ScheduledTask(name = "查询", startDay = first)
        assertNull(task.copy(target = "https://example.com/path").validationError())
        assertNull(task.copy(targetIsApp = true, target = "com.android.settings").validationError())
        assertNotNull(task.copy(target = "file:///sdcard/test").validationError())
        assertNotNull(task.copy(targetIsApp = true, target = "com.android/.Settings").validationError())
    }

    @Test
    fun `一条坏记录只跳过它 其余任务照常读出来`() {
        val prefs = context.getSharedPreferences("task_schedule", Context.MODE_PRIVATE)
        // 第二条缺 startDay（没有默认值），整份解析会失败；逐条解析只该丢它
        prefs.edit().putString(
            "tasks",
            """[{"name":"好","startDay":1},{"name":"坏"},{"name":"也好","startDay":2}]""",
        ).commit()

        val tasks = TaskScheduleController(context).tasks.value

        assertEquals(listOf("好", "也好"), tasks.map { it.name })
    }

    @Test
    fun `时段必须有结束且晚于开始`() {
        val base = ScheduledTask(name = "读书", startDay = first)

        assertNull(base.copy(startTime = "08:00", endTime = "09:00").validationError())
        assertEquals(
            "结束不能早于开始",
            "结束时间须晚于开始时间",
            base.copy(startTime = "09:00", endTime = "08:00").validationError(),
        )
        assertEquals(
            "只有结束没有开始也算错",
            "结束时间不能单独设置",
            base.copy(endTime = "09:00").validationError(),
        )
    }

    @Test
    fun `恢复当天只清当天时段 冷启动后仍保留其他覆盖`() {
        val controller = TaskScheduleController(context)
        controller.save(ScheduledTask(name = "读书", startDay = first, endDay = first + 2, startTime = "08:00", endTime = "09:00"))
        val id = controller.tasks.value.single().id
        controller.setTimeRange(id, first..first, "10:00", "11:00")
        controller.setTimeRange(id, first + 1..first + 1, "20:00", "21:00")
        controller.clearDayTime(id, first)

        val reopened = TaskScheduleController(context).tasks.value.single()
        assertEquals("08:00–09:00", reopened.slotOn(first).label)
        assertEquals("20:00–21:00", reopened.slotOn(first + 1).label)
    }

    @Test
    fun `拒绝倒序时段并只保留有效日期内的时段覆盖`() {
        val controller = TaskScheduleController(context)
        controller.save(ScheduledTask(name = "复习", startDay = first, endDay = first + 2))
        val task = controller.tasks.value.single()
        controller.setTimeRange(task.id, first..first, "20:00", "09:00")
        assertTrue(controller.tasks.value.single().dayTimes.isEmpty())
        controller.setTimeRange(task.id, first - 1..first + 3, "20:00", "21:00")
        assertEquals(listOf(first, first + 1, first + 2), controller.tasks.value.single().dayTimes.map { it.day })
        controller.save(task.copy(endDay = first))
        assertEquals(listOf(first), controller.tasks.value.single().dayTimes.map { it.day })
    }

    @Test
    fun `拖动重复任务只移动这一日并一起迁移打卡和时段`() {
        val controller = TaskScheduleController(context)
        controller.save(ScheduledTask(name = "复习", startDay = first, endDay = first + 2))
        val id = controller.tasks.value.single().id
        controller.setTimeRange(id, first + 1..first + 1, "08:00", "09:00")
        controller.complete(id, first + 1, true)

        assertFalse(controller.moveOccurrence(id, first + 1, first + 2, .8f))
        assertTrue(controller.moveOccurrence(id, first + 1, first + 4, .8f))
        val reopened = TaskScheduleController(context).tasks.value.single()
        assertEquals(listOf(first, first + 2, first + 4), reopened.occurrenceDays().toList())
        assertEquals("08:00–09:00", reopened.slotOn(first + 4).label)
        assertEquals(setOf(first + 4), reopened.completedDays)
        assertEquals(.8f, reopened.dayPositions.getValue(first + 4).fraction, .001f)
    }

    @Test
    fun `单次任务横拖改日期 同日拖动只改左右顺序`() {
        val controller = TaskScheduleController(context)
        controller.save(ScheduledTask(name = "一次", startDay = first, startTime = "08:00", endTime = "10:00"))
        val id = controller.tasks.value.single().id
        controller.moveOccurrence(id, first, first + 3, .2f)
        controller.moveOccurrence(id, first + 3, first + 3, .9f)
        val task = TaskScheduleController(context).tasks.value.single()
        assertEquals(listOf(first + 3), task.occurrenceDays().toList())
        assertEquals("08:00–10:00", task.slotOn(first + 3).label)
        assertEquals(.9f, task.dayPositions.getValue(first + 3).fraction, .001f)
    }

    @Test
    fun `视图模式记住上次选择`() {
        val controller = TaskScheduleController(context)
        controller.setViewMode(TaskViewMode.Schedule)

        assertEquals(
            "下次打开要保持上次的视图",
            TaskViewMode.Schedule,
            TaskScheduleController(context).viewMode.value,
        )
        // 没存过时默认执行模式：日常最高频的动作是打卡，不是编辑
        controller.setViewMode(TaskViewMode.Execute)
        assertEquals(TaskViewMode.Execute, TaskScheduleController(context).viewMode.value)
    }
}
