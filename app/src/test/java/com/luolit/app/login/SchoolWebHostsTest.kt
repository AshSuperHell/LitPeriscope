package com.luolit.app.login

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学校域名白名单。
 *
 * 这条规则是 WebView 桥安全的边界：允许 `.lit.edu.cn` 子域，拒绝 `lit.edu.cn.evil.com`
 * 这类后缀伪造，以及 `about:blank` / 自定义 scheme。
 */
class SchoolWebHostsTest {

    @Test
    fun `学校主域与子域都允许`() {
        assertTrue(SchoolWebHosts.isSchoolUrl("https://lit.edu.cn"))
        assertTrue(SchoolWebHosts.isSchoolUrl("https://lljw.lit.edu.cn/new/welcome.page"))
        assertTrue(SchoolWebHosts.isSchoolUrl("http://ecard.lit.edu.cn/homesso/openHomePage"))
        assertTrue(SchoolWebHosts.isSchoolUrl("https://ids.lit.edu.cn/authserver/login?service=x"))
        assertTrue(SchoolWebHosts.isSchoolUrl("http://zhyd.sec.lit.edu.cn/zhyd/"))
        assertTrue(SchoolWebHosts.isSchoolUrl("https://xsfw.sec.lit.edu.cn"))
    }

    @Test
    fun `站外和伪造后缀都拒绝`() {
        assertFalse(SchoolWebHosts.isSchoolUrl("https://example.com"))
        assertFalse(SchoolWebHosts.isSchoolUrl("https://lit.edu.cn.evil.com/"))
        assertFalse(SchoolWebHosts.isSchoolUrl("https://evil-lit.edu.cn/"))
        assertFalse(SchoolWebHosts.isSchoolUrl("https://notlit.edu.cn/"))
        assertFalse(SchoolWebHosts.isSchoolUrl("https://lit.edu.cn@evil.com/"))
    }

    @Test
    fun `非 http 地址和坏地址拒绝`() {
        assertFalse(SchoolWebHosts.isSchoolUrl(null))
        assertFalse(SchoolWebHosts.isSchoolUrl(""))
        assertFalse(SchoolWebHosts.isSchoolUrl("about:blank"))
        assertFalse(SchoolWebHosts.isSchoolUrl("javascript:alert(1)"))
        assertFalse(SchoolWebHosts.isSchoolUrl("intent://pay/#Intent;end"))
        assertFalse(SchoolWebHosts.isSchoolUrl("not a url"))
    }
}
