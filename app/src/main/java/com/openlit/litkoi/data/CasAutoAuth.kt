package com.openlit.litkoi.data

import android.content.Context
import com.openlit.litkoi.core.data.auth.CampusService
import com.openlit.litkoi.core.data.auth.CampusSession
import com.openlit.litkoi.core.data.auth.LoginFailureKind
import com.openlit.litkoi.core.data.card.CardApi
import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.core.data.security.SecretStore
import com.openlit.litkoi.notify.KeepAliveScheduler
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

//一旦检测到页面进入企业微信动态验证码或账号密码错误，立即停手并写入 Store.ssoAutoBlockedReason，后续探活和刷新不再反复提交请求去轰炸风控。
//Android 12+ 禁止后台启动 Activity（BAL 限制），所以那条路上根本没有「弹窗」这个能力；就算能，动态码来自企业微信、两分钟失效，半夜弹出的框到用户早上看见时码早废了。
internal object CasAutoAuth {

    const val BLOCKED_DYNAMIC_CODE = "dynamic_code"
    const val BLOCKED_BAD_CREDENTIALS = "bad_credentials"
    private const val DEFAULT_TIMEOUT_MS = 60_000L
    internal const val FAIL_COOLDOWN_MS = 5 * 60_000L
    private const val BURST_DEDUP_MS = 12_000L

    internal const val MIN_OK_GAP_MS = 20 * 60_000L

    internal const val MAX_FAILED_LOGINS_PER_DAY = 8

    internal fun withinOkGap(now: Long, lastOkAt: Long): Boolean =
        lastOkAt > 0L && now - lastOkAt in 0 until MIN_OK_GAP_MS

    internal fun dailyCapReached(countDay: String, count: Int, today: String): Boolean =
        countDay == today && count >= MAX_FAILED_LOGINS_PER_DAY

    private val autoMutex = Mutex()

    internal suspend fun <T> betweenLogins(action: suspend () -> T): T =
        autoMutex.withLock { CasSso.withWebLock(action) }

    sealed interface Result {
        data class Success(val session: CampusSession) : Result {
            constructor(ecardCookie: String) : this(
                CampusSession(linkedMapOf(CampusService.CARD to ecardCookie)),
            )

            val ecardCookie: String get() = session.card
        }
        data class DynamicCodeRequired(val message: String) : Result
        data class BadCredentials(val message: String) : Result
        data class Failed(val message: String) : Result
        data class Skipped(val reason: String, val transient: Boolean = false) : Result
    }

    fun canAttempt(
        store: Store,
        now: Long = System.currentTimeMillis(),
        bypassCooldown: Boolean = false,
    ): Boolean {
        if (!store.session.secrets.has(SecretStore.Scope.Sso)) return false
        if (store.preference.ssoAutoBlockedReason.isNotBlank()) return false
        val lastFail = store.preference.ssoAutoLastFailAt
        if (!bypassCooldown && lastFail > 0L && now - lastFail < FAIL_COOLDOWN_MS) return false
        if (bypassCooldown && shouldSkipBurst(now, lastFail)) return false
        return true
    }

    internal fun shouldSkipBurst(now: Long, lastFailAt: Long): Boolean =
        lastFailAt > 0L && now - lastFailAt in 0 until BURST_DEDUP_MS

    //绝不能因为 WebView 里还残留着服务端已失效的旧 TGC 和旧 JSESSIONID 就直接返回旧 cookie，否则会跳过滑块自动重登并陷入 302 死循环。
    internal fun shouldReuseSessionAfterLock(
        okAtBeforeLock: Long,
        currentOkAt: Long,
        cardCookieBeforeLock: String,
        currentCardCookie: String,
    ): Boolean {
        if (currentOkAt > okAtBeforeLock && currentOkAt > 0L) return true
        return CardApi.hasSession(currentCardCookie) && currentCardCookie != cardCookieBeforeLock
    }

    //不清 ssoAutoLoginCount 会导致撞满 8 次上限后，改完密码或手动登录当天仍被锁死。
    fun clearAutoBlockState(store: Store, clearOkGap: Boolean = false) {
        store.preference.ssoAutoBlockedReason = ""
        store.preference.ssoAutoLastFailAt = 0L
        store.preference.ssoAutoLoginCount = 0
        if (clearOkGap) store.preference.ssoAutoLastOkAt = 0L
    }

