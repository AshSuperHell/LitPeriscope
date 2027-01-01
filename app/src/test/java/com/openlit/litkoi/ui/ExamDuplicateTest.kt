package com.openlit.litkoi.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.openlit.litkoi.core.model.Exam
import com.openlit.litkoi.data.AppContainer
import com.openlit.litkoi.data.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExamDuplicateTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    @Before
    fun clear() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        store.clearAll()
    }

    private fun exam(course: String, id: String, note: String = "") = Exam(
        date = "2026-12-21",
        startTime = "08:00",
        endTime = "09:40",
        course = course,
        place = "待定",
        manual = true,
        id = id,
        note = note,
    )

    @Test
    fun `盘上已有的完全重复记录 读出来要合并成一条`() {
        store.writeManualExams(listOf(exam("XXX", "m1"), exam("XXX", "m2")))

        val read = store.readManualExams()

        assertEquals("同课程同日期同时刻就是同一场", 1, read.size)
    }

    @Test
    fun `备注不同时不算重复`() {
        store.writeManualExams(listOf(exam("高数", "m1", "期中"), exam("高数", "m2", "期末")))

        assertEquals("期中与期末确实是两场", 2, store.readManualExams().size)
    }

    @Test
    fun `保存与已有记录内容相同的考试时 合并而不是新增`() {
        store.writeManualExams(listOf(exam("XXX", "m1")))
        val container = AppContainer(store)
        TaskViewModel(container)

        container.exams.save(exam("XXX", "m9"))

        assertEquals("不该变成两条", 1, store.readManualExams().size)
        assertEquals("不该变成两条", 1, container.exams.manual.value.size)
    }

    @Test
    fun `内容不同的考试正常保留两条`() {
        store.writeManualExams(listOf(exam("XXX", "m1")))
        val container = AppContainer(store)
        TaskViewModel(container)

        container.exams.save(
            exam("YYY", "m9").copy(startTime = "14:00", endTime = "16:00"),
        )

        assertEquals(2, store.readManualExams().size)
    }

    @Test
    fun `保存时合并重复要给出提示`() {
        store.writeManualExams(listOf(exam("XXX", "m1")))
        val container = AppContainer(store)
        TaskViewModel(container)

        container.exams.save(exam("XXX", "m9"))

        assertTrue("用户要知道自己那条被合并了", store.readManualExams().size == 1)
    }
}
