package com.openlit.litkoi.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.openlit.litkoi.data.AppContainer
import com.openlit.litkoi.core.model.Snapshot
import com.openlit.litkoi.core.model.Term
import com.openlit.litkoi.core.model.TimetableData
import com.openlit.litkoi.core.model.User
import com.openlit.litkoi.data.Store
import com.openlit.litkoi.model.Phase
import com.openlit.litkoi.model.RefreshMark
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

//「主动退出」与「登录态失效」必须分得开。
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SignedOutStateTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    private lateinit var container: AppContainer

    @Before
    fun clear() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        store.clearAll()
        store.clearDav()
    }

    private fun seeded(): TaskViewModel {
        store.session.cookie = "JSESSIONID=JW"
        store.session.cardCookie = "JSESSIONID=CARD"
        store.cardBalance = "10.62"
        store.writeSnapshot(
            Snapshot(
                data = TimetableData(term = Term("202602", "2025-2026 学年第二学期")),
                user = User("李小明", "B24000001"),
            ),
        )
        container = AppContainer(store)
        return TaskViewModel(container)
    }

    @Test
    fun `主动退出后下拉刷新 说的是未登录而不是已失效`() {
        val vm = seeded()
        vm.logoutEdu()
        vm.logoutSso()
        assertTrue("退出后应进只读浏览", container.edu.ui.value.readOnly)
        assertFalse("主动退出不是失效", container.edu.ui.value.everExpired)

        container.edu.refresh()
        //虚拟时钟推不动它，只能真等，等过 800ms 的「可见转圈」延迟
        Thread.sleep(1_100)

        assertTrue("刷新后仍然是只读", container.edu.ui.value.readOnly)
        assertFalse("主动退出不该亮黄三角", container.edu.ui.value.refreshMark == RefreshMark.Warn)
        //退出后点刷新必须给出提示，不能让用户不知道为什么不更新
        assertEquals("未登录不是失效，用词不能含糊", "未登录", container.edu.ui.value.refreshReason)
        assertEquals("给人看的是中性提示，不是警告", RefreshMark.Notice, container.edu.ui.value.refreshMark)
        assertNotNull("本地缓存要留着", container.edu.ui.value.snapshot)
        assertFalse("退出后不该被算成失效", container.edu.ui.value.everExpired)
    }

    @Test
    fun `退出登录会一并清掉校园卡余额`() {
        val vm = seeded()
        vm.logoutEdu()
        vm.logoutSso()

        assertTrue("卡片 cookie 要清", store.session.cardCookie.isBlank())
        assertTrue("余额不能留", store.cardBalance.isBlank())
        assertEquals("界面上也不该还挂着数字", "", container.card.ui.value.balance)
        assertFalse("不该再显示已绑定", container.card.ui.value.bound)
    }

    @Test
    fun `退出登录要清掉两个账号的全部登录信息`() {
        val vm = seeded()
        vm.logoutEdu()
        vm.logoutSso()

        assertTrue("教务 cookie 要清", store.session.cookie.isBlank())
        assertFalse("教务不应再算已登录", store.session.loggedIn)
        assertTrue("智慧洛理 cookie 要清", store.session.cardCookie.isBlank())
        assertFalse("不应再算已绑定", store.session.cardBound)
        assertTrue("姓名也要清", store.session.userName.isBlank())
        assertTrue("学号也要清", store.session.userId.isBlank())
        assertFalse("失效标记要清（主动退出不是故障）", store.session.sessionExpired)
        assertFalse("绑过标记也要清", store.session.cardEverBound)
        assertNotNull("缓存不该被带走", container.edu.ui.value.snapshot)
    }

    @Test
    fun `主动退出后重启 仍然能浏览缓存`() {
        val vm = seeded()
        vm.logoutEdu()
        vm.logoutSso()

        val againContainer = AppContainer(store)
        TaskViewModel(againContainer)
        assertEquals("有缓存就该进 Ready", Phase.Ready, againContainer.edu.ui.value.phase)
        assertTrue("并且是只读", againContainer.edu.ui.value.readOnly)
        assertFalse("文案不该说失效", againContainer.edu.ui.value.everExpired)
        assertNotNull("缓存必须还在", againContainer.edu.ui.value.snapshot)
    }
}
