package com.openlit.litkoi.core.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusAuthTest {

    @Test
    fun `未完成登录的页面与 ssoLogin 入口不放行`() {
        assertFalse(CampusEndpoints.isEduLoggedInUrl(null))
        assertFalse(CampusEndpoints.isEduLoggedInUrl(""))
        assertFalse(CampusEndpoints.isEduLoggedInUrl("https://lljw.lit.edu.cn/"))
        assertFalse(CampusEndpoints.isEduLoggedInUrl("https://lljw.lit.edu.cn/new/login"))
        assertFalse(CampusEndpoints.isEduLoggedInUrl("https://lljw.lit.edu.cn/new/ssoLogin"))
        assertFalse(CampusEndpoints.isEduLoggedInUrl("https://lljw.lit.edu.cn/new/ssoLogin?ticket=ST-1"))
        assertFalse(CampusEndpoints.isEduLoggedInUrl("https://lljw.lit.edu.cn.example.test/new/welcome.page"))
        assertFalse(CampusEndpoints.isEduLoggedInUrl("http://lljw.lit.edu.cn/new/welcome.page"))
        assertFalse(CampusEndpoints.isEduLoggedInUrl("http://ids.lit.edu.cn/authserver/login?service=https://lljw.lit.edu.cn/new/welcome.page"))
    }

    @Test
    fun `进入教务系统内页才算离开登录页`() {
        assertTrue(CampusEndpoints.isEduLoggedInUrl("https://lljw.lit.edu.cn/new/welcome.page"))
        assertTrue(CampusEndpoints.isEduLoggedInUrl("https://lljw.lit.edu.cn/new/welcome.page?tab=1"))
        assertTrue(CampusEndpoints.isEduLoggedInUrl("https://lljw.lit.edu.cn/new/index.html"))
    }

    @Test
    fun `合并多路径 Cookie 同键保留首次且忽略空值`() {
        val merged = mergeCookiesFirst(
            "JSESSIONID=anon; route=r1; empty=",
            "JSESSIONID=authed; extra=2",
            null,
        )
        assertEquals("JSESSIONID=anon; route=r1; extra=2", merged)
        val lastWins = mergeCookiesLast(
            "JSESSIONID=anon; route=r1",
            "JSESSIONID=authed; extra=2",
        )
        assertEquals("JSESSIONID=authed; route=r1; extra=2", lastWins)
    }

    @Test
    fun `cookieHas 只认非空同名 Cookie`() {
        assertTrue(cookieHas("JSESSIONID=abc; _WEU=1", "JSESSIONID"))
        assertTrue(cookieHas("JSESSIONID=abc; _WEU=1", "_weu"))
        assertFalse(cookieHas("JSESSIONID=; _WEU=1", "JSESSIONID"))
        assertFalse(cookieHas("", "JSESSIONID"))
    }

    @Test
    fun `CAS 登录地址带 service 且 ticket 可解析`() {
        val url = CampusEndpoints.casLoginFor(CampusEndpoints.EDU_SERVICE)
        assertTrue(url.startsWith(CampusEndpoints.CAS_LOGIN + "?service="))
        assertTrue(url.contains("lljw.lit.edu.cn/new/ssoLogin"))
        assertEquals("ST-1", CampusEndpoints.ticketOf("https://ids.lit.edu.cn/authserver/login?ticket=ST-1&x=1"))
        assertEquals(null, CampusEndpoints.ticketOf(CampusEndpoints.casLoginFor(CampusEndpoints.EDU_SERVICE)))
    }

    @Test
    fun `子系统会话就绪与新鲜度判定`() {
        assertTrue(SessionCookieFreshness.isReady(CampusService.CARD, "JSESSIONID=1"))
        assertFalse(SessionCookieFreshness.isReady(CampusService.CARD, "JSESSIONID="))
        assertFalse(SessionCookieFreshness.isReady(CampusService.CHECKIN, "JSESSIONID=1"))
        assertTrue(SessionCookieFreshness.isReady(CampusService.CHECKIN, "JSESSIONID=1; _WEU=2"))
        assertTrue(SessionCookieFreshness.isReady(CampusService.CHAOXING, "UID=1"))
        assertTrue(SessionCookieFreshness.isFresh(CampusService.CARD, "", "JSESSIONID=1"))
        assertFalse(SessionCookieFreshness.isFresh(CampusService.CARD, "JSESSIONID=1", "JSESSIONID=1"))
        assertTrue(
            SessionCookieFreshness.isFresh(
                CampusService.CARD,
                "JSESSIONID=1",
                "JSESSIONID=1",
                confirmedByLanding = true,
            ),
        )
        assertTrue(SessionCookieFreshness.isFresh(CampusService.CARD, "JSESSIONID=1", "JSESSIONID=2"))
    }

    @Test
    fun `会话必须同时拿到教务与校园卡才算可用`() {
        val cardOnly = CampusSession(mapOf(CampusService.CARD to "JSESSIONID=c"))
        assertFalse(cardOnly.isUsable)
        val full = cardOnly.withCookie(CampusService.EDU, "JSESSIONID=e")
        assertTrue(full.isUsable)
        assertEquals("JSESSIONID=e", full.edu)
        assertTrue(full.mergeWith(cardOnly).has(CampusService.EDU))
    }

    @Test
    fun `续签退避与自动登录重试策略`() {
        assertEquals(RenewBackoffDecision.Retry(1, 90_000L), RenewBackoff.onFailure(0))
        assertEquals(RenewBackoffDecision.Retry(3, 900_000L), RenewBackoff.onFailure(2))
        assertEquals(RenewBackoffDecision.Exhausted(4), RenewBackoff.onFailure(3))
        assertFalse(RenewBackoff.canAutoRenew(4))
        assertTrue(AutoLoginRetryPolicy.shouldRetry(LoginFailureKind.TIMEOUT, userCancelled = false))
        assertFalse(AutoLoginRetryPolicy.shouldRetry(LoginFailureKind.BAD_CREDENTIALS, userCancelled = false))
        assertFalse(AutoLoginRetryPolicy.shouldRetry(LoginFailureKind.TIMEOUT, userCancelled = true))
        assertEquals(LoginFailureKind.DYNAMIC_CODE_FALLBACK, LoginFailureKind.fromBridge("no_dynamic_input"))
        assertEquals(LoginFailureKind.SLIDER, LoginFailureKind.fromBridge("captcha_timeout"))
    }

    @Test
    fun `只允许学校与学习通域名`() {
        assertTrue(CampusHosts.isAllowed("https://lljw.lit.edu.cn/new/welcome.page"))
        assertTrue(CampusHosts.isAllowed("http://zhyd.sec.lit.edu.cn/zhyd/"))
        assertTrue(CampusHosts.isAllowed("http://lit.fysso.chaoxing.com/sso/lit"))
        assertFalse(CampusHosts.isAllowed("https://evil.example.com/"))
        assertFalse(CampusHosts.isAllowed("javascript:alert(1)"))
        assertFalse(CampusHosts.isAllowed("https://lit.edu.cn.example.com/"))
    }
}
