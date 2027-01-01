package com.openlit.litkoi.data.campus

import com.openlit.litkoi.core.data.campus.ZhydService
import com.openlit.litkoi.core.data.card.CardService
import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.core.data.security.SecretStore
import com.openlit.litkoi.data.AppEvents
import com.openlit.litkoi.data.CasAutoAuth
import com.openlit.litkoi.data.SessionGate
import com.openlit.litkoi.data.Store
import com.openlit.litkoi.data.ZhydWebSession
import com.openlit.litkoi.login.WebSession
import com.openlit.litkoi.notify.KeepAliveScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

//绑定页回来：一张卡和一间寝室电表是同一个 CAS 会话换出来的，必须一起刷
class CampusCoordinator(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
    val card: CardController,
    val power: PowerController,
    val bath: BathController,
    val sso: SsoController,
) {

    private var testJob: Job? = null

    fun onCookie(cookie: String?) {
        card.onCookie(cookie)
        power.fetch()
    }


    //force = true 是有意的：熔断之后 TGC 通常已经不可用，不强制就会走 「复用现有会话」那条捷径，返回成功却什么也没做。
    fun retryAutoLogin() {
        if (sso.ui.value.testBusy) return
        if (!store.session.secrets.has(SecretStore.Scope.Sso)) {
            events.toast("请先保存统一身份账号密码")
            return
        }
        CasAutoAuth.clearAutoBlockState(store)
        sso.reload()
        val gen = gate.current()
        val t0 = System.currentTimeMillis()
        AuthLog.record("CasTest", "manual retry auto login")
        sso.setTestState(busy = true, ok = null, message = "正在重新登录…", error = null)
        testJob?.cancel()
        testJob = scope.launch {
            val res = CasAutoAuth.tryAutoLoginIfEnabled(
                context = store.appContext,
                store = store,
                timeoutMs = 60_000L,
                bypassCooldown = true,
                force = true,
            )
            if (!gate.isCurrent(gen)) return@launch
            when (res) {
                is CasAutoAuth.Result.Success -> onProbeSuccess(res, gen, t0)
                else -> onProbeFailure(res, t0)
            }
        }
    }

    private suspend fun onProbeSuccess(res: CasAutoAuth.Result.Success, gen: Int, t0: Long) {
        val cardRes = withContext(Dispatchers.IO) { runCatching { CardService.fetch(res.ecardCookie) } }
        val cardInfo = cardRes.getOrNull()
        if (cardInfo != null) {
            withContext(Dispatchers.IO) {
                store.session.cardCookie = res.ecardCookie
                store.session.cardEverBound = true
                card.adoptInfo(cardInfo)
            }
        }
        val zhydCookie = ZhydWebSession.obtain(store.appContext)
        val powerInfo = if (!zhydCookie.isNullOrBlank()) {
            withContext(Dispatchers.IO) { runCatching { ZhydService.fetch(zhydCookie) }.getOrNull() }
        } else {
            null
        }
        if (!gate.isCurrent(gen)) return
        if (powerInfo != null && !zhydCookie.isNullOrBlank()) {
            val at = System.currentTimeMillis()
            power.adoptInfo(zhydCookie, powerInfo, at)
            withContext(Dispatchers.IO) { store.recordPowerSample(powerInfo, at) }
            power.refreshDevices(zhydCookie, gen)
        }
        if (!gate.isCurrent(gen)) return

        val ms = System.currentTimeMillis() - t0
        val ok = cardInfo != null
        val cardSummary = if (cardInfo != null) "校园卡 ¥${cardInfo.balance}" else "校园卡验证失败"
        val powerSummary = if (powerInfo != null) "电费 ${powerInfo.kwh}度" else "电费未拉取"
        val msg = "${if (ok) "重登成功" else "拿到会话但验卡失败"}（${"%.1f".format(ms / 1000.0)}s）：" +
            "$cardSummary · $powerSummary"
        AuthLog.record("CasTest", "done ok=$ok ms=$ms card=${cardInfo != null} zhyd=${powerInfo != null}")
        if (ok) runCatching { KeepAliveScheduler.sync(store.appContext, store) }

        card.applyProbeResult(ok, cardRes.exceptionOrNull()?.message)
        power.applyProbeResult(if (powerInfo == null) "电费拉取失败" else null)
        sso.setTestState(busy = false, ok = ok, message = msg, error = null)
        events.toast(if (ok) "自动重登测试成功" else "重登后验卡失败")
    }

    private fun onProbeFailure(res: CasAutoAuth.Result, t0: Long) {
        val ms = System.currentTimeMillis() - t0
        val err = when (res) {
            is CasAutoAuth.Result.DynamicCodeRequired -> res.message
            is CasAutoAuth.Result.BadCredentials -> res.message
            is CasAutoAuth.Result.Failed -> res.message
            is CasAutoAuth.Result.Skipped -> "跳过：${res.reason}"
            is CasAutoAuth.Result.Success -> ""
        }
        AuthLog.record("CasTest", "failed ms=$ms err=$err")
        card.applyProbeResult(false, err)
        power.applyProbeResult(err)
        sso.setTestState(
            busy = false,
            ok = false,
            message = "重登失败（${"%.1f".format(ms / 1000.0)}s）：$err",
            error = null,
        )
        events.toast(err)
    }

    fun unbind(message: String = "已解绑校园卡") {
        AuthLog.record("CardMgr", "unbind card & power")
        card.reset()
        power.reset()
        testJob?.cancel()
        store.clearCard()
        store.clearPower()
        store.clearCheckin()
        bath.reset()
        WebSession.clear()
        CasAutoAuth.clearAutoBlockState(store, clearOkGap = true)
        store.session.secrets.forget(SecretStore.Scope.Sso)
        store.preference.autoCardRefreshOn = false
        sso.reset()
        events.toast(message)
    }
}
