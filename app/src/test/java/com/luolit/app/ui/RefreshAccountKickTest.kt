package com.luolit.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.data.AppContainer
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.jw.DataService
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.TimetableData
import com.luolit.app.core.model.User
import com.luolit.app.data.Store
import com.luolit.app.model.RefreshMark
import com.luolit.app.data.edu.EduController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 刷新时的账户状态判定。
 *
 * 两套账号（教务 / 智慧洛理一卡通）各自独立：**任一方刷成功就更新数据并上传 WebDAV**
 * （积极刷新），只有两个都失败才进警告 / 只读。
 *
 * 同时守住一个真实 bug：一卡通失效时，[EduController.refresh] 必须**当场**把
 * `card.bound=false` 落地，不能等用户进设置再点一次「刷新余额」才发现 ——
 * 旧代码用 `runCatching{...}.isSuccess` 把 ApiException 吞了，界面一直显示「已绑定」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RefreshAccountKickTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    @Before
    fun clear() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        store.clearAll()
    }

    @Test
    fun `两个账户都没登录时点击刷新不会显示成功`() {
        // 造现场：两个 cookie 都空 + 本地有缓存（= 登录过但都失效了）
        store.writeSnapshot(Snapshot(data = TimetableData(), user = User("李小明", "B24000001")))
        store.session.sessionExpired = true
        val container = AppContainer(store)
        TaskViewModel(container)
        val edu: EduController = container.edu

        edu.refresh()

        // 绝不能是成功态
        assertFalse("两个账户都拿不到数据，不该显示对号", edu.ui.value.refreshMark == RefreshMark.Ok)
        assertTrue("应该保持只读浏览", edu.ui.value.readOnly)
        // 点击当下先转圈（状态机入口）
        assertTrue("点击后应先转圈", edu.ui.value.refreshing)
    }

    @Test
    fun `教务登录失效标记会持久化`() {
        store.session.sessionExpired = true
        assertTrue(store.session.sessionExpired)
        store.session.sessionExpired = false
        assertFalse(store.session.sessionExpired)
    }

    @Test
    fun `接口空课表不落盘也不触发课表同步`() = runBlocking {
        store.session.cookie = "JSESSIONID=old"
        val cached = Snapshot(TimetableData(), User("李小明", "B24000001"))
        store.writeSnapshot(cached)
        val original = store.readSnapshot()
        val originalAt = store.dataAt
        val container = AppContainer(store)
        val controller = EduController(
            store, container.events, container.gate, CoroutineScope(Dispatchers.Default),
            container.card, container.power, container.dav, container.sso, container.notify, container.eduAuth,
            fetchEdu = { DataService.RefreshResult(Snapshot(TimetableData(), cached.user), emptySet()) },
        )
        val finished = CompletableDeferred<Boolean>()
        controller.refresh(withCard = false, onFinished = { finished.complete(it) })
        assertFalse(withTimeout(5_000) { finished.await() })
        assertEquals(original, store.readSnapshot())
        assertEquals(originalAt, store.dataAt)
    }

    @Test
    fun `绑过卡但会话已失效时不能报已更新`() {
        // 真机回归现场（2026-12-04）：
        //   [CardMgr] refreshCard -> not bound, opening login
        //   [PowerMgr] fetchPower skip: no session and no TGC
        //   → 界面却打对号「已更新」
        //
        // 根因是 `cardEverBound` 被误存成数字、读的时候按数字读，老数据的 "on" 读成 false，
        // 于是 `cardExpected` 恒为假，校园卡整块被排除在成败判定之外。
        // `cardEverBound` 现在的兼容读取已修，这条用例守「修完之后判定仍然正确」。
        store.session.cardEverBound = true
        store.session.cardCookie = ""
        // 教务这边是成功的，所以这次是「一半成功」
        store.writeSnapshot(Snapshot(data = TimetableData(), user = User("李小明", "B24000001")))
        store.session.cookie = "JSESSIONID=ok"

        val container = AppContainer(store)
        TaskViewModel(container)
        val edu: EduController = container.edu

        edu.refresh()
        // 该用例只判「绑过卡的设备不会被静默放过」这一条硬约束：
        // 校园卡没刷成，就不该出现对号。
        assertFalse(
            "绑过卡却没刷成，不能报已更新",
            edu.ui.value.refreshMark == RefreshMark.Ok,
        )
    }
}
