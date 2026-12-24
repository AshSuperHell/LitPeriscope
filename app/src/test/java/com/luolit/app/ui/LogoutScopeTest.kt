package com.luolit.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.data.AppContainer
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.TimetableData
import com.luolit.app.core.model.User
import com.luolit.app.data.Store
import com.luolit.app.model.Phase
import com.luolit.app.model.PowerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LogoutScopeTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    private lateinit var container: AppContainer

    @Before
    fun clear() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun seeded(): TaskViewModel {
        store.session.cookie = "JSESSIONID=JW"
        store.session.cardCookie = "JSESSIONID=CARD"
        store.session.zhydCookie = "JSESSIONID=POWER"
        store.powerBuilding = "子衿公寓"
        store.powerRoom = "子衿楼-220"
        store.powerKwh = "116.07"
        store.powerMoney = "65.00"
        store.writeSnapshot(Snapshot(data = TimetableData(), user = User("李小明", "B24000001")))
        store.preference.davServer = "https://dav.jianguoyun.com/dav/"
        store.preference.davUser = "me@example.com"
        store.preference.davPassword = "app-pass"
        container = AppContainer(store)
        return TaskViewModel(container)
    }

    @Test
    fun `退出登录只清账号 保留缓存与网盘配置且不回登录门`() {
        val vm = seeded()
        vm.logoutEdu()
        vm.logoutSso()

        assertTrue(store.session.cookie.isBlank())
        assertTrue(store.session.cardCookie.isBlank())
        assertTrue(store.session.zhydCookie.isBlank())
        assertTrue(store.powerRoom.isBlank())
        assertTrue(store.powerKwh.isBlank())
        assertEquals(PowerUiState(), container.power.ui.value)
        assertNotNullSnapshot(store.readSnapshot())
        //WebDAV 配置还在（密码走 Keystore 加密，Robolectric 下不可靠，只验明文项）
        assertTrue(store.preference.davUser.isNotBlank())
        assertTrue(store.preference.davServer.isNotBlank())
        assertFalse("退出登录不该回初始页", container.edu.ui.value.phase == Phase.NeedLogin)
        assertTrue("退出后应进只读浏览", container.edu.ui.value.readOnly)
    }

    @Test
    fun `退出登录会关掉依赖账号的提醒开关`() {
        val vm = seeded()
        store.preference.checkinReminderOn = true
        store.preference.classReminderOn = true
        store.preference.keepAliveOn = true

        vm.logoutEdu()

        assertFalse("查寝提醒要关掉，否则每晚还会响", store.preference.checkinReminderOn)
        assertFalse("课前提醒依赖课表账号", store.preference.classReminderOn)
        assertFalse("保活依赖已清掉的凭证", store.preference.keepAliveOn)
    }

    @Test
    fun `只退出统一身份也会关掉查寝提醒`() {
        val vm = seeded()
        store.preference.checkinReminderOn = true
        store.preference.checkinReminderNextAt = System.currentTimeMillis() + 3_600_000L

        vm.logoutSso()

        assertFalse("退出统一身份后查寝提醒必须关掉", store.preference.checkinReminderOn)
        assertEquals(0L, store.preference.checkinReminderNextAt)
    }

    @Test
    fun `完全退出清除网盘配置并回到初始登录页`() {
        val vm = seeded()
        vm.fullLogout()

        assertTrue(store.session.cookie.isBlank())
        assertTrue(store.preference.davUser.isBlank())
        assertFalse(store.preference.davHasPassword)
        assertEquals(Phase.NeedLogin, container.edu.ui.value.phase)
        assertEquals(null, store.readSnapshot())
    }

    private fun assertNotNullSnapshot(s: Snapshot?) {
        assertTrue("缓存应保留", s != null)
    }
}