    //若未提交表单就落地，必须至少持有 TGC（有效 SSO 跳转），绝不能把残留的旧 ecard JSESSIONID 直接 200 返回当成成功，否则会跳过 CAS、刷不出新 TGC 且锁死 20 分钟间隔。
    internal fun isVerifiedAutoLoginLanding(submitted: Boolean, hasTgc: Boolean): Boolean =
        submitted || hasTgc

    fun blockedMessage(reason: String): String = when (reason) {
        BLOCKED_DYNAMIC_CODE -> "统一身份触发企业微信动态验证码，请手动登录"
        BLOCKED_BAD_CREDENTIALS -> "统一身份账号或密码有误，请重新保存或手动登录"
        else -> "统一身份登录已失效，请重新绑定"
    }

    suspend fun tryAutoLoginIfEnabled(
        context: Context,
        store: Store,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        bypassCooldown: Boolean = false,
        force: Boolean = false,
    ): Result {
        if (!force && !store.session.secrets.has(SecretStore.Scope.Sso)) return Result.Skipped("no-creds")
        val okAtBeforeLock = store.preference.ssoAutoLastOkAt
        val cardCookieBeforeLock = store.session.cardCookie
        return autoMutex.withLock {
            if (!force && store.preference.ssoAutoBlockedReason.isNotBlank()) {
                val reason = store.preference.ssoAutoBlockedReason
                AuthLog.record("CasAuto", "skip blocked=$reason")
                return@withLock when (reason) {
                    BLOCKED_DYNAMIC_CODE -> Result.DynamicCodeRequired(blockedMessage(reason))
                    BLOCKED_BAD_CREDENTIALS -> Result.BadCredentials(blockedMessage(reason))
                    else -> Result.Skipped(reason)
                }
            }
            if (
                !force &&
                CasSso.hasTgc(CasSso.readIdsCookie()) &&
                shouldReuseSessionAfterLock(
                    okAtBeforeLock = okAtBeforeLock,
                    currentOkAt = store.preference.ssoAutoLastOkAt,
                    cardCookieBeforeLock = cardCookieBeforeLock,
                    currentCardCookie = store.session.cardCookie,
                )
            ) {
                val existingCard = store.session.cardCookie
                if (CardApi.hasSession(existingCard)) {
                    AuthLog.record("CasAuto", "reuse active session after lock")
                    return@withLock Result.Success(existingCard)
                }
                val silent = CasSso.obtainSessionWeb(
                    context = context.applicationContext,
                    homeUrl = CardApi.HOME,
                    targetHost = "ecard.lit.edu.cn",
                    fallbackCookieUrl = CardApi.BASE,
                    logTag = "CardWeb",
                )
                if (!silent.isNullOrBlank()) {
                    store.session.cardCookie = silent
                    store.session.cardEverBound = true
                    AuthLog.record("CasAuto", "reuse tgc silent ok")
                    return@withLock Result.Success(silent)
                }
            }
            val now = System.currentTimeMillis()
            if (!force) {
                val lastFail = store.preference.ssoAutoLastFailAt
                if (!bypassCooldown && lastFail > 0L && now - lastFail < FAIL_COOLDOWN_MS) {
                    AuthLog.record("CasAuto", "skip cooldown")
                    return@withLock Result.Skipped("cooldown", transient = true)
                }
                if (bypassCooldown && shouldSkipBurst(now, lastFail)) {
                    AuthLog.record("CasAuto", "skip burst-dedup")
                    return@withLock Result.Skipped("burst-dedup", transient = true)
                }
            }

            val today = LocalDate.now().toString()
            if (dailyCapReached(store.preference.ssoAutoLoginDay, store.preference.ssoAutoLoginCount, today)) {
                AuthLog.record(
                    "CasAuto",
                    "skip daily-cap failures=${store.preference.ssoAutoLoginCount} force=$force",
                )
                return@withLock Result.Skipped(
                    "今天自动重登失败已达上限（$MAX_FAILED_LOGINS_PER_DAY 次），请手动登录",
                    transient = true,
                )
            }
            if (!force && withinOkGap(now, store.preference.ssoAutoLastOkAt)) {
                val gapMin = (now - store.preference.ssoAutoLastOkAt) / 60_000
                AuthLog.record("CasAuto", "skip recent-ok gapMin=$gapMin")
                return@withLock Result.Skipped("recent-ok", transient = true)
            }

            val creds = store.session.secrets.load(SecretStore.Scope.Sso) ?: return@withLock Result.Skipped("no-creds")
            AuthLog.record(
                "CasAuto",
                "start timeoutMs=$timeoutMs force=$force failuresToday=${currentFailures(store, today)}",
            )
            store.preference.ssoAutoTotalAttempts += 1
            val res = login(context.applicationContext, creds.account, creds.password, timeoutMs)
            when (res) {
                is Result.Success -> {
                    store.preference.ssoAutoSuccessCount = store.preference.ssoAutoSuccessCount + 1
                    store.preference.ssoAutoBlockedReason = ""
                    store.preference.ssoAutoLastFailAt = 0L
                    store.preference.ssoAutoLastOkAt = System.currentTimeMillis()
                    store.preference.ssoAutoLoginDay = today
                    store.preference.ssoAutoLoginCount = 0
                    store.applyCampusSession(res.session, manual = false)
                    store.session.cardEverBound = store.session.cardEverBound || store.session.cardBound
                    AuthLog.record(
                        "CasAuto",
                        "ok services=${res.session.availableServices} card=${AuthLog.cookieKeys(res.ecardCookie)} " +
                            "tgc=${CasSso.hasTgc(CasSso.readIdsCookie())}",
                    )
                    runCatching { KeepAliveScheduler.sync(context.applicationContext, store) }
                }
                is Result.DynamicCodeRequired -> {
                    recordFailure(store, today)
                    store.preference.ssoAutoBlockedReason = BLOCKED_DYNAMIC_CODE
                    AuthLog.record("CasAuto", "stopped reason=dynamic_code")
                }
                is Result.BadCredentials -> {
                    recordFailure(store, today)
                    store.preference.ssoAutoBlockedReason = BLOCKED_BAD_CREDENTIALS
                    AuthLog.record("CasAuto", "stopped reason=bad_credentials msg=${res.message}")
                }
                is Result.Failed -> {
                    recordFailure(store, today)
                    store.preference.ssoAutoLastFailAt = System.currentTimeMillis()
                    AuthLog.record("CasAuto", "failed msg=${res.message}")
                }
                is Result.Skipped -> Unit
            }
            res
        }
    }

