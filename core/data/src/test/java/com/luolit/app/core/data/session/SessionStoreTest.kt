package com.luolit.app.core.data.session

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [SessionStore] 里那批「开关」的磁盘格式兼容。
 *
 * 守的是一个**真机上抓到的回归**：`cardEverBound` 历来存 `"on"/"off"`，拆 Store 时被
 * 误改成 `putLong(1L/0L)`，读的一端却还在用 `num()`。结果老用户的 `"on"` 读成 `false`，
 * 于是 `EduController.refresh` 里 `cardExpected` 恒为假 —— 校园卡登录早已失效，
 * 下拉刷新时却连判都不判，界面照样打对号「已更新」。
 *
 * 两个方向都要守：
 *  - 老数据（`"on"`）不能读丢；
 *  - 被那次 bug 写成数字的机器（`1`）也不能读丢。只改回读 `"on"` 会把它们反过来判死。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SessionStoreTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val prefs by lazy { context.getSharedPreferences("litkb", Context.MODE_PRIVATE) }

    @Before
    fun clear() {
        prefs.edit().clear().commit()
    }

    @Test
    fun `绑过标记读得懂历史的 on`() {
        prefs.edit().putString("cardEverBound", "on").commit()
        assertTrue("老数据就是存 on，不能读成没绑过", SessionStore(context).cardEverBound)
    }

    @Test
    fun `绑过标记读得懂 bug 期间写下的数字`() {
        prefs.edit().putLong("cardEverBound", 1L).commit()
        assertTrue("中间版本写过 putLong(1)，升级上来不能反而丢掉", SessionStore(context).cardEverBound)
    }

    @Test
    fun `off 与 0 都算没绑过`() {
        prefs.edit().putString("cardEverBound", "off").commit()
        assertFalse(SessionStore(context).cardEverBound)

        prefs.edit().putLong("cardEverBound", 0L).commit()
        assertFalse(SessionStore(context).cardEverBound)

        prefs.edit().clear().commit()
        assertFalse("从没写过也要当没绑过", SessionStore(context).cardEverBound)
    }

    @Test
    fun `写回统一用 on off`() {
        SessionStore(context).cardEverBound = true
        assertTrue(
            "写回要和同文件其他开关一个写法",
            prefs.all["cardEverBound"] is String && prefs.getString("cardEverBound", null) == "on",
        )

        SessionStore(context).cardEverBound = false
        assertTrue(
            "解绑要写成 off 而不是删键：删了就和「从没绑过」混在一起了",
            prefs.all["cardEverBound"] is String && prefs.getString("cardEverBound", null) == "off",
        )
    }

    @Test
    fun `重置后同一个实例读到的是新值`() {
        // SessionStore 有内存缓存，但 cardEverBound 走的是 prefs.all 直读，不该被缓存粘住。
        val store = SessionStore(context)
        store.cardEverBound = true
        assertTrue(store.cardEverBound)
        store.cardEverBound = false
        assertFalse("同一个实例读回自己刚写的值", store.cardEverBound)
    }

    @Test
    fun `探针实例更新或清除 cookie 后前台旧实例立即读到`() {
        val foreground = SessionStore(context)
        val background = SessionStore(context)
        foreground.cookie = "JSESSIONID=first"
        assertEquals("JSESSIONID=first", foreground.cookie)
        background.cookie = "JSESSIONID=renewed"
        assertEquals("JSESSIONID=renewed", foreground.cookie)
        background.clearCookie()
        assertEquals("", foreground.cookie)
    }
}
