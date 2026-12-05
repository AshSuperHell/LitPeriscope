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
 *  - 「立即重试自动登录」：重登成功要同时更新卡与电费的显示，失败要同时贴原因；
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
    /*
     * `simulateOffline()` / `testAutoLogin()` 已于 2026-12-05 删除。
     *
     * 它们从写出来就没有消费方：唯一的转发在 `TaskViewModel` 上，零调用。
     * 而它们也不该有消费方 —— 两个都会主动清掉还能用的会话，给用户点等于把他踢下线；
     * 真正的用户需求是「被动态码挡住之后，让我再试一次」，那是 [retryAutoLogin]。
     * 需要重新制造掉线时，把本机凭证清掉再存一次即可，不必留一条专门的后门。
     */

    /**
     * 用户点「立即重试自动登录」：只清熔断标记，**不动现有会话**。
     *
     * 与已删除的 `testAutoLogin` 的区别就在这一点：那个会先清掉 TGC 与子站会话
     * （诊断用），而用户只是被动态码挡过一次时，清会话等于把还能用的余额也踢掉。
     *
     * `force = true` 是有意的：熔断之后 TGC 通常已经不可用，不强制就会走
     * 「复用现有会话」那条捷径，返回成功却什么也没做。
     */
    fun retryAutoLogin() {
        if (sso.ui.value.testBusy) return
        if (!store.session.secrets.has(SecretStore.Scope.Sso)) {
            events.toast("请先保存统一身份账号密码")
            return
        }
        store.preference.ssoAutoBlockedReason = ""
        store.preference.ssoAutoLastFailAt = 0L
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
     * 澡堂与「卡片自动刷新」各有自己的 Controller（`BathController` / `RefreshController`），
     * 状态不在 `UiState` 上；澡堂会话与缓存由本方法直接清，刷新开关由调用方按账号策略处理。
     */
    fun unbind(message: String = "已解绑校园卡") {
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
        events.toast(message)
    }
}
