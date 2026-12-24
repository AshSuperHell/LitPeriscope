package com.luolit.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.data.AppContainer
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.TimetableData
import com.luolit.app.core.model.User
import com.luolit.app.data.Store
import com.luolit.app.model.RefreshMark
import com.luolit.app.data.edu.EduController
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

//一卡通失效必须当场把 card.bound 写成 false，不能继续显示已绑定。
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
        store.writeSnapshot(Snapshot(data = TimetableData(), user = User("李小明", "B24000001")))
        store.session.sessionExpired = true
        val container = AppContainer(store)
        TaskViewModel(container)
        val edu: EduController = container.edu

        edu.refresh()

        //绝不能是成功态
        assertFalse("两个账户都拿不到数据，不该显示对号", edu.ui.value.refreshMark == RefreshMark.Ok)
        assertTrue("应该保持只读浏览", edu.ui.value.readOnly)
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
    fun `绑过卡但会话已失效时不能报已更新`() {
        //cardEverBound 必须存 on/off 字符串，不能存数字，否则旧数据会读成 false。
        store.session.cardEverBound = true
        store.session.cardCookie = ""
        store.writeSnapshot(Snapshot(data = TimetableData(), user = User("李小明", "B24000001")))
        store.session.cookie = "JSESSIONID=ok"

        val container = AppContainer(store)
        TaskViewModel(container)
        val edu: EduController = container.edu

        edu.refresh()
        assertFalse(
            "绑过卡却没刷成，不能报已更新",
            edu.ui.value.refreshMark == RefreshMark.Ok,
        )
    }
}
