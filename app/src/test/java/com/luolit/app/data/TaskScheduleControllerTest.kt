package com.luolit.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.data.campus.TaskScheduleController
import com.luolit.app.model.ScheduledTask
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
    fun `允许普通网址与应用包名并阻止直接打开其他 URI`() {
        val task = ScheduledTask(name = "查询", startDay = first)
        assertNull(task.copy(target = "https://example.com/path").validationError())
        assertNull(task.copy(targetIsApp = true, target = "com.android.settings").validationError())
        assertNotNull(task.copy(target = "file:///sdcard/test").validationError())
        assertNotNull(task.copy(targetIsApp = true, target = "com.android/.Settings").validationError())
    }
}
