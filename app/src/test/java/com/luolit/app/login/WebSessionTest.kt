package com.luolit.app.login

import android.webkit.CookieManager
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 登录态在盘上有两份：SharedPreferences 里那串 cookie，和 WebView 的 cookie 罐。
 *
 * 只清前者的话，下次点「登录」WebView 会拿着旧会话直接跳回内网 —— 用户看到的是
 * 「退出登录没生效」。这条测试守的就是第二份。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WebSessionTest {

    private val ids = "https://ids.lit.edu.cn/"
    private val ecard = "https://ecard.lit.edu.cn/"

    @Before
    fun seed() {
        CookieManager.getInstance().apply {
            setCookie(ids, "JSESSIONID=JW")
            setCookie(ecard, "JSESSIONID=CARD")
            flush()
        }
    }

    @Test
    fun `清会话后两套账号的 WebView cookie 都不在了`() {
        assertTrue(
            "前置条件：教务 cookie 要先种上",
            CookieManager.getInstance().getCookie(ids)?.contains("JSESSIONID") == true,
        )

        WebSession.clear()

        assertNull("教务 cookie 要清掉", CookieManager.getInstance().getCookie(ids))
        assertNull("一卡通 cookie 也要清掉", CookieManager.getInstance().getCookie(ecard))
    }
}
