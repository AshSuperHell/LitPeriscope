package com.luolit.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.core.data.sync.SyncBundle
import com.luolit.app.core.data.sync.SyncPrefs
import com.luolit.app.core.model.Exam
import com.luolit.app.data.AppContainer
import com.luolit.app.data.Store
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 「云端有考试、本机没有」这一路的落盘与界面刷新。
 *
 * 真机上撞到过：云端 4 场、本机 0 场，点「用云端覆盖本机」之后考试页还是空的。
 * 这里同时断言**磁盘**和 `ExamController` 的内存流 —— 只写盘不刷新界面，
 * 用户看到的就是「点了没反应」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DavRemoteImportTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    @Before
    fun clear() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        store.clearAll()
    }

    private fun exam(n: Int) = Exam(
        date = "2026-07-0$n",
        startTime = "09:00",
        endTime = "11:00",
        course = "课程$n",
        place = "X1",
        manual = true,
        id = "m$n",
    )

    private fun bundle(count: Int) = SyncBundle(
        prefAt = 1_000L,
        from = "V2339FA",
        manualExams = (1..count).map(::exam),
        prefs = SyncPrefs(),
    )

    @Test
    fun `云端有4场本机没有时 用云端覆盖本机要落盘并刷新内存流`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        assertEquals("前提：本机一场都没有", 0, store.readManualExams().size)

        container.dav.setPendingForTest(bundle(4))
        container.dav.useRemote()

        assertEquals("磁盘上要有 4 场", 4, store.readManualExams().size)
        assertEquals(
            "ExamController 的内存流也要跟着变，否则考试页还是空的",
            4,
            container.exams.manual.value.size,
        )
    }

    @Test
    fun `取回之后再说取回 不应该判成一致`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(bundle(4))
        container.dav.useRemote()

        // 落盘之后再算一次「内容是否一致」：现在应该真的相等
        val remote = bundle(4)
        val local = store.readManualExams()
        assertEquals(4, local.size)
        assertEquals(
            "落盘后两边就该是同一批",
            true,
            com.luolit.app.core.data.sync.SyncMerge.sameExams(local, remote.manualExams),
        )
    }

    @Test
    fun `导入结果要说清本机现有几场`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(bundle(4))
        container.dav.useRemote()

        val message = container.dav.ui.value.message.orEmpty()
        // 只说「已导入」而不说条数时，写盘失败和没勾选看起来一模一样
        assertEquals("要报出实际场数：$message", true, message.contains("4 场"))
        assertEquals("这一次是成功的：$message", true, container.dav.ui.value.messageOk)
    }

    @Test
    fun `没勾选手动考试时要说清为什么没导入`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        // 只同步设置：考试那部分本来就不该动
        container.dav.setSyncItem(com.luolit.app.core.data.sync.SyncItem.EXAMS, false)
        container.dav.setPendingForTest(bundle(4))
        container.dav.useRemote()

        val message = container.dav.ui.value.message.orEmpty()
        assertEquals("考试不该被写进来", 0, store.readManualExams().size)
        assertEquals("要说明是没勾选：$message", true, message.contains("没勾选"))
    }
}
