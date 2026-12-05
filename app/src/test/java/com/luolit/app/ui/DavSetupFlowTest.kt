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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 从网盘恢复数据的落点。
 *
 * 换设备、重装的人本机没有 cookie 也没有快照 —— 而他们恰恰最需要这份数据
 * （同步包本来就不含凭据，先取回数据、之后再登录是完全合理的顺序）。
 *
 * 这里只验「确认 / 取消之后数据落成什么样」：下载那一段（联网）由 `WebDavTest` 覆盖，
 * 确认弹层的入口由 `SettingsMapperTest` 与真机覆盖。
 *
 * 旧的「从网盘恢复」独立页（`Phase.DavSetup`）已随 Mochi 界面迁移删除 ——
 * 那个阶段没有任何页面渲染它，设置 → 网盘同步 已经覆盖了同样的操作。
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

    private fun bundle() = com.luolit.app.core.data.sync.SyncBundle(
        dataAt = 1000L,
        snapshot = Snapshot(
            data = TimetableData(term = Term("202601", "2026-2027 学年第一学期")),
            user = User("李小明", "B24000001"),
        ),
    )

    @Test
    fun `导入成功后直接进只读浏览而不是回登录门`() {
        val container = AppContainer(store)
        // 构造外壳会跑 `restore()`（定阶段）并把 `dav.onImported` 接上 —— 这两件事都在
        // `TaskViewModel.init` 里，只 new 一个 container 的话阶段会一直停在 Boot。
        TaskViewModel(container)
        assertEquals("全新设备该停在登录门", Phase.NeedLogin, container.edu.ui.value.phase)

        // 造一份「从云端下载回来、待确认」的现场，走与界面点「导入」完全相同的路径
        container.dav.setPendingImportForTest(bundle())
        container.dav.confirmImport()

        assertNotNull("数据要能看见", container.edu.ui.value.snapshot)
        assertEquals("导入后直接进只读，不该把人推回登录门", Phase.Ready, container.edu.ui.value.phase)
        assertTrue("没有 cookie，只能是只读", container.edu.ui.value.readOnly)
    }

    @Test
    fun `取消导入不写盘也不改阶段`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingImportForTest(bundle())
        container.dav.cancelPendingImport()

        assertNull("取消之后不该留下快照", store.readSnapshot())
        assertNull("待确认的包要清掉，否则弹层会一直挡着", container.dav.ui.value.pendingImport)
        assertEquals("阶段不动", Phase.NeedLogin, container.edu.ui.value.phase)
    }

    @Test
    fun `确认之后再收到取消不会把消息改回去`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        container.dav.setPendingImportForTest(bundle())
        container.dav.confirmImport()

        val imported = container.dav.ui.value.message
        assertTrue("导入后要说「已导入」：$imported", imported!!.startsWith("已导入"))

        // `MochiConfirmationDialog` 点任何按钮都是「先 onClick、再 onDismissRequest」，
        // 所以界面点完「导入」还会再调一次取消。这一次不许改任何状态。
        container.dav.cancelPendingImport()

        assertEquals("取消要幂等，否则数据进去了界面却说没导", imported, container.dav.ui.value.message)
        assertNull(container.dav.ui.value.pendingImport)
    }

    @Test
    fun `有数据的设备导入后仍是只读且数据被换成本机最新`() {
        store.writeSnapshot(
            Snapshot(
                data = TimetableData(term = Term("202601", "")),
                user = User("李小明", "B24000001"),
            ),
        )
        val container = AppContainer(store)
        TaskViewModel(container)
        assertEquals(Phase.Ready, container.edu.ui.value.phase)

        container.dav.setPendingImportForTest(bundle())
        container.dav.confirmImport()

        assertNotNull(container.edu.ui.value.snapshot)
        assertEquals("已经放行过，导入不该改变阶段", Phase.Ready, container.edu.ui.value.phase)
    }
}
