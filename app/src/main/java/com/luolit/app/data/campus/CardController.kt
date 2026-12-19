package com.luolit.app.data.campus

import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.card.CardLossService
import com.luolit.app.core.data.card.CardRechargeService
import com.luolit.app.core.data.card.CardService
import com.luolit.app.core.data.card.CardTradeService
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.sync.SyncCard
import com.luolit.app.core.model.CardTrade
import java.time.LocalDate
import com.luolit.app.data.AppEvent
import com.luolit.app.data.AppEvents
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.CasSso
import com.luolit.app.data.SessionGate
import com.luolit.app.data.Store
import com.luolit.app.model.CardUiState
import com.luolit.app.notify.KeepAliveScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 校园卡（`ecard.lit.edu.cn`）：余额读取、会话静默续签、充值下单。
 *
 * 从 `ui/CampusCardController`（959 行）拆出来时做了两件事：
 *  - 状态从「整份 `UiState` 的一个字段」变成自己的 `StateFlow<CardUiState>`；
 *  - 「登录回来顺手刷新电费」这类**跨域**动作上移到 [CampusCoordinator]，这里只管卡自己。
 *
 * 会话续签仍留在这里而不是继续上移：校园卡和电费走的是**两套不同的换票路径**
 * （`ecard` 用 `CasSso.obtainSessionWeb` + TGC，`zhyd` 用 `ZhydWebSession.obtain`），
 * 强行合并只会变成一堆 if。两边共用的只有「自动重登结果 → 异常」那段映射，
 * 已抽到 [renewFailure]。
 */
