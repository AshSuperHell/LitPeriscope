package com.luolit.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.core.data.sync.SyncBundle
import com.luolit.app.core.data.sync.SyncItem
import com.luolit.app.core.data.sync.SyncPrefs
import com.luolit.app.core.model.Exam
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.Term
import com.luolit.app.core.model.TimetableData
import com.luolit.app.core.model.User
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
 * 自动上传撞上「云端被别的设备改过」时的三种选择。
 *
 * 这一组守的是**数据不丢**：自动上传原本是最后写入者赢，两台设备一起用就会互相覆盖。
 * 现在必须先停下来问，而且三条路都得真的写对：
 *  - 用本机覆盖云端：不落盘，只重新上传；
 *  - 用云端覆盖本机：按勾选项落盘，并把云端哈希记成新基线；
 *  - 合并：按项二选一，拼完既落本机也上传。
 *
 * 网络那一段由 `WebDavTest` 覆盖；这里只验状态机与落盘结果。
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

    private fun snapshot(name: String) = Snapshot(
        data = TimetableData(term = Term("202601", name)),
        user = User(name, "B24000001"),
    )

    private fun remote() = SyncBundle(
        at = 2_000L,
        from = "Pad",
        // 比本机写入快照那一刻更新，才符合「云端数据比本机新」的现场
        dataAt = store.dataAt + 10_000L,
        prefAt = 100L,
        snapshot = snapshot("云端"),
        manualExams = listOf(
            Exam(date = "2026-12-20", startTime = "09:00", endTime = "11:00", course = "数据结构", place = "A101"),
        ),
        prefs = SyncPrefs(themeMode = "Dark"),
    )

    @Test
    fun `用云端覆盖本机 会把云端写进磁盘并记下哈希基线`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setConflictForTest(remote(), remoteHash = "hash-remote")

        container.dav.useRemoteAfterConflict()

        assertEquals("云端", store.readSnapshot()?.data?.term?.label)
        assertEquals("云端哈希要成为下次比对的基线", "hash-remote", store.preference.davLastRemoteHash)
        assertNull("选完要收掉提示", container.dav.ui.value.pendingConflict)
    }

    @Test
    fun `合并 考试取并集 设置留本机`() {
        store.writeSnapshot(snapshot("本机"))
        store.preference.themeMode = "Dark"
        // 本机偏好比云端那份新：合并框该把「用本机设置」标成推荐
        store.preference.prefAt = 50_000L
        store.writeManualExams(
            listOf(Exam(date = "2026-12-25", startTime = "14:00", endTime = "16:00", course = "编译原理", place = "B201")),
        )
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setConflictForTest(remote(), remoteHash = "hash-remote")

        container.dav.openConflictMerge()
        val defaults = container.dav.ui.value.mergeFromRemote!!
        assertFalse("云端偏好更旧，默认留本机", SyncItem.PREFS in defaults)

        container.dav.applyConflictMerge(fromRemotePrefs = false)

        assertEquals("课表是官网缓存，留本机", "本机", store.readSnapshot()?.data?.term?.label)
        assertEquals("两台设备各敲的考试都要留下", 2, store.readManualExams().size)
        assertTrue(
            "本机那场不能被合并弄丢",
            store.readManualExams().any { it.course == "编译原理" },
        )
        assertEquals("设置留本机", "Dark", store.preference.themeMode)
        assertNull("合并完要收掉两层", container.dav.ui.value.mergeFromRemote)
        assertNull(container.dav.ui.value.pendingConflict)
    }

    @Test
    fun `合并时选云端设置 就用云端那份 但考试仍然并集`() {
        store.writeSnapshot(snapshot("本机"))
        store.preference.themeMode = "Light"
        store.writeManualExams(
            listOf(Exam(date = "2026-12-25", startTime = "14:00", endTime = "16:00", course = "编译原理", place = "B201")),
        )
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setConflictForTest(remote(), remoteHash = "hash-remote")

        container.dav.openConflictMerge()
        container.dav.applyConflictMerge(fromRemotePrefs = true)

        assertEquals("设置用云端那份", "Dark", store.preference.themeMode)
        assertEquals("考试仍然是并集", 2, store.readManualExams().size)
    }

    @Test
    fun `取消冲突 两边都不动`() {
        store.writeSnapshot(snapshot("本机"))
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setConflictForTest(remote(), remoteHash = "hash-remote")

        container.dav.cancelPendingConflict()

        assertEquals("本机数据不能被取消动作改掉", "本机", store.readSnapshot()?.data?.term?.label)
        assertEquals("基线也不该被写", "", store.preference.davLastRemoteHash)
        assertNull(container.dav.ui.value.pendingConflict)
    }

    @Test
    fun `冲突未处理时自动上传不再重复触发`() {
        store.writeSnapshot(snapshot("本机"))
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setConflictForTest(remote(), remoteHash = "hash-remote")

        // 还没选方向就再改一次设置：不该再排队一次自动上传（否则会一直弹同一个框）
        container.dav.scheduleAutoUpload(delayMs = 0)
        assertNotNull("冲突提示要留着等用户决定", container.dav.ui.value.pendingConflict)
    }

    @Test
    fun `配置没填完时关掉配置表不会发起同步`() {
        // 只有服务器、没有账号密码：配不上就不该联网，也不该报错
        store.preference.davServer = "https://dav.jianguoyun.com/dav"
        val container = AppContainer(store)
        container.dav.onConfigDone()
        assertNull("没配全时不该挂任何待确认", container.dav.ui.value.pendingImport)
        assertNull(container.dav.ui.value.pendingConflict)
        assertFalse("也不该显示忙", container.dav.ui.value.busy)
    }
}
