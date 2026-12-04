package com.luolit.app.data.campus

import com.luolit.app.core.data.campus.ZhydService
import com.luolit.app.core.data.card.CardService
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.AppEvents
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.SessionGate
import com.luolit.app.data.Store
import com.luolit.app.data.ZhydWebSession
import com.luolit.app.login.WebSession
import com.luolit.app.notify.KeepAliveScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 校园卡 / 电费 / 澡堂 / 统一身份四个控制器之上的一层**协调**，本身不写业务逻辑。
 *
 * 存在的理由：有些动作天生跨域，硬塞进任何一个 Controller 都会让它反过来依赖另外两个。
 *  - 绑定页回来：一张卡和一间寝室电表是同一个 CAS 会话换出来的，必须一起刷；
 *  - 「模拟掉线」「重登测试」：诊断功能，要同时清两边的会话、同时贴两边的结果；
 *  - 解绑：四块数据一起清。
 *
 * 判断标准很简单：**只影响一个域的动作放各自的 Controller，影响两个以上的放这里。**
 */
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

    /** 绑定页回来：卡和电费同源，一起刷。 */
    fun onCookie(cookie: String?) {
        card.onCookie(cookie)
        power.fetch()
    }

    /** 仅清掉当前登录态（TGC 与子站 JSESSIONID），保留账号密码，方便反复测掉线恢复。 */
    fun simulateOffline() {
        AuthLog.record("CasTest", "simulate offline (clear cookies, keep Sso creds)")
        card.markOffline("已模拟掉线（保留自动重登凭证）")
        power.markOffline("已模拟掉线")
        testJob?.cancel()
        store.session.cardCookie = ""
        store.session.zhydCookie = ""
        store.preference.ssoAutoBlockedReason = ""
        store.preference.ssoAutoLastFailAt = 0L
        WebSession.clear()
        sso.setTestState(
            busy = false,
            ok = null,
            message = "已清空 TGC 与子站会话（账号密码已保留），可下拉刷新或直接点「模拟掉线并测试重登」",
        )
        events.toast("已模拟掉线（保留账号密码）")
    }

    /** 清空现有会话后立即执行一次完整自动过滑块重登，并校验校园卡与电费接口。 */
    fun testAutoLogin() {
        if (sso.ui.value.testBusy) return
        if (!store.session.secrets.has(SecretStore.Scope.Sso)) {
            sso.setTestState(
                busy = false,
                ok = false,
                message = "请先在上方保存统一身份账号密码",
                error = "请先在上方保存统一身份账号密码",
            )
            events.toast("请先保存统一身份账号密码")
            return
        }
        val gen = gate.current()
        val t0 = System.currentTimeMillis()
        AuthLog.record("CasTest", "start clear-and-relogin")
        card.prepareProbe()
        power.prepareProbe()
        store.session.cardCookie = ""
        store.session.zhydCookie = ""
        store.preference.ssoAutoBlockedReason = ""
        store.preference.ssoAutoLastFailAt = 0L
        WebSession.clear()
        sso.setTestState(
            busy = true,
            ok = null,
            message = "已清空当前会话，正在自动过滑块重登…",
            error = null,
        )
        testJob = scope.launch {
            val res = CasAutoAuth.tryAutoLoginIfEnabled(
                context = store.appContext,
                store = store,
                timeoutMs = 18_000L,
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

    /**
     * 解绑：清掉校园卡与电费的全部本地数据、统一身份凭证、保活与自动刷新配置。
     *
     * 澡堂状态和「卡片自动刷新」开关还挂在 `UiState` 上，由调用方一并清 ——
     * 它们会随 M2 剩下的两块一起搬走。
     */
    fun unbind() {
        AuthLog.record("CardMgr", "unbind card & power")
        card.reset()
        power.reset()
        testJob?.cancel()
        store.clearCard()
        store.clearPower()
        store.clearCheckin()
        // 澡堂的用水码挂在校园卡会话上，磁盘字段已由 clearCard() 带走，内存里的也得清
        bath.reset()
        WebSession.clear()
        // 解绑时清掉熔断标记：下次重新存凭证不该还带着上一次「被动态码挡住」的记忆
        store.preference.ssoAutoBlockedReason = ""
        store.preference.ssoAutoLastFailAt = 0L
        scope.launch(Dispatchers.IO) { store.session.secrets.forget(SecretStore.Scope.Sso) }
        store.preference.autoCardRefreshOn = false
        sso.reset()
        events.toast("已解绑校园卡")
    }
}
