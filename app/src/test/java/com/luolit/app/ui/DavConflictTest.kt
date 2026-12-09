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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 云端那份读到之后的三种选择：本机 / 云端 / 合并。
 *
 * 这一组守的是**数据不丢**：
 *  - 手动考试永远取并集，选哪一边都不会丢；
 *  - 设置二选一，用户点什么就用什么；
 *  - 课表、余额这些官网能拉的，同步包里没有，所以也不会被同步影响。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DavConflictTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    @Before
    fun clear() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        store.clearAll()
    }

    private fun exam(course: String, date: String = "2026-12-20") = Exam(
        date = date, startTime = "09:00", endTime = "11:00", course = course, place = "A101",
    )

    private fun remote() = SyncBundle(
        at = 2_000L,
        from = "Pad",
        prefAt = 100L,
        manualExams = listOf(exam("数据结构")),
        prefs = SyncPrefs(themeMode = "Dark"),
    )

    @Test
    fun `用云端覆盖本机 设置用云端 考试仍然并集`() {
        store.writeManualExams(listOf(exam("编译原理")))
        store.preference.themeMode = "Light"
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(remote(), remoteHash = "hash-remote")

        container.dav.useRemote()

        assertEquals("设置用云端那份", "Dark", store.preference.themeMode)
        assertEquals("考试是并集，本机那场不能丢", 2, store.readManualExams().size)
        assertEquals("云端哈希要成为下次比对的基线", "hash-remote", store.preference.davLastRemoteHash)
        assertNull("选完要收掉弹层", container.dav.ui.value.pending)
    }

    @Test
    fun `合并 设置可以选本机 考试照样并集`() {
        store.writeManualExams(listOf(exam("编译原理")))
        store.preference.themeMode = "Light"
        // 本机设置比云端那份新：合并框该把「用本机设置」标成推荐
        store.preference.prefAt = 50_000L
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(remote(), remoteHash = "hash-remote")

        container.dav.openMerge()
        val defaults = container.dav.ui.value.mergeFromRemote!!
        assertFalse("云端设置更旧，默认留本机", SyncItem.PREFS in defaults)

        container.dav.applyMerge(fromRemotePrefs = false)

        assertEquals("设置留本机", "Light", store.preference.themeMode)
        assertEquals("两台设备各敲的考试都要留下", 2, store.readManualExams().size)
        assertNull("合并完要收掉两层", container.dav.ui.value.mergeFromRemote)
        assertNull(container.dav.ui.value.pending)
    }

    @Test
    fun `合并时选云端设置 就用云端那份 但考试仍然并集`() {
        store.writeManualExams(listOf(exam("编译原理")))
        store.preference.themeMode = "Light"
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(remote(), remoteHash = "hash-remote")

        container.dav.openMerge()
        container.dav.applyMerge(fromRemotePrefs = true)

        assertEquals("设置用云端那份", "Dark", store.preference.themeMode)
        assertEquals("考试仍然是并集", 2, store.readManualExams().size)
    }

    @Test
    fun `取消 两边都不动`() {
        store.writeManualExams(listOf(exam("编译原理")))
        store.preference.themeMode = "Light"
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(remote(), remoteHash = "hash-remote")

        container.dav.cancelPending()

        assertEquals("本机设置不能被取消动作改掉", "Light", store.preference.themeMode)
        assertEquals("本机考试不能被取消动作改掉", 1, store.readManualExams().size)
        assertEquals("基线也不该被写", "", store.preference.davLastRemoteHash)
        assertNull(container.dav.ui.value.pending)
    }

    @Test
    fun `待选未处理时自动上传不再重复触发`() {
        store.writeManualExams(listOf(exam("编译原理")))
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingForTest(remote(), remoteHash = "hash-remote")

        // 还没选方向就再改一次设置：不该再排队一次自动上传（否则会一直弹同一个框）
        container.dav.scheduleAutoUpload(delayMs = 0)
        assertNotNull("弹层要留着等用户决定", container.dav.ui.value.pending)
    }

    @Test
    fun `配置没填完时关掉配置表不会发起同步`() {
        // 只有服务器、没有账号密码：配不上就不该联网，也不该报错
        store.preference.davServer = "https://dav.jianguoyun.com/dav"
        val container = AppContainer(store)
        container.dav.onConfigDone()
        assertNull("没配全时不该挂任何待确认", container.dav.ui.value.pending)
        assertFalse("也不该显示忙", container.dav.ui.value.busy)
    }
}
