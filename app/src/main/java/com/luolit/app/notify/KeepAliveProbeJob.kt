package com.luolit.app.notify

import android.app.job.JobParameters
import android.annotation.SuppressLint
import android.app.job.JobService
import android.content.Context
import com.luolit.app.LitApplication
import com.luolit.app.core.data.campus.XsfwService
import com.luolit.app.core.data.campus.ZhydService
import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.card.CardService
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.jw.CaptchaSolver
import com.luolit.app.core.data.jw.JwAuth
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.CaptchaOcr
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.CasSso
import com.luolit.app.data.EduWebSession
import com.luolit.app.data.Store
import com.luolit.app.data.XsfwWebSession
import com.luolit.app.data.ZhydWebSession
import com.luolit.app.data.edu.EduAutoLogin
import com.luolit.app.data.hasCampusIdentity
import com.luolit.app.login.CheckinWebActivity
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

//项目没有 WorkManager，job id 范围检查在这里是误报。
@SuppressLint("SpecifyJobSchedulerIdRange")
class KeepAliveProbeJob : JobService() {

    @Volatile
    private var watchdogJob: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val appContext = applicationContext
        AuthLog.attach(appContext)
        val store = Store(appContext)
        if (!store.preference.keepAliveOn) {
            KeepAliveScheduler.sync(appContext, store)
            return false
        }
        val now = System.currentTimeMillis()
        val stale = KeepAliveScheduler.isAlarmStale(appContext, store, now)
        val sinceLastMin = if (store.preference.keepAliveLastAt > 0L) (now - store.preference.keepAliveLastAt) / 60_000 else -1L
        val overdueMin = if (store.preference.keepAliveNextAt > 0L) (now - store.preference.keepAliveNextAt) / 60_000 else -1L
        val expedited = params.jobId == KeepAliveScheduler.WATCHDOG_EXPEDITED_JOB_ID
        if (!expedited && shouldSkipRecentProbe(now, store.preference.keepAliveLastAt)) {
            if (stale) KeepAliveScheduler.scheduleNext(appContext, store)
            return false
        }
        if (stale) KeepAliveScheduler.scheduleNext(appContext, store)
        AuthLog.record(
            "KeepAlive",
            "periodic probe stale=$stale overdueMin=$overdueMin sinceLastMin=$sinceLastMin",
        )
        watchdogJob?.cancel()
        watchdogJob = CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                runProbe(appContext, store, source = if (expedited) "follow-up" else "watchdog", autoTimeoutMs = 18_000L)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        watchdogJob?.cancel()
        watchdogJob = null
        AuthLog.record("KeepAlive", "periodic probe stopped by system")
        return false
    }

    companion object {
        const val MIN_PROBE_GAP_MS = 5 * 60_000L
        private val probeMutex = Mutex()

        fun shouldSkipRecentProbe(now: Long, lastAt: Long): Boolean =
            lastAt > 0L && now - lastAt in 0L until MIN_PROBE_GAP_MS

        internal suspend fun <T> betweenProbes(action: suspend () -> T): T = probeMutex.withLock { action() }

        data class ProbeResult(
            val cardState: String,
            val zhydState: String,
            val xsfwState: String,
            val eduState: String,
            val hasTgc: Boolean,
            val summary: String,
        )

        suspend fun runProbe(
            context: Context,
            store: Store,
            source: String = "manual",
            autoTimeoutMs: Long = 18_000L,
        ): ProbeResult = probeMutex.withLock {
            val appContext = context.applicationContext
            AuthLog.attach(appContext)
            runCatching { CheckinReminderScheduler.sync(appContext, store) }
            val t0 = System.currentTimeMillis()
            val prevAt = withContext(Dispatchers.IO) { store.preference.keepAliveLastAt }
            if ((source == "alarm" || source == "watchdog") && shouldSkipRecentProbe(t0, prevAt)) {
                return@withLock ProbeResult("skip", "skip", "skip", "skip", false, store.preference.keepAliveLastSummary)
            }

            val cardState: String
            val zhydState: String
            val xsfwState: String
            if (CheckinReminderScheduler.shouldPrioritizeXsfw(t0)) {
                xsfwState = probeXsfw(appContext, store, autoTimeoutMs)
                cardState = probeCard(appContext, store, autoTimeoutMs)
                zhydState = probePower(appContext, store, autoTimeoutMs)
            } else {
                cardState = probeCard(appContext, store, autoTimeoutMs)
                zhydState = probePower(appContext, store, autoTimeoutMs)
                xsfwState = probeXsfw(appContext, store, autoTimeoutMs)
            }
            val eduState = probeEdu(appContext, store, autoTimeoutMs)

            val afterProbeAt = System.currentTimeMillis()
            if (xsfwState !in setOf("ok", "renewed", "auto-relogin") &&
                !CheckinWebActivity.isCheckinActive &&
                store.hasCampusIdentity() &&
                CheckinReminderScheduler.shouldFallbackCatchUp(
                    nowMillis = afterProbeAt,
                    reminderOn = store.preference.checkinReminderOn,
                    lastNotifiedDate = store.preference.checkinReminderLastDate,
                )
            ) {
                val today = Instant.ofEpochMilli(afterProbeAt).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                store.preference.checkinReminderLastDate = today
                AuthLog.record("Checkin", "probe fallback catch-up notify xsfw=$xsfwState")
                AppNotifier.notifyCheckin(
                    appContext,
                    "晚间查寝提醒",
                    "已过 20:35 查寝时间，点此确认今晚是否需要定位签到",
                )
            }

            val now = System.currentTimeMillis()
            val ms = now - t0
            val gapMin = if (prevAt > 0L) (now - prevAt) / 60_000 else -1L
            //在全部探活完成之后再读取一次 CAS Cookie，避免子站刚撞回登录页清掉 TGC 时仍按旧值记成 tgc=true
            val idsCookie = CasSso.readIdsCookie()
            val hasTgc = CasSso.hasTgc(idsCookie)
            val batteryIgnored = runCatching {
                BackgroundHealth.check(appContext).ignoringBatteryOptimizations
            }.getOrDefault(false)
            val summary = formatSummary(cardState, zhydState, xsfwState, eduState, hasTgc)
            withContext(Dispatchers.IO) {
                store.preference.keepAliveLastAt = now
                store.preference.keepAliveLastSummary = summary
            }
            AuthLog.record(
                "KeepAlive",
                "source=$source card=$cardState zhyd=$zhydState xsfw=$xsfwState edu=$eduState tgc=$hasTgc gapMin=$gapMin ms=$ms " +
                    "batteryIgnored=$batteryIgnored ids=${AuthLog.cookieKeys(idsCookie)}",
            )
            ProbeResult(cardState, zhydState, xsfwState, eduState, hasTgc, summary)
        }

        internal fun formatSummary(
            cardState: String,
            zhydState: String,
            xsfwState: String,
            eduState: String,
            hasTgc: Boolean,
        ): String = buildString {
            append("卡:${labelOf(cardState)} · 电:${labelOf(zhydState)}")
            if (eduState != "skip") {
                append(" · 教务:${labelOf(eduState)}")
            }
            if (xsfwState != "skip") {
                append(" · 查寝:${labelOf(xsfwState)}")
            }
            append(" · TGC:${if (hasTgc) "有" else "无"}")
        }

        internal suspend fun probeEdu(
            context: Context,
            store: Store,
            autoTimeoutMs: Long = 18_000L,
            verifyCookie: suspend (String) -> Unit = { cookie ->
                withContext(Dispatchers.IO) { EduWebSession.verify(cookie) }
            },
            loadEduCreds: suspend () -> SecretStore.Credentials? = {
                withContext(Dispatchers.IO) { store.session.secrets.load(SecretStore.Scope.Edu) }
            },
            loginJw: suspend (String, String) -> JwAuth.Session = { user, pass ->
                withContext(Dispatchers.IO) {
                    JwAuth.login(user, pass, CaptchaSolver { jpeg -> CaptchaOcr.recognize(context, jpeg) })
                }
            },
            hasCasTgc: () -> Boolean = { CasSso.hasTgc(CasSso.readIdsCookie()) },
            obtainCasEdu: suspend () -> String? = { EduWebSession.obtain(context) },
            tryCasAutoLogin: suspend () -> CasAutoAuth.Result = {
                CasAutoAuth.tryAutoLoginIfEnabled(context, store, timeoutMs = autoTimeoutMs)
            },
        ): String {
            val gate = (context.applicationContext as? LitApplication)?.container?.gate
            val generation = gate?.current()
            fun isCurrent() = generation == null || gate.isCurrent(generation)
            suspend fun expireIfCurrent() = withContext(Dispatchers.IO) {
                if (isCurrent()) store.session.expireEduSession()
            }

            val existing = withContext(Dispatchers.IO) { store.session.cookie }
            if (existing.isNotBlank()) {
                val res = try {
                    verifyCookie(existing)
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
                if (res.isSuccess) {
                    withContext(Dispatchers.IO) {
                        if (isCurrent() && store.session.cookie == existing) {
                            store.session.renewEduSession(existing)
                        }
                    }
                    return "ok"
                }
                val err = res.exceptionOrNull()
                if ((err as? ApiException)?.auth != true) return "net-err"
            }

            return CasSso.withEduRenewLock {
                if (!isCurrent()) return@withEduRenewLock "skip"
                val latest = withContext(Dispatchers.IO) { store.session.cookie }
                if (latest.isNotBlank() && latest != existing) {
                    val res = try {
                        verifyCookie(latest)
                        Result.success(Unit)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                    if (res.isSuccess) {
                        withContext(Dispatchers.IO) {
                            if (isCurrent() && store.session.cookie == latest) {
                                store.session.renewEduSession(latest)
                            }
                        }
                        return@withEduRenewLock "ok"
                    }
                    val err = res.exceptionOrNull()
                    if ((err as? ApiException)?.auth != true) return@withEduRenewLock "net-err"
                }

                val hasEduCreds = store.session.secrets.has(SecretStore.Scope.Edu)
                val eduExpected = store.session.eduExpected
                if (!eduExpected && !hasEduCreds && existing.isBlank()) {
                    return@withEduRenewLock "skip"
                }

                var jwFailureState: String? = null
                if (hasEduCreds) {
                    val creds = loadEduCreds()
                    if (creds != null) {
                        val jwRes = try {
                            val session = EduAutoLogin.attempt(store, ::isCurrent, creds) {
                                loginJw(it.account, it.password).also { session -> verifyCookie(session.cookie) }
                            }
                            Result.success(session?.cookie)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure(e)
                        }
                        val freshCookie = jwRes.getOrNull()
                        if (freshCookie != null) {
                            withContext(Dispatchers.IO) {
                                if (isCurrent()) store.session.renewEduSession(freshCookie)
                            }
                            return@withEduRenewLock "auto-relogin"
                        }
                        val msg = jwRes.exceptionOrNull()?.message.orEmpty()
                        AuthLog.record("KeepAlive", "edu jw-auth failed msg=$msg")
                        jwFailureState = when (store.preference.eduAutoBlockedReason) {
                            CasAutoAuth.BLOCKED_BAD_CREDENTIALS -> "bad-creds"
                            CasAutoAuth.BLOCKED_DYNAMIC_CODE -> "need-2fa"
                            else -> if (jwRes.isFailure) "auto-failed" else "deferred"
                        }
                    }
                }

                if (!isCurrent()) return@withEduRenewLock "skip"
                val canTryCas = hasCasTgc() || store.session.secrets.has(SecretStore.Scope.Sso)
                if (!canTryCas) {
                    if (jwFailureState in setOf("bad-creds", "need-2fa", null) &&
                        (existing.isNotBlank() || latest.isNotBlank())
                    ) {
                        expireIfCurrent()
                    }
                    return@withEduRenewLock jwFailureState ?: "expired"
                }

                val hasTgc = hasCasTgc()
                var renewed = if (hasTgc) obtainCasEdu() else null
                var viaAuto = false
                if (renewed.isNullOrBlank()) {
                    when (val res = tryCasAutoLogin()) {
                        is CasAutoAuth.Result.Success -> {
                            renewed = obtainCasEdu()
                            viaAuto = true
                        }
                        is CasAutoAuth.Result.DynamicCodeRequired -> {
                            if (existing.isNotBlank() || latest.isNotBlank()) {
                                expireIfCurrent()
                            }
                            return@withEduRenewLock "need-2fa"
                        }
                        is CasAutoAuth.Result.BadCredentials -> {
                            if (existing.isNotBlank() || latest.isNotBlank()) {
                                expireIfCurrent()
                            }
                            return@withEduRenewLock "bad-creds"
                        }
                        is CasAutoAuth.Result.Failed -> {
                            return@withEduRenewLock "auto-failed"
                        }
                        is CasAutoAuth.Result.Skipped -> {
                            if (res.transient) return@withEduRenewLock "deferred"
                            return@withEduRenewLock if (existing.isNotBlank() || latest.isNotBlank()) {
                                expireIfCurrent()
                                if (hasTgc) "renew-failed" else "expired"
                            } else {
                                if (store.preference.ssoAutoBlockedReason == CasAutoAuth.BLOCKED_DYNAMIC_CODE) {
                                    "need-2fa"
                                } else {
                                    "expired"
                                }
                            }
                        }
                    }
                }
                if (renewed.isNullOrBlank()) {
                    if (existing.isNotBlank() || latest.isNotBlank()) {
                        expireIfCurrent()
                    }
                    return@withEduRenewLock if (viaAuto) "auto-failed" else "renew-failed"
                }
                val verifyRes = try {
                    verifyCookie(renewed)
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
                if (verifyRes.isFailure) {
                    val err = verifyRes.exceptionOrNull()
                    if ((err as? ApiException)?.auth == true) {
                        if (existing.isNotBlank() || latest.isNotBlank()) {
                            expireIfCurrent()
                        }
                        return@withEduRenewLock "renew-failed"
                    }
                    return@withEduRenewLock "net-err"
                }
                withContext(Dispatchers.IO) {
                    if (isCurrent()) store.session.renewEduSession(renewed)
                }
                if (viaAuto) "auto-relogin" else "renewed"
            }
        }

        private suspend fun probeCard(
            context: Context,
            store: Store,
            autoTimeoutMs: Long,
        ): String {
            val existing = withContext(Dispatchers.IO) { store.session.cardCookie }
            if (existing.isNotBlank()) {
                val res = runCatching { withContext(Dispatchers.IO) { CardService.fetch(existing) } }
                val info = res.getOrNull()
                if (info != null) {
                    saveCardInfo(store, existing, info)
                    return "ok"
                }
                val err = res.exceptionOrNull()
                if ((err as? ApiException)?.auth != true) return "net-err"
            }

            return CasSso.withCardRenewLock {
                val latest = withContext(Dispatchers.IO) { store.session.cardCookie }
                if (latest.isNotBlank() && latest != existing) {
                    val res = runCatching { withContext(Dispatchers.IO) { CardService.fetch(latest) } }
                    val info = res.getOrNull()
                    if (info != null) {
                        saveCardInfo(store, latest, info)
                        return@withCardRenewLock "ok"
                    }
                    val err = res.exceptionOrNull()
                    if ((err as? ApiException)?.auth != true) return@withCardRenewLock "net-err"
                }

                if (!store.session.cardEverBound && existing.isBlank()) {
                    return@withCardRenewLock "skip"
                }

                val hasTgc = CasSso.hasTgc(CasSso.readIdsCookie())
                val renewed = if (hasTgc) {
                    CasSso.obtainSessionWeb(
                        context = context,
                        homeUrl = CardApi.HOME,
                        targetHost = "ecard.lit.edu.cn",
                        fallbackCookieUrl = CardApi.BASE,
                        logTag = "CardWeb",
                    )
                } else {
                    null
                }

                if (!renewed.isNullOrBlank()) {
                    val fetchRes = runCatching { withContext(Dispatchers.IO) { CardService.fetch(renewed) } }
                    val info = fetchRes.getOrNull() ?: return@withCardRenewLock "net-err"
                    saveCardInfo(store, renewed, info)
                    return@withCardRenewLock "renewed"
                }

                when (val res = CasAutoAuth.tryAutoLoginIfEnabled(context, store, timeoutMs = autoTimeoutMs)) {
                    is CasAutoAuth.Result.Success -> {
                        val fresh = withContext(Dispatchers.IO) { store.session.cardCookie }
                        val fetchRes = runCatching { withContext(Dispatchers.IO) { CardService.fetch(fresh) } }
                        val info = fetchRes.getOrNull() ?: return@withCardRenewLock "net-err"
                        saveCardInfo(store, fresh, info)
                        "auto-relogin"
                    }
                    is CasAutoAuth.Result.DynamicCodeRequired -> {
                        withContext(Dispatchers.IO) { store.session.cardCookie = "" }
                        "need-2fa"
                    }
                    is CasAutoAuth.Result.BadCredentials -> {
                        withContext(Dispatchers.IO) { store.session.cardCookie = "" }
                        "bad-creds"
                    }
                    is CasAutoAuth.Result.Failed -> {
                        "auto-failed"
                    }
                    is CasAutoAuth.Result.Skipped -> when {
                        res.transient -> "deferred"
                        existing.isNotBlank() || latest.isNotBlank() -> {
                            withContext(Dispatchers.IO) { store.session.cardCookie = "" }
                            if (hasTgc) "renew-failed" else "expired"
                        }
                        else -> {
                            if (store.preference.ssoAutoBlockedReason == CasAutoAuth.BLOCKED_DYNAMIC_CODE) "need-2fa" else "skip"
                        }
                    }
                }
            }
        }

        private suspend fun probePower(
            context: Context,
            store: Store,
            autoTimeoutMs: Long,
        ): String {
            val existing = withContext(Dispatchers.IO) { store.session.zhydCookie }
            if (existing.isNotBlank()) {
                val res = runCatching { withContext(Dispatchers.IO) { ZhydService.fetch(existing) } }
                val info = res.getOrNull()
                if (info != null) {
                    savePowerInfo(context, store, existing, info)
                    return "ok"
                }
                val err = res.exceptionOrNull()
                if ((err as? ApiException)?.auth != true) return "net-err"
            }

            return CasSso.withPowerRenewLock {
                val latest = withContext(Dispatchers.IO) { store.session.zhydCookie }
                if (latest.isNotBlank() && latest != existing) {
                    val res = runCatching { withContext(Dispatchers.IO) { ZhydService.fetch(latest) } }
                    val info = res.getOrNull()
                    if (info != null) {
                        savePowerInfo(context, store, latest, info)
                        return@withPowerRenewLock "ok"
                    }
                    val err = res.exceptionOrNull()
                    if ((err as? ApiException)?.auth != true) return@withPowerRenewLock "net-err"
                }

                if (!store.session.cardEverBound && existing.isBlank()) {
                    return@withPowerRenewLock "skip"
                }

                val hasTgc = CasSso.hasTgc(CasSso.readIdsCookie())
                var renewed = if (hasTgc) ZhydWebSession.obtain(context) else null
                var viaAuto = false
                if (renewed.isNullOrBlank()) {
                    when (val res = CasAutoAuth.tryAutoLoginIfEnabled(context, store, timeoutMs = autoTimeoutMs)) {
                        is CasAutoAuth.Result.Success -> {
                            renewed = ZhydWebSession.obtain(context)
                            viaAuto = true
                        }
                        is CasAutoAuth.Result.DynamicCodeRequired -> {
                            withContext(Dispatchers.IO) { store.session.zhydCookie = "" }
                            return@withPowerRenewLock "need-2fa"
                        }
                        is CasAutoAuth.Result.BadCredentials -> {
                            withContext(Dispatchers.IO) { store.session.zhydCookie = "" }
                            return@withPowerRenewLock "bad-creds"
                        }
                        is CasAutoAuth.Result.Failed -> {
                            return@withPowerRenewLock "auto-failed"
                        }
                        is CasAutoAuth.Result.Skipped -> {
                            if (res.transient) return@withPowerRenewLock "deferred"
                            return@withPowerRenewLock if (existing.isNotBlank() || latest.isNotBlank()) {
                                withContext(Dispatchers.IO) { store.session.zhydCookie = "" }
                                if (hasTgc) "renew-failed" else "expired"
                            } else {
                                if (store.preference.ssoAutoBlockedReason == CasAutoAuth.BLOCKED_DYNAMIC_CODE) "need-2fa" else "skip"
                            }
                        }
                    }
                }
                if (renewed.isNullOrBlank()) {
                    withContext(Dispatchers.IO) { store.session.zhydCookie = "" }
                    return@withPowerRenewLock if (viaAuto) "auto-failed" else "renew-failed"
                }
                val fetchRes = runCatching { withContext(Dispatchers.IO) { ZhydService.fetch(renewed) } }
                val info = fetchRes.getOrNull() ?: return@withPowerRenewLock "net-err"
                savePowerInfo(context, store, renewed, info)
                if (viaAuto) "auto-relogin" else "renewed"
            }
        }

        private suspend fun probeXsfw(
            context: Context,
            store: Store,
            autoTimeoutMs: Long,
        ): String {
            val existing = withContext(Dispatchers.IO) { store.session.xsfwCookie }
            if (existing.isBlank() && !store.preference.checkinReminderOn) {
                return "skip"
            }
            if (XsfwService.hasSession(existing)) {
                val res = runCatching { withContext(Dispatchers.IO) { XsfwService.fetchStatusWithCookie(existing) } }
                val pair = res.getOrNull()
                if (pair != null) {
                    saveXsfwStatus(context, store, pair.first, pair.second)
                    return "ok"
                }
                val err = res.exceptionOrNull()
                if ((err as? ApiException)?.auth != true) return "net-err"
            }

            return CasSso.withXsfwRenewLock {
                val latest = withContext(Dispatchers.IO) { store.session.xsfwCookie }
                if (XsfwService.hasSession(latest) && latest != existing) {
                    val res = runCatching { withContext(Dispatchers.IO) { XsfwService.fetchStatusWithCookie(latest) } }
                    val pair = res.getOrNull()
                    if (pair != null) {
                        saveXsfwStatus(context, store, pair.first, pair.second)
                        return@withXsfwRenewLock "ok"
                    }
                    val err = res.exceptionOrNull()
                    if ((err as? ApiException)?.auth != true) return@withXsfwRenewLock "net-err"
                }

                if (!store.session.cardEverBound && existing.isBlank() && !store.preference.checkinReminderOn) {
                    return@withXsfwRenewLock "skip"
                }

                val hasTgc = CasSso.hasTgc(CasSso.readIdsCookie())
                var renewed = if (hasTgc) XsfwWebSession.obtain(context) else null
                var viaAuto = false
                if (renewed.isNullOrBlank()) {
                    when (val res = CasAutoAuth.tryAutoLoginIfEnabled(context, store, timeoutMs = autoTimeoutMs)) {
                        is CasAutoAuth.Result.Success -> {
                            renewed = XsfwWebSession.obtain(context)
                            viaAuto = true
                        }
                        is CasAutoAuth.Result.DynamicCodeRequired -> {
                            withContext(Dispatchers.IO) { store.session.xsfwCookie = "" }
                            return@withXsfwRenewLock "need-2fa"
                        }
                        is CasAutoAuth.Result.BadCredentials -> {
                            withContext(Dispatchers.IO) { store.session.xsfwCookie = "" }
                            return@withXsfwRenewLock "bad-creds"
                        }
                        is CasAutoAuth.Result.Failed -> {
                            return@withXsfwRenewLock "auto-failed"
                        }
                        is CasAutoAuth.Result.Skipped -> {
                            if (res.transient) return@withXsfwRenewLock "deferred"
                            return@withXsfwRenewLock if (existing.isNotBlank() || latest.isNotBlank()) {
                                withContext(Dispatchers.IO) { store.session.xsfwCookie = "" }
                                if (hasTgc) "renew-failed" else "expired"
                            } else {
                                if (store.preference.ssoAutoBlockedReason == CasAutoAuth.BLOCKED_DYNAMIC_CODE) "need-2fa" else "skip"
                            }
                        }
                    }
                }
                if (renewed.isNullOrBlank()) {
                    withContext(Dispatchers.IO) { store.session.xsfwCookie = "" }
                    return@withXsfwRenewLock if (viaAuto) "auto-failed" else "renew-failed"
                }
                val fetchRes = runCatching { withContext(Dispatchers.IO) { XsfwService.fetchStatusWithCookie(renewed) } }
                val pair = fetchRes.getOrNull()
                if (pair == null) {
                    val err = fetchRes.exceptionOrNull()
                    if ((err as? ApiException)?.auth == true) {
                        withContext(Dispatchers.IO) { store.session.xsfwCookie = "" }
                        return@withXsfwRenewLock "renew-failed"
                    }
                    return@withXsfwRenewLock "net-err"
                }
                saveXsfwStatus(context, store, pair.first, pair.second)
                if (viaAuto) "auto-relogin" else "renewed"
            }
        }

        private suspend fun saveXsfwStatus(
            context: Context,
            store: Store,
            cookie: String,
            status: XsfwService.CheckinStatus,
        ) {
            val now = System.currentTimeMillis()
            withContext(Dispatchers.IO) {
                store.session.xsfwCookie = cookie
                store.saveCheckinStatus(status, now)
                if (CheckinReminderScheduler.shouldCancelNotification(
                        status = status,
                        nowMillis = now,
                        lastNotifiedDate = store.preference.checkinReminderLastDate,
                    )
                ) {
                    AppNotifier.cancelCheckin(context)
                }
                if (!CheckinWebActivity.isCheckinActive && CheckinReminderScheduler.shouldCatchUpReminder(
                        nowMillis = now,
                        reminderOn = store.preference.checkinReminderOn,
                        lastNotifiedDate = store.preference.checkinReminderLastDate,
                        status = status,
                    )
                ) {
                    val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                    store.preference.checkinReminderLastDate = today
                    val datePrefix = if (status.kqrq.isNotBlank()) "${status.kqrq} " else "今晚"
                    val tail = if (status.inTime) "当前已在签到时段内，点此一键定位签到" else "点此查看查寝状态"
                    AuthLog.record("Checkin", "probe catch-up notify date=${status.kqrq} inTime=${status.inTime}")
                    AppNotifier.notifyCheckin(
                        context,
                        "今晚需要查寝签到",
                        "$datePrefix 在考勤名单内，$tail",
                    )
                }
            }
        }

        private suspend fun saveCardInfo(store: Store, cookie: String, info: CardApi.CardInfo) {
            withContext(Dispatchers.IO) {
                store.session.cardCookie = cookie
                store.session.cardEverBound = true
                store.cardBalance = info.balance
                store.cardName = info.name
                store.cardNo = info.cardNo
                store.cardDept = info.department
                store.cardValid = info.validUntil
                store.cardAt = System.currentTimeMillis()
            }
        }

        private suspend fun savePowerInfo(
            context: Context,
            store: Store,
            cookie: String,
            info: ZhydService.PowerInfo,
        ) {
            val now = System.currentTimeMillis()
            withContext(Dispatchers.IO) {
                store.session.zhydCookie = cookie
                store.powerBuilding = info.building
                store.powerRoom = info.room
                store.powerKwh = info.kwh
                store.powerMoney = info.money
                store.powerSubsidy = info.subsidy
                store.powerSubsidyMoney = info.subsidyMoney
                store.powerAt = now
                store.recordPowerSample(info, now)
                PowerAlertChecker.evaluateAndNotify(context, store, info.kwh, info.room, now)
            }
        }

        private fun labelOf(state: String): String = when (state) {
            "ok" -> "正常"
            "renewed" -> "已续签"
            "auto-relogin" -> "已自动重登"
            "need-2fa" -> "需动态码"
            "bad-creds" -> "密码有误"
            "auto-failed" -> "重登失败"
            "deferred" -> "稍后重试"
            "expired" -> "已失效"
            "renew-failed" -> "续签失败"
            "net-err" -> "网络异常"
            else -> "跳过"
        }
    }
}
