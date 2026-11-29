package com.luolit.app.notify

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.Context
import android.os.Build
import com.luolit.app.data.ApiException
import com.luolit.app.data.AuthLog
import com.luolit.app.data.CardApi
import com.luolit.app.data.CardService
import com.luolit.app.data.CasSso
import com.luolit.app.data.Store
import com.luolit.app.data.ZhydService
import com.luolit.app.data.ZhydWebSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 后台定期保活探针服务：极轻量刷新 `ecard` 与 `zhyd` 首页会话（不拉 60 条历史明细），
 * 延长子站 30 分钟滑动窗口；并在 `TGC` 仍有效时自动静默换票，同时触发低电费（<10 度）告警。
 */
class KeepAliveProbeJob : JobService() {

    private var scope: CoroutineScope? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val appContext = applicationContext
        AuthLog.attach(appContext)
        val store = Store(appContext)
        if (!store.keepAliveOn) {
            AuthLog.record("KeepAlive", "job skipped (disabled)")
            KeepAliveScheduler.sync(appContext, store)
            return false
        }
        val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = jobScope
        jobScope.launch {
            try {
                runProbe(appContext, store, source = "job")
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        AuthLog.attach(applicationContext)
        val reason = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) params.stopReason else -1
        AuthLog.record("KeepAlive", "job stopped early reason=$reason")
        scope?.cancel()
        scope = null
        return true
    }

    companion object {
        private val probeMutex = Mutex()

        data class ProbeResult(
            val cardState: String,
            val zhydState: String,
            val hasTgc: Boolean,
            val summary: String,
        )

        suspend fun runProbe(
            context: Context,
            store: Store,
            source: String = "manual",
        ): ProbeResult = probeMutex.withLock {
            val appContext = context.applicationContext
            AuthLog.attach(appContext)
            val t0 = System.currentTimeMillis()
            val prevAt = withContext(Dispatchers.IO) { store.keepAliveLastAt }
            val idsCookie = CasSso.readIdsCookie()
            val hasTgc = CasSso.hasTgc(idsCookie)

            val cardState = probeCard(appContext, store, hasTgc)
            val zhydState = probePower(appContext, store, hasTgc)

            val now = System.currentTimeMillis()
            val ms = now - t0
            val gapMin = if (prevAt > 0L) (now - prevAt) / 60_000 else -1L
            val batteryIgnored = runCatching {
                BackgroundHealth.check(appContext).ignoringBatteryOptimizations
            }.getOrDefault(false)
            val summary = "卡:${labelOf(cardState)} · 电:${labelOf(zhydState)} · TGC:${if (hasTgc) "有" else "无"}"
            withContext(Dispatchers.IO) {
                store.keepAliveLastAt = now
                store.keepAliveLastSummary = summary
            }
            AuthLog.record(
                "KeepAlive",
                "source=$source card=$cardState zhyd=$zhydState tgc=$hasTgc gapMin=$gapMin ms=$ms " +
                    "batteryIgnored=$batteryIgnored ids=${AuthLog.cookieKeys(idsCookie)}",
            )
            ProbeResult(cardState, zhydState, hasTgc, summary)
        }

        private suspend fun probeCard(
            context: Context,
            store: Store,
            hasTgc: Boolean,
        ): String {
            val existing = withContext(Dispatchers.IO) { store.cardCookie }
            if (existing.isNotBlank()) {
                val res = runCatching { withContext(Dispatchers.IO) { CardService.fetch(existing) } }
                val info = res.getOrNull()
                if (info != null) {
                    saveCardInfo(store, existing, info)
                    return "ok"
                }
                val err = res.exceptionOrNull()
                if ((err as? ApiException)?.auth != true) return "net-err"
                if (!hasTgc) {
                    withContext(Dispatchers.IO) { store.cardCookie = "" }
                    return "expired"
                }
            } else if (!store.cardEverBound || !hasTgc) {
                return "skip"
            }

            val renewed = CasSso.obtainSessionWeb(
                context = context,
                homeUrl = CardApi.HOME,
                targetHost = "ecard.lit.edu.cn",
                fallbackCookieUrl = CardApi.BASE,
                logTag = "CardWeb",
            )
            if (renewed.isNullOrBlank()) {
                withContext(Dispatchers.IO) { store.cardCookie = "" }
                return "renew-failed"
            }
            val fetchRes = runCatching { withContext(Dispatchers.IO) { CardService.fetch(renewed) } }
            val info = fetchRes.getOrNull() ?: return "net-err"
            saveCardInfo(store, renewed, info)
            return "renewed"
        }

        private suspend fun probePower(
            context: Context,
            store: Store,
            hasTgc: Boolean,
        ): String {
            val existing = withContext(Dispatchers.IO) { store.zhydCookie }
            if (existing.isNotBlank()) {
                val res = runCatching { withContext(Dispatchers.IO) { ZhydService.fetch(existing) } }
                val info = res.getOrNull()
                if (info != null) {
                    savePowerInfo(context, store, existing, info)
                    return "ok"
                }
                val err = res.exceptionOrNull()
                if ((err as? ApiException)?.auth != true) return "net-err"
                if (!hasTgc) {
                    withContext(Dispatchers.IO) { store.zhydCookie = "" }
                    return "expired"
                }
            } else if (!store.cardEverBound || !hasTgc) {
                return "skip"
            }

            val renewed = ZhydWebSession.obtain(context)
            if (renewed.isNullOrBlank()) {
                withContext(Dispatchers.IO) { store.zhydCookie = "" }
                return "renew-failed"
            }
            val fetchRes = runCatching { withContext(Dispatchers.IO) { ZhydService.fetch(renewed) } }
            val info = fetchRes.getOrNull() ?: return "net-err"
            savePowerInfo(context, store, renewed, info)
            return "renewed"
        }

        private suspend fun saveCardInfo(store: Store, cookie: String, info: CardApi.CardInfo) {
            withContext(Dispatchers.IO) {
                store.cardCookie = cookie
                store.cardEverBound = true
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
                store.zhydCookie = cookie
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
            "expired" -> "已失效"
            "renew-failed" -> "续签失败"
            "net-err" -> "网络异常"
            else -> "跳过"
        }
    }
}