    private fun currentFailures(store: Store, today: String): Int =
        if (store.preference.ssoAutoLoginDay == today) store.preference.ssoAutoLoginCount else 0

    private fun recordFailure(store: Store, today: String) {
        store.preference.ssoAutoLoginCount = currentFailures(store, today) + 1
        store.preference.ssoAutoLoginDay = today
        store.preference.ssoAutoFailCount = store.preference.ssoAutoFailCount + 1
    }

    suspend fun login(
        context: Context,
        account: String,
        password: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Result = CasSso.withWebLock {
        withContext(Dispatchers.Main.immediate) {
            val controller = CasLoginController(context.applicationContext)
            controller.submitCredentials(account, password)
            val state = withTimeoutOrNull(timeoutMs) {
                controller.state.first { it is CasLoginState.Success || it is CasLoginState.Failed }
            }
            val resolved = state ?: CasLoginState.Failed(
                "统一身份自动重登超时",
                kind = LoginFailureKind.TIMEOUT,
            )
            controller.destroy()
            when (resolved) {
                is CasLoginState.Success -> Result.Success(resolved.session)
                is CasLoginState.DynamicCodeRequired -> Result.DynamicCodeRequired(resolved.message)
                is CasLoginState.Failed -> {
                    if (resolved.kind == LoginFailureKind.BAD_CREDENTIALS) {
                        Result.BadCredentials(resolved.message)
                    } else {
                        Result.Failed(resolved.message)
                    }
                }
                else -> Result.Failed("统一身份自动重登超时")
            }
        }
    }
}
