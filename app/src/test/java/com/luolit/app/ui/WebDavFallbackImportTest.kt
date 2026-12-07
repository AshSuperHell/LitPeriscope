package com.luolit.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.core.data.campus.ZhydService
import com.luolit.app.core.data.sync.SyncBath
import com.luolit.app.core.data.sync.SyncBundle
import com.luolit.app.core.data.sync.SyncCheckin
import com.luolit.app.core.data.sync.SyncPower
import com.luolit.app.core.data.sync.SyncPrefs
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
        val container = AppContainer(store)
        // 外壳负责把 `dav.onImported` 接到教务的重读上；不构造它的话数据写盘了、
        // 界面状态也不会跟着换。
        TaskViewModel(container)
        container.dav.setPendingImportForTest(bundleAt(9999L, "云端"))
        container.dav.confirmImport()

        assertNull("落盘后不该再挂着待确认", container.dav.ui.value.pendingImport)
        assertNotNull("数据要落盘", container.edu.ui.value.snapshot)
    }

    @Test
    fun `手动下载需要确认`() {
        // 手动点「从云端下载」才该弹确认 —— 这里通过 pendingImportForTest
        // 模拟「已下载、待用户点头」的现场，验证它确实挂着待确认
        val container = AppContainer(store)
        container.dav.setPendingImportForTest(bundleAt(9999L, "云端"))
        assertNotNull("手动下载要挂待确认", container.dav.ui.value.pendingImport)

        // 用户点「取消」后清掉
        container.dav.cancelPendingImport()
        assertNull(container.dav.ui.value.pendingImport)
    }

    @Test
    fun `确认导入后电费澡堂查寝与新增偏好全部原地重载生效`() {
        val container = AppContainer(store)
        TaskViewModel(container)
        val richBundle = bundleAt(9999L, "云端").copy(
            power = SyncPower(
                building = "西苑 5 号楼",
                room = "5-201",
                kwh = "31.20",
                money = "16.50",
                daily = listOf(ZhydService.DailyUsage("2026-12-06", 3.1)),
            ),
            bath = SyncBath(defaultCode = "B03", lastCode = "B03"),
            checkin = SyncCheckin(lastDate = "2026-12-07", lastStatus = "已签到", lastAt = 8888L),
            prefs = SyncPrefs(
                glassEffect = "off",
                scheduleViewMode = "day",
                classReminderOn = "on",
                autoEduRefreshOn = "on",
                autoEduRefreshMinutes = 120,
            ),
        )

        container.dav.setPendingImportForTest(richBundle)
        container.dav.confirmImport()

        assertEquals("5-201", container.power.ui.value.room)
        assertEquals("31.20", container.power.ui.value.kwh)
        assertEquals("B03", container.bath.ui.value.defaultCode)
        assertEquals("已签到", container.checkin.ui.value.statusText)
        assertFalse(container.appearance.ui.value.glass)
        assertEquals("day", container.scheduleViewMode.value)
        assertTrue(container.notify.ui.value.classReminderOn)
        assertTrue(container.refresh.ui.value.eduOn)
        assertEquals(120, container.refresh.ui.value.eduMinutes)
    }

    @Test
    fun `关闭刷新失败读云端开关后 fetchFallback 直接跳过`() {
        store.preference.davUser = "u@example.com"
        store.preference.davAutoDownload = false
        val container = AppContainer(store)
        container.dav.fetchFallback()
        assertEquals(0L, container.dav.ui.value.lastAt)
    }
}
