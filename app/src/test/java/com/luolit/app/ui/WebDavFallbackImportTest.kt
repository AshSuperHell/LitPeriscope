package com.luolit.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.core.data.sync.SyncBundle
import com.luolit.app.core.data.sync.SyncPrefs
import com.luolit.app.core.model.Exam
import com.luolit.app.data.AppContainer
import com.luolit.app.data.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 三选之后落盘的具体结果。
 *
 * 旧版本这里还测过「电费 / 澡堂 / 查寝原地重载生效」——那些现在不进同步包了，
 * 因为它们都是官网能重新拉到的缓存。留下的只有真正不可再生的：手动考试与设置。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WebDavFallbackImportTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    @Before
    fun clear() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        store.clearAll()
    }

    private fun bundleAt(prefAt: Long) = SyncBundle(
        prefAt = prefAt,
        manualExams = listOf(
            Exam(date = "2026-12-20", startTime = "09:00", endTime = "11:00", course = "数据结构", place = "A101"),
        ),
        prefs = SyncPrefs(
            glassEffect = "off",
            scheduleViewMode = "day",
            classReminderOn = "on",
            autoEduRefreshOn = "on",
            autoEduRefreshMinutes = 120,
        ),
    )

    @Test
    fun `确认导入后落盘 弹层清空`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(bundleAt(9_999L))
        container.dav.confirmImport()

        assertNull("落盘后不该再挂着待确认", container.dav.ui.value.pending)
        assertEquals("考试要落盘", 1, store.readManualExams().size)
    }

    @Test
    fun `确认导入后设置原地生效`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(bundleAt(9_999L))
        container.dav.confirmImport()

        assertEquals("课表视图要跟着换", "day", container.scheduleViewMode.value)
        assertTrue("提醒开关要跟着换", container.notify.ui.value.classReminderOn)
        assertTrue(container.refresh.ui.value.eduOn)
        assertEquals(120, container.refresh.ui.value.eduMinutes)
    }

    @Test
    fun `取消之后弹层清空且不写盘`() {
        val container = AppContainer(store)
        container.dav.setPendingForTest(bundleAt(9_999L))
        container.dav.cancelPending()

        assertNull(container.dav.ui.value.pending)
        assertTrue("取消不该写考试", store.readManualExams().isEmpty())
    }
}
