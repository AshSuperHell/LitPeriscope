package com.luolit.app.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

//https://lljw.lit.edu.cn/ 首页就会种一颗未认证的匿名 JSESSIONID，且页内自带 /new/ssoLogin 入口；若大小写敏感地只排除了小写 login，点进 /new/ssoLogin 会瞬间拿着匿名 Cookie 关掉登录页，造成「登录成功却立刻掉回未登录」的死循环。
class LoginActivityTest {

    @Test
    fun `未完成登录的页面与 ssoLogin 入口不放行`() {
        assertFalse(LoginActivity.isEduLoggedInUrl(null))
        assertFalse(LoginActivity.isEduLoggedInUrl(""))
        assertFalse(LoginActivity.isEduLoggedInUrl("https://lljw.lit.edu.cn/"))
        assertFalse(LoginActivity.isEduLoggedInUrl("https://lljw.lit.edu.cn/new/login"))
        assertFalse(LoginActivity.isEduLoggedInUrl("https://lljw.lit.edu.cn/new/ssoLogin"))
        assertFalse(LoginActivity.isEduLoggedInUrl("https://lljw.lit.edu.cn/new/ssoLogin?ticket=ST-1"))
        assertFalse(LoginActivity.isEduLoggedInUrl("https://lljw.lit.edu.cn.example.test/new/welcome.page"))
        assertFalse(LoginActivity.isEduLoggedInUrl("http://ids.lit.edu.cn/authserver/login?service=https://lljw.lit.edu.cn/new/welcome.page"))
    }

    @Test
    fun `进入教务系统内页才算离开登录页`() {
        assertTrue(LoginActivity.isEduLoggedInUrl("https://lljw.lit.edu.cn/new/welcome.page"))
        assertTrue(LoginActivity.isEduLoggedInUrl("https://lljw.lit.edu.cn/new/welcome.page?tab=1"))
        assertTrue(LoginActivity.isEduLoggedInUrl("https://lljw.lit.edu.cn/new/index.html"))
    }

    @Test
    fun `合并多路径 Cookie 并由更具体路径覆盖同名键`() {
        val merged = LoginActivity.mergeCookies(
            "JSESSIONID=anon; route=r1",
            "JSESSIONID=authed; extra=2",
            null,
        )
        assertEquals("JSESSIONID=authed; route=r1; extra=2", merged)
    }
}
