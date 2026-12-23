package com.luolit.app.data.edu

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.jw.JwAuth
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.AppEvents
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.CasSso
import com.luolit.app.data.SessionGate
import com.luolit.app.data.Store
import com.luolit.app.notify.KeepAliveProbeJob
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 覆盖两个根因修复：
 *  1. 走 CAS 登录教务（仅有 `Scope.Sso` / TGC、`eduExpected == true`）时的自动重登与主动退出防护；
 *  2. 后台保活探针 `KeepAliveProbeJob.probeEdu` 与摘要格式化。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class EduAuthAndKeepAliveTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }
    private val secretPrefs by lazy { context.getSharedPreferences("litkb-secret", Context.MODE_PRIVATE) }

    @Before
    fun reset() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        secretPrefs.edit().clear().commit()
        store.clearAll()
        AuthLog.attach(context)
        AuthLog.clear()
    }

    private fun seedSsoSecret() {
        secretPrefs.edit().putString("credentials.sso", "opaque-sso").commit()
    }

    private fun seedEduSecret() {
        secretPrefs.edit().putString("credentials.edu", "opaque-edu").commit()
    }

    @Test
    fun `走 CAS 登录教务仅存 Scope_Sso 时 canAutoLogin 为 true 且 retryWithAuto 经 TGC 续期并触发刷新`() = runTest {
        seedSsoSecret()
        store.session.eduEverLoggedIn = true
        store.session.sessionExpired = true
        var refreshSilent: Boolean? = null
        var casObtainCalls = 0
        var casAutoCalls = 0
        var verifiedCookie: String? = null

        val auth = EduAuthController(
            store = store,
            events = AppEvents(),
            gate = SessionGate(),
            scope = this,
            loginJw = { _, _ -> error("should not use jw login") },
            loadEduCreds = { null },
            hasCasTgc = { true },
            obtainCasEduSession = {
                casObtainCalls++
                "JSESSIONID=cas-renewed"
            },
            tryCasAutoLogin = {
                casAutoCalls++
                error("should not invoke cas auto login when TGC works")
            },
            verifyEduCookie = { verifiedCookie = it },
            ioDispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher,
        )
        auth.onRefreshRequested = { silent -> refreshSilent = silent }

        assertTrue(auth.canAutoLogin())
        auth.retryWithAuto(report = true)
        advanceUntilIdle()

        assertEquals(1, casObtainCalls)
        assertEquals(0, casAutoCalls)
        assertEquals("JSESSIONID=cas-renewed", verifiedCookie)
        assertEquals("JSESSIONID=cas-renewed", store.session.cookie)
        assertFalse(store.session.sessionExpired)
        assertEquals(false, refreshSilent)
    }

    @Test
    fun `走 CAS 登录教务且 TGC 失效时 retryWithAuto 会先跑 CAS 自动重登再换票验证`() = runTest {
        seedSsoSecret()
        store.session.eduEverLoggedIn = true
        store.session.sessionExpired = true
        var tgcAlive = false
        var casAutoCalls = 0
        var ssoChangedCalls = 0
        var refreshCalled = false

        val auth = EduAuthController(
            store = store,
            events = AppEvents(),
            gate = SessionGate(),
            scope = this,
            hasCasTgc = { tgcAlive },
            obtainCasEduSession = { if (tgcAlive) "JSESSIONID=edu-after-cas" else null },
            tryCasAutoLogin = {
                casAutoCalls++
                tgcAlive = true
                CasAutoAuth.Result.Success("JSESSIONID=ecard")
            },
            verifyEduCookie = { },
            ioDispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher,
        )
        auth.onSsoChanged = { ssoChangedCalls++ }
        auth.onRefreshRequested = { refreshCalled = true }

        assertTrue(auth.canAutoLogin())
        auth.retryWithAuto()
        advanceUntilIdle()

        assertEquals(1, casAutoCalls)
        assertEquals(1, ssoChangedCalls)
        assertTrue(refreshCalled)
        assertEquals("JSESSIONID=edu-after-cas", store.session.cookie)
        assertFalse(store.session.sessionExpired)
    }

    @Test
    fun `autoLoginMissing 在刷新前能补登已失效的 CAS 教务会话`() = runTest {
        seedSsoSecret()
        store.session.cookie = ""
        store.session.sessionExpired = true

        val auth = EduAuthController(
            store = store,
            events = AppEvents(),
            gate = SessionGate(),
            scope = this,
            hasCasTgc = { true },
            obtainCasEduSession = { "JSESSIONID=missing-recovered" },
            verifyEduCookie = { },
            ioDispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher,
        )

        auth.autoLoginMissing()
        assertEquals("JSESSIONID=missing-recovered", store.session.cookie)
        assertTrue(store.session.eduEverLoggedIn)
        assertFalse(store.session.sessionExpired)
    }

    @Test
    fun `主动退出教务后即使保留 Scope_Sso 也不会自动重登且保活跳过教务`() = runTest {
        seedSsoSecret()
        store.session.startEduSession("JSESSIONID=old")
        store.session.clearCookie()

        val auth = EduAuthController(
            store = store,
            events = AppEvents(),
            gate = SessionGate(),
            scope = this,
            hasCasTgc = { true },
            obtainCasEduSession = { error("must not renew after explicit logout") },
        )
        assertFalse(store.session.eduExpected)
        assertFalse(auth.canAutoLogin())

        val state = KeepAliveProbeJob.probeEdu(
            context = context,
            store = store,
            hasCasTgc = { true },
            obtainCasEdu = { error("must not probe edu after explicit logout") },
        )
        assertEquals("skip", state)
    }

    @Test
    fun `仅登录统一身份从未登过教务时 canAutoLogin 为 false 且保活跳过教务`() = runTest {
        seedSsoSecret()
        val auth = EduAuthController(
            store = store,
            events = AppEvents(),
            gate = SessionGate(),
            scope = this,
            hasCasTgc = { true },
        )
        assertFalse(auth.canAutoLogin())
        assertEquals("skip", KeepAliveProbeJob.probeEdu(context, store, hasCasTgc = { true }))
    }

    @Test
    fun `同时具备教务自有凭证与 CAS 时优先走 JwAuth 并在失败后回退 CAS`() = runTest {
        seedEduSecret()
        seedSsoSecret()
        store.session.eduEverLoggedIn = true
        store.session.sessionExpired = true
        var jwCalls = 0
        var casCalls = 0

        val authOk = EduAuthController(
            store = store,
            events = AppEvents(),
            gate = SessionGate(),
            scope = this,
            loadEduCreds = { SecretStore.Credentials("2024001", "pwd") },
            loginJw = { _, _ ->
                jwCalls++
                JwAuth.Session("JSESSIONID=jw-ok")
            },
            hasCasTgc = { true },
            obtainCasEduSession = {
                casCalls++
                "JSESSIONID=cas-fallback"
            },
            verifyEduCookie = { },
            ioDispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher,
        )
        authOk.retryWithAuto()
        advanceUntilIdle()
        assertEquals(1, jwCalls)
        assertEquals(0, casCalls)
        assertEquals("JSESSIONID=jw-ok", store.session.cookie)

        // JwAuth 失败后回退到 CAS
        store.session.expireEduSession()
        val probeState = KeepAliveProbeJob.probeEdu(
            context = context,
            store = store,
            loadEduCreds = { SecretStore.Credentials("2024001", "pwd") },
            loginJw = { _, _ ->
                jwCalls++
                throw ApiException(false, "验证码识别失败")
            },
            hasCasTgc = { true },
            obtainCasEdu = {
                casCalls++
                "JSESSIONID=cas-fallback"
            },
            verifyCookie = { },
        )
        assertEquals(2, jwCalls)
        assertEquals(1, casCalls)
        assertEquals("renewed", probeState)
        assertEquals("JSESSIONID=cas-fallback", store.session.cookie)
    }

    @Test
    fun `probeEdu 覆盖 ok net-err renewed auto-relogin need-2fa deferred 与升级老用户已过期场景`() = runTest {
        // ok
        store.session.startEduSession("JSESSIONID=live")
        assertEquals("ok", KeepAliveProbeJob.probeEdu(context, store, verifyCookie = { }))
        assertTrue(store.session.eduEverLoggedIn)
        assertFalse(store.session.sessionExpired)

        // net-err 保留现有 cookie
        assertEquals(
            "net-err",
            KeepAliveProbeJob.probeEdu(
                context,
                store,
                verifyCookie = { throw ApiException(false, "timeout") },
            ),
        )
        assertEquals("JSESSIONID=live", store.session.cookie)

        // renewed (TGC 有效)
        seedSsoSecret()
        assertEquals(
            "renewed",
            KeepAliveProbeJob.probeEdu(
                context,
                store,
                verifyCookie = { c -> if (c == "JSESSIONID=live") throw ApiException(true, "expired") },
                hasCasTgc = { true },
                obtainCasEdu = { "JSESSIONID=fresh-tgc" },
            ),
        )
        assertEquals("JSESSIONID=fresh-tgc", store.session.cookie)

        // auto-relogin (TGC 失效走 CasAutoAuth)
        assertEquals(
            "auto-relogin",
            KeepAliveProbeJob.probeEdu(
                context,
                store,
                verifyCookie = { c -> if (c == "JSESSIONID=fresh-tgc") throw ApiException(true, "expired") },
                hasCasTgc = { false },
                obtainCasEdu = { "JSESSIONID=fresh-auto" },
                tryCasAutoLogin = { CasAutoAuth.Result.Success("JSESSIONID=card") },
            ),
        )
        assertEquals("JSESSIONID=fresh-auto", store.session.cookie)

        // deferred 保留现有 cookie
        assertEquals(
            "deferred",
            KeepAliveProbeJob.probeEdu(
                context,
                store,
                verifyCookie = { throw ApiException(true, "expired") },
                hasCasTgc = { false },
                tryCasAutoLogin = { CasAutoAuth.Result.Skipped("recent-ok", transient = true) },
            ),
        )
        assertEquals("JSESSIONID=fresh-auto", store.session.cookie)

        // need-2fa 将教务标为失效
        assertEquals(
            "need-2fa",
            KeepAliveProbeJob.probeEdu(
                context,
                store,
                verifyCookie = { throw ApiException(true, "expired") },
                hasCasTgc = { false },
                tryCasAutoLogin = { CasAutoAuth.Result.DynamicCodeRequired("需要动态码") },
            ),
        )
        assertTrue(store.session.cookie.isBlank())
        assertTrue(store.session.sessionExpired)

        // 升级老用户：cookie 已空、sessionExpired=true、仅有 Scope.Sso，也能通过保活救回
        assertEquals(
            "renewed",
            KeepAliveProbeJob.probeEdu(
                context,
                store,
                verifyCookie = { },
                hasCasTgc = { true },
                obtainCasEdu = { "JSESSIONID=upgraded-recovered" },
            ),
        )
        assertEquals("JSESSIONID=upgraded-recovered", store.session.cookie)
        assertFalse(store.session.sessionExpired)
    }

    @Test
    fun `formatSummary 在教务非 skip 时包含教务状态并在 skip 时省略`() {
        val withEdu = KeepAliveProbeJob.formatSummary("ok", "ok", "skip", "renewed", hasTgc = true)
        assertTrue(withEdu.contains("教务:已续签"))
        assertFalse(withEdu.contains("查寝:"))

        val withoutEdu = KeepAliveProbeJob.formatSummary("ok", "ok", "ok", "skip", hasTgc = false)
        assertFalse(withoutEdu.contains("教务:"))
        assertTrue(withoutEdu.contains("查寝:正常"))
        assertTrue(withoutEdu.contains("TGC:无"))
    }

    @Test
    fun `withEduRenewLock 串行执行教务续签`() = runBlocking {
        val events = mutableListOf<String>()
        val first = async {
            CasSso.withEduRenewLock {
                events.add("enter-1")
                delay(40)
                events.add("exit-1")
            }
        }
        val second = async {
            CasSso.withEduRenewLock {
                events.add("enter-2")
                events.add("exit-2")
            }
        }
        first.await()
        second.await()
        assertEquals(listOf("enter-1", "exit-1", "enter-2", "exit-2"), events)
    }
}
