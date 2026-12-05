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
import com.luolit.app.model.RefreshMark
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
 * 「主动退出」与「登录态失效」必须分得开。
 *
 * 两者都进只读浏览，但语义完全不同：失效是故障（要报警、要兜底、要说「已失效」），
 * 退出是用户自己的决定（不该报警、不该被告知出了错、更不该被云端旧数据覆盖）。
 *
 * 这三条守的是同一类 bug：把两个状态塞进同一个 `readOnly` 布尔值之后，
 * 后续动作（刷新 / 重启 / 文案）就再也分不清眼前是哪种情况。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SignedOutStateTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    /** 与 ViewModel 共用同一个容器：校园卡状态已经搬进容器里的 Controller。 */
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
        // 教务块的协程跑在容器的 Default 调度器上（真实时间），Robolectric 的主循环
        // 虚拟时钟推不动它，只能真等 —— 等过 800ms 的「可见转圈」延迟，
        // 但远小于 4.8s 的标记收回，结论必须还挂着。
        Thread.sleep(1_100)

        assertTrue("刷新后仍然是只读", container.edu.ui.value.readOnly)
        assertFalse("主动退出不该亮黄三角", container.edu.ui.value.refreshMark == RefreshMark.Warn)
        // **必须有话说**：旧实现退出后点刷新什么都不显示，用户不知道「为什么没更新」
        assertEquals("未登录不是失效，用词不能含糊", "未登录", container.edu.ui.value.refreshReason)
        assertEquals("给人看的是中性提示，不是警告", RefreshMark.Notice, container.edu.ui.value.refreshMark)
        assertNotNull("本地缓存要留着", container.edu.ui.value.snapshot)
        assertFalse("退出后不该被算成失效", container.edu.ui.value.everExpired)
    }

    @Test
    fun `退出登录会一并清掉校园卡余额`() {
        // 只清 cookie 而把余额留在盘上，换个人登录就能看见上一个人的消费金额。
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
        // 「退出登录」是这台设备不再持有任何账号，不是「只退教务」。
        // 留任何一份都会在重登时把上一个人的身份带回来。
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
        // 数据本身留着：退出后仍可浏览缓存
        assertNotNull("缓存不该被带走", container.edu.ui.value.snapshot)
    }

    @Test
    fun `主动退出后重启 仍然能浏览缓存`() {
        // 同一个状态在「退出当下」能看、重启后又被打回登录门，是旧实现最割裂的一处。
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
