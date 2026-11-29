package com.luolit.app.data

import android.webkit.CookieManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [CasSso] TGC 检测与 WebView CAS Cookie 读取测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CasSsoTest {

    @Before
    fun clear() {
        CookieManager.getInstance().apply {
            removeAllCookies(null)
            flush()
        }
    }

    @Test
    fun `hasTgc 仅在存在非空 TGC 或 SOURCEID_TGC 时返回 true`() {
        assertTrue(CasSso.hasTgc("JSESSIONID=abc; TGC=TGT-123-XYZ; browserFingerprint=fp"))
        assertTrue(CasSso.hasTgc("SOURCEID_TGC=TGT-999"))
        assertFalse(CasSso.hasTgc("JSESSIONID=abc; TGC=; browserFingerprint=fp"))
        assertFalse(CasSso.hasTgc("JSESSIONID=abc; browserFingerprint=fp"))
        assertFalse(CasSso.hasTgc(""))
        assertFalse(CasSso.hasTgc(null))
    }

    @Test
    fun `readIdsCookie 能读取 WebView 中的 CAS Cookie`() {
        CookieManager.getInstance().apply {
            setCookie("https://ids.lit.edu.cn/authserver/", "JSESSIONID=s1")
            setCookie("https://ids.lit.edu.cn/authserver/", "TGC=TGT-1")
            flush()
        }
        val ids = CasSso.readIdsCookie()
        assertTrue(CasSso.hasTgc(ids))
    }
}