class CardController(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
    /** 卡失效/绑定会改统一身份的「阻断原因」，通知那边重读一次。 */
    private val onSsoChanged: () -> Unit = {},
) {

    private var rechargeJob: Job? = null
    private var tradesJob: Job? = null
    private var statusJob: Job? = null
    private var lossJob: Job? = null

    private val _ui = MutableStateFlow(read(store))
    val ui: StateFlow<CardUiState> = _ui.asStateFlow()

    companion object {

        private const val INCOMPLETE = "校园卡未登录或信息不完整，请登录或刷新余额后重试"
        private const val TRADES_FRESH_MS = 3 * 60 * 1000L

        /** 有卡号、有水控 openId、且确实绑定过，才谈得上充值。 */
        fun canRecharge(store: Store): Boolean =
            store.session.cardBound && store.cardNo.isNotBlank() && store.cardWaterOpenId.isNotBlank()

        /** 从磁盘读一份界面状态。瞬时字段（忙碌、错误、支付请求）一律取默认值。 */
        fun read(store: Store): CardUiState = CardUiState(
            bound = store.session.cardBound,
            balance = store.cardBalance,
            name = store.cardName,
            cardNo = store.cardNo,
            department = store.cardDept,
            validUntil = store.cardValid,
            at = store.cardAt,
            canRecharge = canRecharge(store),
        )
    }

    /**
     * 重读磁盘上的持久字段，保留进行中的充值/支付。
     *
     * [keepBusy] 用于「正在充值、顺手把新余额读回来」的场景：那里 [busy] 指的是刷新，
     * 不该被一次内部重读抹掉。
     */
    fun reload(keepBusy: Boolean = false) = _ui.update {
        read(store).copy(
            bindRequest = it.bindRequest,
            busy = if (keepBusy) it.busy else false,
            recharging = it.recharging,
            rechargeError = it.rechargeError,
            trades = it.trades,
            tradesAt = it.tradesAt,
            tradesDays = it.tradesDays,
            tradesBusy = it.tradesBusy,
            tradesError = it.tradesError,
            cardStatus = it.cardStatus,
            statusBusy = it.statusBusy,
            statusError = it.statusError,
            lossBusy = it.lossBusy,
        )
    }

    /** 退出登录 / 解绑：连瞬时字段一起清掉。 */
    fun reset() {
        rechargeJob?.cancel()
        tradesJob?.cancel()
        statusJob?.cancel()
        lossJob?.cancel()
        _ui.value = CardUiState()
    }

    /* ---------------- 绑定 ---------------- */

    /**
     * 显式请求绑定：把 [CardUiState.bindRequest] 加一，由界面层拉起 `CardLoginActivity`。
     *
     * **只有用户自己点「绑定 / 重新绑定」才该触发这里**。刷新失败/未绑卡时不要调它 ——
     * 之前 [refresh] 在这个分支里也调了一次，本意是「没绑就去绑」，结果一旦把这个计数器
     * 接上界面，概览页每下拉一次就会弹出统一身份登录页，对只想看看课表的人非常打扰。
     */
    fun requestBind() = _ui.update { it.copy(bindRequest = it.bindRequest + 1) }

    fun consumeBindRequest() = _ui.update { it.copy(bindRequest = 0L) }

    private fun idsKeysInWebView(): String = AuthLog.cookieKeys(CasSso.readIdsCookie())

    /** 绑定页回来了：换上新 cookie，清掉旧卡的水控凭证，立刻读一次余额。 */
    fun onCookie(cookie: String?) {
        if (!CardApi.hasSession(cookie)) return
        AuthLog.record("CardMgr", "bound cookie=${AuthLog.cookieKeys(cookie)} ids=${idsKeysInWebView()}")
        val changedSession = cookie != store.session.cardCookie
        if (changedSession) {
            rechargeJob?.cancel()
            tradesJob?.cancel()
            statusJob?.cancel()
            lossJob?.cancel()
            store.cardWaterOpenId = ""
            store.clearCardTrades()
        }
        store.session.cardCookie = cookie!!
        store.session.cardEverBound = true
        CasAutoAuth.clearAutoBlockState(store)
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        _ui.update {
            it.copy(
                bound = true,
                canRecharge = it.cardNo.isNotBlank() && canRecharge(store),
                busy = true,
                error = null,
                rechargeError = if (changedSession) null else it.rechargeError,
            )
        }
        onSsoChanged()
        fetch()
    }

    /* ---------------- 余额 ---------------- */

    fun refresh() {
        val canRenew = store.session.cardEverBound &&
            (CasSso.hasTgc(CasSso.readIdsCookie()) || CasAutoAuth.canAttempt(store, bypassCooldown = true))
        if (!store.session.cardBound && !canRenew) {
            // **不在这里拉起绑定页**。原来这里 requestBind()，把「下拉刷新」和
            // 「弹出一个 WebView 登录页」绑在一起了：没绑卡的人每次下拉都被打断。
            // 绑定是用户主动动作，入口在设置 → 账户 → 统一身份（见 SettingsMapper）。
            AuthLog.record("CardMgr", "refreshCard -> not bound, skip (bind from settings)")
            return
        }
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true, error = null) }
        fetch()
    }

    fun fetch() {
        val cookie = store.session.cardCookie
        val gen = gate.current()
        val idsCookie = CasSso.readIdsCookie()
        scope.launch {
            try {
                val info = fetchOrRenew(cookie, idsCookie)
                if (!gate.isCurrent(gen)) return@launch
                // 自动上传只在卡信息真的变了时触发一次，否则每次刷新都白传一份
                val before = listOf(
                    store.cardBalance, store.cardNo, store.cardName,
                    store.cardDept, store.cardWaterOpenId,
                )
                withContext(Dispatchers.IO) { adoptInfo(info) }
                if (!gate.isCurrent(gen)) return@launch
                val changed = before != listOf(
                    store.cardBalance, store.cardNo, store.cardName,
                    store.cardDept, store.cardWaterOpenId,
                )
                reload()
                runCatching { KeepAliveScheduler.sync(store.appContext, store) }
            } catch (e: ApiException) {
                if (!gate.isCurrent(gen)) return@launch
                onSsoChanged()
                if (e.auth) {
                    failAuth(e.message)
                } else {
                    _ui.update {
                        it.copy(
                            canRecharge = it.bound && it.cardNo.isNotBlank() && canRecharge(store),
                            busy = false,
                            error = e.message ?: "读取余额失败",
                        )
                    }
                }
            }
        }
    }

    /**
     * 先用当前 `ecard` 会话读余额；若提示会话过期（`auth = true`），仅在 `ids.lit.edu.cn`
     * 仍有有效 `TGC` 时走隐身 WebView 静默换取新 `JSESSIONID`，不触发动态验证码；
     * 无 `TGC` 时退到保存过密码的自动重登，再不行就直接短路返回失效。
     */
    suspend fun fetchOrRenew(cookie: String, idsCookie: String, forceRenew: Boolean = false): CardApi.CardInfo {
        // 换票可能横跨用户点「退出登录」：写盘前必须确认代际没变，否则会把
        // 刚清掉的卡会话与 cardEverBound 重新写回去（退出后澡堂又显示已登录）。
        val gen = gate.current()
        if (!forceRenew && cookie.isNotBlank()) {
            val first = runCatching { withContext(Dispatchers.IO) { CardService.fetch(cookie) } }
            first.getOrNull()?.let {
                if (gate.isCurrent(gen) && it.waterOpenId.isNotBlank()) {
                    withContext(Dispatchers.IO) { store.cardWaterOpenId = it.waterOpenId }
                }
                return it
            }
            val failure = first.exceptionOrNull()
            if ((failure as? ApiException)?.auth != true) {
                throw failure ?: ApiException(false, "读取余额失败")
            }
        }
        return CasSso.withCardRenewLock {
            // 等待锁期间可能刚被保活探针或其他刷新换回了新 cookie，先复用一次避免重复开 WebView
            val latestCookie = withContext(Dispatchers.IO) { store.session.cardCookie }
            if (latestCookie.isNotBlank() && latestCookie != cookie) {
                val retry = runCatching { withContext(Dispatchers.IO) { CardService.fetch(latestCookie) } }
                retry.getOrNull()?.let {
                    if (gate.isCurrent(gen) && it.waterOpenId.isNotBlank()) {
                        withContext(Dispatchers.IO) { store.cardWaterOpenId = it.waterOpenId }
                    }
                    return@withCardRenewLock it
                }
                val retryErr = retry.exceptionOrNull()
                if ((retryErr as? ApiException)?.auth != true) {
                    throw retryErr ?: ApiException(false, "读取余额失败")
                }
            }
            val latestIds = CasSso.readIdsCookie().ifBlank { idsCookie }
            val silentCookie = if (CasSso.hasTgc(latestIds)) {
                CasSso.obtainSessionWeb(
                    context = store.appContext,
                    homeUrl = CardApi.HOME,
                    targetHost = "ecard.lit.edu.cn",
                    fallbackCookieUrl = CardApi.BASE,
                    logTag = "CardWeb",
                )
            } else {
                AuthLog.record("CardMgr", "renew skip: no TGC ids=${AuthLog.cookieKeys(latestIds)}")
                null
            }

            val finalCookie = silentCookie
                ?: CasAutoAuth.tryAutoLoginIfEnabled(store.appContext, store, bypassCooldown = true)
                    .ecardOrThrow(store)
            if (!gate.isCurrent(gen)) throw ApiException(false, "登录状态已变化")
            withContext(Dispatchers.IO) {
                store.session.cardCookie = finalCookie
                store.session.cardEverBound = true
            }
            AuthLog.record("CardMgr", "silent renew ok cookie=${AuthLog.cookieKeys(finalCookie)}")
            val info = withContext(Dispatchers.IO) { CardService.fetch(finalCookie) }
            if (gate.isCurrent(gen) && info.waterOpenId.isNotBlank()) {
                withContext(Dispatchers.IO) { store.cardWaterOpenId = info.waterOpenId }
            }
            info
        }
    }

    /** 把一次卡信息落到磁盘。给 [CampusCoordinator] 的重登测试复用。 */
    fun adoptInfo(info: CardApi.CardInfo) {
        if (info.waterOpenId.isNotBlank() || (info.cardNo.isNotBlank() && info.cardNo != store.cardNo)) {
            store.cardWaterOpenId = info.waterOpenId
        }
        store.importCard(
            SyncCard(
                info.balance,
                info.name,
                info.cardNo,
                info.department,
                info.validUntil,
                System.currentTimeMillis(),
            ),
        )
    }

    /* ---------------- 消费流水 ---------------- */

    /**
     * 按需加载校园卡消费流水（仅在用户上拉/展开详情弹层或切换时间范围时触发）。
     *
     *  - 先从本机缓存秒出已有数据（离线也能看）；
     *  - 非强制刷新且缓存已覆盖目标天数且 3 分钟内拉取过，直接复用缓存；
     *  - 遇到会话失效（`auth = true`）时自动复用 [fetchOrRenew] 静默换取新 `JSESSIONID` 后重试一次。
     */
    fun fetchTrades(days: Int = 30, force: Boolean = false) {
        val targetDays = days.coerceIn(7, 90)
        val gen = gate.current()
        tradesJob?.cancel()
        tradesJob = scope.launch {
            // 先读一次磁盘缓存，让用户立刻看到上次记录
            val cached = if (_ui.value.tradesAt == 0L) {
                withContext(Dispatchers.IO) {
                    Triple(store.readCardTrades(), store.cardTradesAt, store.cardTradesDays)
                }
            } else {
                Triple(_ui.value.trades, _ui.value.tradesAt, _ui.value.tradesDays)
            }
            if (!gate.isCurrent(gen)) return@launch
            if (cached.second > 0L && _ui.value.tradesAt == 0L) {
                _ui.update {
                    it.copy(
                        trades = cached.first,
                        tradesAt = cached.second,
                        tradesDays = cached.third,
                    )
                }
            }
            val now = System.currentTimeMillis()
            val freshEnough = !force &&
                cached.second > 0L &&
                cached.third >= targetDays &&
                (now - cached.second) < TRADES_FRESH_MS
            if (freshEnough) {
                _ui.update { it.copy(tradesBusy = false, tradesError = null) }
                return@launch
            }

            val idsCookie = CasSso.readIdsCookie()
            val canRenew = store.session.cardEverBound &&
                (CasSso.hasTgc(idsCookie) || CasAutoAuth.canAttempt(store, bypassCooldown = true))
            if (!store.session.cardBound && !canRenew) {
                _ui.update {
                    it.copy(
                        tradesBusy = false,
                        tradesError = "请先在设置中登录统一身份账号",
                    )
                }
                return@launch
            }

            _ui.update { it.copy(tradesBusy = true, tradesError = null) }
            val endDate = LocalDate.now()
            val beginDate = endDate.minusDays((targetDays - 1).toLong())
            try {
                val list = fetchTradesOrRenew(beginDate, endDate, idsCookie, gen)
                if (!gate.isCurrent(gen)) return@launch
                val fetchedAt = System.currentTimeMillis()
                withContext(Dispatchers.IO) {
                    store.writeCardTrades(list, targetDays, fetchedAt)
                }
                if (!gate.isCurrent(gen)) return@launch
                _ui.update {
                    it.copy(
                        trades = list,
                        tradesAt = fetchedAt,
                        tradesDays = targetDays,
                        tradesBusy = false,
                        tradesError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (!gate.isCurrent(gen)) return@launch
                onSsoChanged()
                if (e.auth) failAuth(e.message)
                _ui.update {
                    it.copy(
                        tradesBusy = false,
                        tradesError = e.message ?: "读取消费流水失败",
                    )
                }
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                _ui.update {
                    it.copy(
                        tradesBusy = false,
                        tradesError = e.message ?: "读取消费流水失败",
                    )
                }
            }
        }
    }

    private suspend fun fetchTradesOrRenew(
        beginDate: LocalDate,
        endDate: LocalDate,
        idsCookie: String,
        gen: Int,
    ): List<CardTrade> {
        var cookie = withContext(Dispatchers.IO) { store.session.cardCookie }
        var openId = withContext(Dispatchers.IO) { store.cardWaterOpenId }
        if (!CardApi.hasSession(cookie) || openId.isBlank()) {
            val info = fetchOrRenew(cookie, idsCookie, forceRenew = !CardApi.hasSession(cookie))
            if (!gate.isCurrent(gen)) throw ApiException(false, "登录状态已变化")
            withContext(Dispatchers.IO) { adoptInfo(info) }
            reload(keepBusy = _ui.value.busy)
            cookie = withContext(Dispatchers.IO) { store.session.cardCookie }
            openId = info.waterOpenId.ifBlank { withContext(Dispatchers.IO) { store.cardWaterOpenId } }
        }
        val first = runCatching {
            withContext(Dispatchers.IO) { CardTradeService.fetch(cookie, openId, beginDate, endDate) }
        }
        first.getOrNull()?.let { return it }
        val failure = first.exceptionOrNull()
        if ((failure as? ApiException)?.auth != true) {
            throw failure ?: ApiException(false, "读取消费流水失败")
        }
        // 会话过期：静默续签后重试一次
        val info = fetchOrRenew(cookie, idsCookie, forceRenew = true)
        if (!gate.isCurrent(gen)) throw ApiException(false, "登录状态已变化")
        withContext(Dispatchers.IO) { adoptInfo(info) }
        reload(keepBusy = _ui.value.busy)
        val freshCookie = withContext(Dispatchers.IO) { store.session.cardCookie }
        val freshOpenId = info.waterOpenId.ifBlank { withContext(Dispatchers.IO) { store.cardWaterOpenId } }
        return withContext(Dispatchers.IO) {
            CardTradeService.fetch(freshCookie, freshOpenId, beginDate, endDate)
        }
    }

    /* ---------------- 卡片状态 / 挂失 / 解挂 ---------------- */

    /** 拉取校园卡实时账户状态（「正常」/「挂失」）。 */
    fun fetchCardStatus(force: Boolean = false) {
        if (!force && _ui.value.cardStatus.isNotBlank()) return
        if (statusJob?.isCompleted == false) return
        val idsCookie = CasSso.readIdsCookie()
        val canRenew = store.session.cardEverBound &&
            (CasSso.hasTgc(idsCookie) || CasAutoAuth.canAttempt(store, bypassCooldown = true))
        if (!store.session.cardBound && !canRenew) {
            _ui.update { it.copy(statusBusy = false, statusError = "请先在设置中登录统一身份账号") }
            return
        }
        val gen = gate.current()
        _ui.update { it.copy(statusBusy = true, statusError = null) }
        statusJob = scope.launch {
            try {
                val page = withCardSession(idsCookie, gen) { cookie, openId ->
                    CardLossService.fetchStatus(cookie, openId)
                }
                if (!gate.isCurrent(gen)) return@launch
                _ui.update {
                    it.copy(
                        cardStatus = page.statusText,
                        statusBusy = false,
                        statusError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (!gate.isCurrent(gen)) return@launch
                onSsoChanged()
                if (e.auth) failAuth(e.message)
                _ui.update {
                    it.copy(
                        statusBusy = false,
                        statusError = e.message ?: "读取卡状态失败",
                    )
                }
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                _ui.update {
                    it.copy(
                        statusBusy = false,
                        statusError = e.message ?: "读取卡状态失败",
                    )
                }
            }
        }
    }

    fun reportLoss() = submitCardLoss(isLoss = true)

    fun cancelLoss() = submitCardLoss(isLoss = false)

    private fun submitCardLoss(isLoss: Boolean) {
        if (lossJob?.isCompleted == false) return
        val label = if (isLoss) "挂失" else "解挂"
        val idsCookie = CasSso.readIdsCookie()
        val canRenew = store.session.cardEverBound &&
            (CasSso.hasTgc(idsCookie) || CasAutoAuth.canAttempt(store, bypassCooldown = true))
        if (!store.session.cardBound && !canRenew) {
            val msg = "请先在设置中登录统一身份账号"
            _ui.update { it.copy(statusError = msg) }
            events.toast(msg)
            return
        }
        val gen = gate.current()
        _ui.update { it.copy(lossBusy = true, statusError = null) }
        lossJob = scope.launch {
            try {
                val res = withCardSession(idsCookie, gen) { cookie, openId ->
                    if (isLoss) {
                        CardLossService.reportLoss(cookie, openId)
                    } else {
                        CardLossService.cancelLoss(cookie, openId)
                    }
                }
                if (!gate.isCurrent(gen)) return@launch
                val msg = res.message.ifBlank { if (res.ok) "卡片${label}成功" else "卡片${label}失败" }
                _ui.update {
                    it.copy(
                        lossBusy = false,
                        cardStatus = res.statusText.ifBlank { it.cardStatus },
                        statusError = if (res.ok) null else msg,
                    )
                }
                events.toast(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (!gate.isCurrent(gen)) return@launch
                onSsoChanged()
                if (e.auth) failAuth(e.message)
                val msg = e.message ?: "卡片${label}失败"
                _ui.update { it.copy(lossBusy = false, statusError = msg) }
                events.toast(msg)
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                val msg = e.message ?: "卡片${label}失败"
                _ui.update { it.copy(lossBusy = false, statusError = msg) }
                events.toast(msg)
            }
        }
    }

    private suspend fun <T> withCardSession(
        idsCookie: String,
        gen: Int,
        block: (cookie: String, openId: String) -> T,
    ): T {
        var cookie = withContext(Dispatchers.IO) { store.session.cardCookie }
        var openId = withContext(Dispatchers.IO) { store.cardWaterOpenId }
        if (!CardApi.hasSession(cookie) || openId.isBlank()) {
            val info = fetchOrRenew(cookie, idsCookie, forceRenew = !CardApi.hasSession(cookie))
            if (!gate.isCurrent(gen)) throw ApiException(false, "登录状态已变化")
            withContext(Dispatchers.IO) { adoptInfo(info) }
            reload(keepBusy = _ui.value.busy)
            cookie = withContext(Dispatchers.IO) { store.session.cardCookie }
            openId = info.waterOpenId.ifBlank { withContext(Dispatchers.IO) { store.cardWaterOpenId } }
        }
        val first = runCatching { withContext(Dispatchers.IO) { block(cookie, openId) } }
        first.getOrNull()?.let { return it }
        val failure = first.exceptionOrNull()
        if ((failure as? ApiException)?.auth != true) {
            throw failure ?: ApiException(false, "操作失败")
        }
        val info = fetchOrRenew(cookie, idsCookie, forceRenew = true)
        if (!gate.isCurrent(gen)) throw ApiException(false, "登录状态已变化")
        withContext(Dispatchers.IO) { adoptInfo(info) }
        reload(keepBusy = _ui.value.busy)
        val freshCookie = withContext(Dispatchers.IO) { store.session.cardCookie }
        val freshOpenId = info.waterOpenId.ifBlank { withContext(Dispatchers.IO) { store.cardWaterOpenId } }
        return withContext(Dispatchers.IO) { block(freshCookie, freshOpenId) }
    }

    /** 会话确认失效：清 cookie，并把界面切成「未绑定」。 */
    fun failAuth(reasonMessage: String? = null) {
        AuthLog.record("CardMgr", "failAuth ids=${idsKeysInWebView()}")
        store.session.cardCookie = ""
        val fallbackMsg = if (store.preference.ssoAutoBlockedReason.isNotBlank()) {
            CasAutoAuth.blockedMessage(store.preference.ssoAutoBlockedReason)
        } else {
            "登录已失效，请到设置里重新登录"
        }
        _ui.update {
            it.copy(
                bound = false,
                canRecharge = false,
                busy = false,
                error = reasonMessage?.takeIf { m -> m.isNotBlank() } ?: fallbackMsg,
            )
        }
        onSsoChanged()
    }

    /**
     * 整体刷新时顺带发现卡会话失效：只标记这张卡，**不清 cookie** ——
     * 一次刷新失败不等于会话作废，清了会让用户白丢一次绑定。
     */
    fun onRefreshAuthFailed(message: String?) = _ui.update {
        it.copy(
            bound = false,
            canRecharge = false,
            busy = false,
            error = message?.takeIf { m -> m.isNotBlank() } ?: "登录已失效，请到设置里重新登录",
        )
    }

    /* ---------------- 自动重登的结果（由 CampusCoordinator 驱动） ---------------- */

    /*
     * `markOffline()` / `prepareProbe()` 已删除：它们只服务于那两个被删掉的
     * 诊断动作（模拟掉线、清空会话后重登），而那两个动作本身零调用。
     * 现在只有一条路径会碰这里 —— 用户点「立即重试自动登录」，
     * 它不改界面中间态，只在结果回来时贴一次 [applyProbeResult]。
     */

    /** 重登结束：把验卡结果贴到界面上。 */
    fun applyProbeResult(ok: Boolean, error: String?) {
        reload()
        _ui.update { it.copy(bound = ok, canRecharge = ok && canRecharge(store), busy = false, error = error) }
    }

    /* ---------------- 充值 ---------------- */

    /*
     * 重入只靠 [rechargeJob] 挡，**不要再引入「支付请求计数器」**。
     *
     * 曾经这里有 `if (… || _ui.value.payRequest != 0L) return`：下单成功后把
     * `payRequest` 拨到 1，等界面消费它再清零。而那个消费方 `consumePayRequest()`
     * 从来没被任何人调用 —— 于是**同一张卡充完第一次，第二次点充值完全没反应**，
     * 不报错、不崩溃、不给提示，要等重新绑定（cookie 变了）才恢复。
     * `PowerController` 有一模一样的守卫，电费同样中招。
     *
     * 支付地址本来就通过 `AppEvent.OpenPay` 传给外壳，`payUrl` 字段没有任何读者；
     * 那个计数器唯一的作用就是一把谁也不释放的闩。两个字段一起删掉了。
     */
    fun recharge(amount: Int) {
        if (rechargeJob?.isCompleted == false) return
        val amountError = CardRechargeService.validateAmount(amount)
        val error = amountError ?: if (canRecharge(store)) null else INCOMPLETE
        if (error != null) {
            rechargeFailed(error)
            return
        }

        val gen = gate.current()
        val cookie = store.session.cardCookie
        val cardNo = store.cardNo
        val openId = store.cardWaterOpenId
        _ui.update { it.copy(recharging = true, rechargeError = null) }
        rechargeJob = scope.launch {
            try {
                val url = try {
                    withContext(Dispatchers.IO) {
                        CardRechargeService.createAbcOrder(cookie, openId, cardNo, amount)
                    }
                } catch (e: ApiException) {
                    if (!e.auth) throw e
                    if (!gate.isCurrent(gen)) return@launch
                    val info = fetchOrRenew(cookie, CasSso.readIdsCookie(), forceRenew = true)
                    if (!gate.isCurrent(gen)) return@launch
                    withContext(Dispatchers.IO) { adoptInfo(info) }
                    reload(keepBusy = true)
                    onSsoChanged()
                    if (!canRecharge(store)) throw ApiException(false, INCOMPLETE)
                    val renewedCardNo = store.cardNo
                    if (renewedCardNo != cardNo) throw ApiException(false, "校园卡账户已变化，请确认学工号后重试")
                    val renewedCookie = store.session.cardCookie
                    val renewedOpenId = store.cardWaterOpenId
                    withContext(Dispatchers.IO) {
                        CardRechargeService.createAbcOrder(renewedCookie, renewedOpenId, renewedCardNo, amount)
                    }
                }
                if (!gate.isCurrent(gen)) return@launch
                if (!canRecharge(store) || store.cardNo != cardNo) throw ApiException(false, INCOMPLETE)
                _ui.update {
                    it.copy(
                        recharging = false,
                        rechargeError = null,
                    )
                }
                // 下单成功只是拿到支付页地址，钱还没付。真正的落地在支付页里，
                // 外壳收到这条事件才去拉 `CardPayWebActivity`。
                events.emit(AppEvent.OpenPay(url, "card"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                val failure = e as? ApiException
                if (failure?.auth == true) failAuth(failure.message)
                rechargeFailed(failure?.message ?: "校园卡充值下单失败")
            } finally {
                _ui.update { if (it.recharging) it.copy(recharging = false) else it }
            }
        }
    }

    private fun rechargeFailed(message: String) {
        _ui.update {
            it.copy(
                canRecharge = it.bound && it.cardNo.isNotBlank() && canRecharge(store),
                recharging = false,
                rechargeError = message,
            )
        }
        events.toast(message)
    }

    /** 支付页回来：等这轮刷新跑完再拉一次余额（充值到账有延迟）。 */
    fun onPayReturned() {
        if (!store.session.cardBound) return
        val gen = gate.current()
        scope.launch {
            ui.first { !it.busy || !it.bound }
            if (gate.isCurrent(gen) && store.session.cardBound) refresh()
        }
    }
}
