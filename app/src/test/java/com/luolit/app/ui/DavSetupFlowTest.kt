package com.luolit.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.core.data.sync.SyncBundle
import com.luolit.app.core.data.sync.SyncPrefs
import com.luolit.app.core.model.Exam
import com.luolit.app.data.AppContainer
import com.luolit.app.data.Store
import com.luolit.app.model.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 从网盘恢复数据。
 *
 * 同步包里只剩**手动考试与设置**——课表、余额这些官网能重新拉，不再进包。
 * 所以「恢复」在这里的含义是「把手敲的考试和调好的设置带过来」，
 * 不是「把课表搬过来」。换设备仍然要各自登录一次教务。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DavSetupFlowTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    @Before
    fun clear() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        store.clearAll()
    }

    private fun exam(course: String) = Exam(
        date = "2026-12-20",
        startTime = "09:00",
        endTime = "11:00",
        course = course,
        place = "A101",
    )

    private fun bundle() = SyncBundle(
        prefAt = 1_000L,
        manualExams = listOf(exam("数据结构")),
        prefs = SyncPrefs(themeMode = "Dark"),
    )

    @Test
    fun `导入后考试落盘 且不会把人推回登录门`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        assertEquals("全新设备该停在登录门", Phase.NeedLogin, container.edu.ui.value.phase)

        container.dav.setPendingForTest(bundle())
        container.dav.confirmImport()

        assertEquals("考试要落盘", 1, store.readManualExams().size)
        assertEquals("设置要落盘", "Dark", store.preference.themeMode)
        assertEquals("导入本身不改变登录阶段", Phase.NeedLogin, container.edu.ui.value.phase)
    }

    @Test
    fun `取消导入不写盘`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(bundle())
        container.dav.cancelPending()

        assertTrue("取消之后不该留下考试", store.readManualExams().isEmpty())
        assertNull("待确认要清掉，否则弹层会一直挡着", container.dav.ui.value.pending)
    }

    @Test
    fun `确认之后再收到取消不会把消息改回去`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(bundle())
        container.dav.confirmImport()

        val imported = container.dav.ui.value.message
        assertTrue("导入后要说「已导入」：$imported", imported!!.startsWith("已导入"))

        // `MochiConfirmationDialog` 点任何按钮都是「先 onClick、再 onDismissRequest」，
        // 所以界面点完「导入」还会再调一次取消。这一次不许改任何状态。
        container.dav.cancelPending()

        assertEquals("取消要幂等，否则数据进去了界面却说没导", imported, container.dav.ui.value.message)
        assertNull(container.dav.ui.value.pending)
    }

    @Test
    fun `导入时考试取并集 不会冲掉本机已有的`() {
        store.writeManualExams(listOf(exam("编译原理")))
        val container = AppContainer(store)
        TaskViewModel(container)

        container.dav.setPendingForTest(bundle())
        container.dav.confirmImport()

        val courses = store.readManualExams().map { it.course }
        assertEquals("本机原有的要留下", 2, courses.size)
        assertTrue("本机那场不能被冲掉：$courses", "编译原理" in courses)
        assertTrue("云端那场要进来：$courses", "数据结构" in courses)
    }

    @Test
    fun `导入不再碰课表快照`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(bundle())
        container.dav.confirmImport()

        assertNull("同步包里没有课表，导入也不该凭空写出一个", store.readSnapshot())
    }
}
