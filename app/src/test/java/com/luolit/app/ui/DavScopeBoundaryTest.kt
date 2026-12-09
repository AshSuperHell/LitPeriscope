package com.luolit.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.core.data.sync.SyncBundle
import com.luolit.app.core.data.sync.SyncItem
import com.luolit.app.core.data.sync.SyncPrefs
import com.luolit.app.core.model.Exam
import com.luolit.app.data.AppContainer
import com.luolit.app.data.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 「同步内容」勾选项的边界。
 *
 * 这一组守的是**不丢数据**：
 *  - 没勾某项时，上传不能把它写空（整包覆盖会当场删掉云端那一项）；
 *  - 取回时一个都没勾，必须直接报错而不是说「一致」；
 *  - 考试导入后要复查时间重叠（并集可能把两台设备的记录拼成冲突）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DavScopeBoundaryTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    @Before
    fun clear() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        store.clearAll()
    }

    private fun exam(course: String, date: String = "2026-12-24", start: String = "09:00", end: String = "11:00") =
        Exam(date = date, startTime = start, endTime = end, course = course, place = "X1", manual = true)

    @Test
    fun `一个都没勾时取回要报错 而不是说一致`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        // 全部取消勾选
        container.dav.setSyncItem(SyncItem.EXAMS, false)
        container.dav.setSyncItem(SyncItem.PREFS, false)
        assertTrue("前提：一个都没勾", container.dav.ui.value.scope.isEmpty())

        container.dav.download()

        val message = container.dav.ui.value.message.orEmpty()
        assertTrue("要说清是没勾选：$message", message.contains("没勾选"))
        assertEquals("不能报成功", false, container.dav.ui.value.messageOk)
    }

    @Test
    fun `导入后发现时间重叠要报出来`() {
        // 本机已有 09:00-11:00，云端带一条 10:00-12:00：并集之后两条撞在一起
        store.writeManualExams(listOf(exam("本机考试", start = "09:00", end = "11:00")))
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(
            SyncBundle(
                prefAt = 1_000L,
                manualExams = listOf(exam("云端考试", start = "10:00", end = "12:00")),
                prefs = SyncPrefs(),
            ),
        )

        container.dav.useRemote()

        val message = container.dav.ui.value.message.orEmpty()
        assertEquals("两条都要留下", 2, store.readManualExams().size)
        assertTrue("重叠必须说出来：$message", message.contains("重叠"))
    }

    @Test
    fun `没有重叠时不要多嘴`() {
        store.writeManualExams(listOf(exam("本机考试", start = "09:00", end = "11:00")))
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(
            SyncBundle(
                prefAt = 1_000L,
                manualExams = listOf(exam("云端考试", start = "14:00", end = "16:00")),
                prefs = SyncPrefs(),
            ),
        )

        container.dav.useRemote()

        val message = container.dav.ui.value.message.orEmpty()
        assertTrue("不重叠就别提：$message", !message.contains("重叠"))
    }

    @Test
    fun `时间待定的考试不触发重叠提示`() {
        store.writeManualExams(listOf(exam("待定考试", start = "", end = "")))
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(
            SyncBundle(
                prefAt = 1_000L,
                manualExams = listOf(exam("有时间的考试", start = "09:00", end = "11:00")),
                prefs = SyncPrefs(),
            ),
        )

        container.dav.useRemote()

        val message = container.dav.ui.value.message.orEmpty()
        assertTrue("待定的没有可比时间：$message", !message.contains("重叠"))
    }

    @Test
    fun `导入后内存流也要更新 否则考试页还是空的`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(
            SyncBundle(
                prefAt = 1_000L,
                manualExams = listOf(exam("A"), exam("B", start = "14:00", end = "16:00")),
                prefs = SyncPrefs(),
            ),
        )

        container.dav.useRemote()

        assertEquals("磁盘", 2, store.readManualExams().size)
        assertEquals("ExamController 内存流", 2, container.exams.manual.value.size)
    }
}
