package com.luolit.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
    }
}
