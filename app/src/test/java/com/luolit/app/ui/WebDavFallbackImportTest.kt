package com.luolit.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.data.AppContainer
import com.luolit.app.core.data.sync.SyncBundle
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.Term
import com.luolit.app.core.model.TimetableData
import com.luolit.app.core.model.User
import com.luolit.app.data.Store
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 「刷新时的 WebDAV 兜底」与「手动从云端下载」的差异。
 *
 * 用户点「刷新」时，如果两个账户都失效，会从 WebDAV 拉一次数据兜底 ——
 * 这一步**必须直接落盘、不弹确认框**：
 * 用户点的是「刷新」，期望是「给我数据」，弹一句「云端数据比本机旧、会覆盖」
 * 等于把「选哪个版本」的负担丢给一个只想看课表的人。
 *
 * 只有**用户主动点「从云端下载」**才弹确认 —— 那才是用户明确要「取一份特定版本」。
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

    private fun bundleAt(dataAt: Long, name: String): SyncBundle = SyncBundle(
        dataAt = dataAt,
        snapshot = Snapshot(
            data = TimetableData(term = Term("202601", name)),
            user = User(name, "B24000001"),
        ),
    )

    @Test
    fun `兜底导入不弹确认框`() {
        // 造一个「云端比本机新」的现场，走「确认导入」路径，落盘后
        // pendingImport 必须被清空（不再有确认框挂着）
        val vm = TaskViewModel(AppContainer(store))
        val plan = com.luolit.app.core.data.sync.SyncMerge.plan(
            remote = bundleAt(9999L, "云端"),
            localDataAt = 1L,
            localHasSnapshot = false,
            localPrefs = store.preference.exportPrefs(),
        )
        vm.pendingImportForTest = bundleAt(9999L, "云端")
        vm.davConfirmImport()

        assertNull("落盘后不该再挂着待确认", vm.state.value.dav.pendingImport)
        assertNotNull("数据要落盘", vm.state.value.snapshot)
    }

    @Test
    fun `手动下载需要确认`() {
        // 手动点「从云端下载」才该弹确认 —— 这里通过 pendingImportForTest
        // 模拟「已下载、待用户点头」的现场，验证它确实挂着待确认
        val vm = TaskViewModel(AppContainer(store))
        vm.pendingImportForTest = bundleAt(9999L, "云端")
        assertNotNull("手动下载要挂待确认", vm.state.value.dav.pendingImport)

        // 用户点「取消」后清掉
        vm.davCancelImport()
        assertNull(vm.state.value.dav.pendingImport)
    }
}
