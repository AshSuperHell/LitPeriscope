package com.luolit.app.core.data.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.luolit.app.core.data.jw.AuthLog

/**
 * [AuthLog] 脱敏与日志读写测试。
 */
class AuthLogTest {

    @Test
    fun `cookieKeys 只保留键名并脱敏所有值`() {
        assertEquals("none", AuthLog.cookieKeys(null))
        assertEquals("none", AuthLog.cookieKeys("  "))
        val keys = AuthLog.cookieKeys("JSESSIONID=SECRET_ABC; TGC=TGT-999-XYZ; Path=/; JSESSIONID=DUP")
        assertEquals("JSESSIONID,TGC,Path", keys)
        assertFalse(keys.contains("SECRET_ABC"))
        assertFalse(keys.contains("TGT-999-XYZ"))
    }

    @Test
    fun `sanitizeUrl 仅保留域名路径并隐藏参数明文`() {
        val s1 = AuthLog.sanitizeUrl("http://zhyd.sec.lit.edu.cn/zhyd/?ticket=ST-123456-secret")
        assertEquals("zhyd.sec.lit.edu.cn/zhyd/?[ticket]", s1)
        assertFalse(s1.contains("ST-123456"))

        val s2 = AuthLog.sanitizeUrl("https://ids.lit.edu.cn/authserver/login?service=http%3A%2F%2Fecard.lit.edu.cn")
        assertTrue(s2.startsWith("ids.lit.edu.cn/authserver/login"))
        assertTrue(s2.contains("service"))
        assertFalse(s2.contains("ecard.lit.edu.cn"))

        val s3 = AuthLog.sanitizeUrl("http://zhyd.sec.lit.edu.cn/zhyd/;jsessionid=7D036E6E18323CEE8135C5F84B1BAAD7")
        assertEquals("zhyd.sec.lit.edu.cn/zhyd/;jsessionid=***", s3)
        assertFalse(s3.contains("7D036E6E"))
    }

    @Test
    fun `sanitizeMessage 脱敏学号与账号标识且保留状态码与耗时`() {
        val raw = "对不起，您的帐号[B24041316]已在别处登录，您已被迫退出。"
        val safe = AuthLog.sanitizeMessage(raw)
        assertFalse(safe.contains("B24041316"))
        assertTrue(safe.contains("帐号[***]"))

        val withMetrics = "json error code=-401 ms=2403276 msg=帐号 B24041316 被踢"
        val safeMetrics = AuthLog.sanitizeMessage(withMetrics)
        assertTrue(safeMetrics.contains("code=-401"))
        assertTrue(safeMetrics.contains("ms=2403276"))
        assertFalse(safeMetrics.contains("B24041316"))
    }
}
