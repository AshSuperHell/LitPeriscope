package com.luolit.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.data.AppContainer
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.Term
import com.luolit.app.core.model.TimetableData
import com.luolit.app.core.model.User
import com.luolit.app.data.Store
import com.luolit.app.model.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 新用户从网盘恢复数据的路径。
 *
 * 这条路径之前**根本走不通**：同步入口只放在「设置 → 同步」，而设置页只有登录后才进得去。
 * 换设备、重装的人本机没有 cookie 也没有快照，等于永远到不了那一步 —— 而他们恰恰最需要
 * 这份数据（同步包本来就不含凭据，先取回数据、之后再登录是完全合理的顺序）。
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

    @Test
    fun `全新设备从登录门可以进入网盘恢复页`() {
        val container = AppContainer(store)
        val vm = TaskViewModel(container)
        assertEquals("全新设备该停在登录门", Phase.NeedLogin, container.edu.ui.value.phase)

        vm.requestDavImport()
        assertEquals(Phase.DavSetup, container.edu.ui.value.phase)
    }

    @Test
    fun `从网盘恢复页可以退回首屏`() {
        val container = AppContainer(store)
        val vm = TaskViewModel(container)
        vm.requestDavImport()
        vm.cancelDavImport()
        assertEquals(Phase.NeedLogin, container.edu.ui.value.phase)
    }

    @Test
    fun `导入成功后直接进只读浏览而不是回登录门`() {
        val container = AppContainer(store)
        val vm = TaskViewModel(container)
        vm.requestDavImport()

        // 造一份「从云端下载回来、已确认导入」的现场：只要 pendingImport 在，
        // davConfirmImport 就会走与真实点击完全相同的落盘与切状态路径
        val bundle = com.luolit.app.core.data.sync.SyncBundle(
            dataAt = 1000L,
            snapshot = Snapshot(
                data = TimetableData(term = Term("202601", "2026-2027 学年第一学期")),
                user = User("李小明", "B24000001"),
            ),
        )
        // 下载（联网）那一段由 WebDavTest 覆盖；这里只验「确认导入之后」的落点
        vm.pendingImportForTest = bundle
        vm.davConfirmImport()

        assertNotNull("数据要能看见", container.edu.ui.value.snapshot)
        assertEquals("导入后直接进只读，不该把人推回登录门", Phase.Ready, container.edu.ui.value.phase)
        assertTrue("没有 cookie，只能是只读", container.edu.ui.value.readOnly)
    }

    @Test
    fun `有数据的设备取消恢复不会丢数据`() {
        store.writeSnapshot(
            Snapshot(
                data = TimetableData(term = Term("202601", "")),
                user = User("李小明", "B24000001"),
            ),
        )
        store.session.sessionExpired = true
        val container = AppContainer(store)
        val vm = TaskViewModel(container)
        assertEquals(Phase.Ready, container.edu.ui.value.phase)

        vm.requestDavImport()
        vm.cancelDavImport()
        assertEquals("有数据的设备退回来还是只读浏览", Phase.Ready, container.edu.ui.value.phase)
        assertNotNull(container.edu.ui.value.snapshot)
    }
}
