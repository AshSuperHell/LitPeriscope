package com.luolit.app.data.campus

import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.card.CardRechargeService
import com.luolit.app.core.data.card.CardService
import com.luolit.app.core.data.card.CardStatusService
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
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class CardController(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
    private val onSsoChanged: () -> Unit = {},
) {

    private var rechargeJob: Job? = null
    private var tradesJob: Job? = null
    private var statusJob: Job? = null
    private val fetchMutex = Mutex()
    private var inFlightFetch: Deferred<CardApi.CardInfo>? = null
    private var inFlightFetchGen: Int = -1

    private val _ui = MutableStateFlow(read(store))
    val ui: StateFlow<CardUiState> = _ui.asStateFlow()

    companion object {

        private const val INCOMPLETE = "校园卡未登录或信息不完整，请登录或刷新余额后重试"
        private const val TRADES_FRESH_MS = 3 * 60 * 1000L

        fun canRecharge(store: Store): Boolean =
            store.session.cardBound && store.cardNo.isNotBlank() && store.cardWaterOpenId.isNotBlank()

        //瞬时字段（忙碌、错误、支付请求）一律取默认值。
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
        )
    }

    fun reset() {
        resetBusy()
        _ui.value = CardUiState()
    }

    fun resetBusy() {
        rechargeJob?.cancel()
        tradesJob?.cancel()
        statusJob?.cancel()
        inFlightFetch?.cancel()
        inFlightFetch = null
        inFlightFetchGen = -1
        _ui.update { it.copy(busy = false, recharging = false, tradesBusy = false, statusBusy = false) }
    }


    fun requestBind() = _ui.update { it.copy(bindRequest = it.bindRequest + 1) }

    fun consumeBindRequest() = _ui.update { it.copy(bindRequest = 0L) }

    private fun idsKeysInWebView(): String = AuthLog.cookieKeys(CasSso.readIdsCookie())

    fun onCookie(cookie: String?) {
        if (!CardApi.hasSession(cookie)) return
        AuthLog.record("CardMgr", "bound cookie=${AuthLog.cookieKeys(cookie)} ids=${idsKeysInWebView()}")
        val changedSession = cookie != store.session.cardCookie
        if (changedSession) {
            rechargeJob?.cancel()
            tradesJob?.cancel()
            statusJob?.cancel()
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


    fun refresh() {
        val canRenew = store.session.cardEverBound &&
            (CasSso.hasTgc(CasSso.readIdsCookie()) || CasAutoAuth.canAttempt(store, bypassCooldown = true))
        if (!store.session.cardBound && !canRenew) {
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
                //自动上传只在卡信息真的变了时触发一次，否则每次刷新都白传一份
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

    //先用当前 ecard 会话读余额；若提示会话过期（auth = true），仅在 ids.lit.edu.cn 仍有有效 TGC 时走隐身 WebView 静默换取新 JSESSIONID，不触发动态验证码； 无 TGC 时退到保存过密码的自动重登，再不行就直接短路返回失效。
    suspend fun fetchOrRenew(cookie: String, idsCookie: String, forceRenew: Boolean = false): CardApi.CardInfo {
        val gen = gate.current()
        if (!forceRenew) {
            val shared = fetchMutex.withLock {
                val existing = inFlightFetch
                if (existing != null && existing.isActive && inFlightFetchGen == gen) {
                    existing
                } else {
                    val created = scope.async {
                        fetchOrRenewImpl(cookie, idsCookie, forceRenew = false, gen = gen)
                    }
                    inFlightFetch = created
                    inFlightFetchGen = gen
                    created.invokeOnCompletion {
                        scope.launch {
                            fetchMutex.withLock {
                                if (inFlightFetch === created) {
                                    inFlightFetch = null
                                    inFlightFetchGen = -1
                                }
                            }
                        }
                    }
                    created
                }
            }
            return shared.await()
        }
        return fetchOrRenewImpl(cookie, idsCookie, forceRenew = true, gen = gen)
    }

    private suspend fun fetchOrRenewImpl(
        cookie: String,
        idsCookie: String,
        forceRenew: Boolean,
        gen: Int,
    ): CardApi.CardInfo {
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


    //按需加载校园卡消费流水（仅在用户上拉/展开详情弹层或切换时间范围时触发）。
    fun fetchTrades(days: Int = 7, force: Boolean = false) {
        val targetDays = days.coerceIn(7, 90)
        val gen = gate.current()
        tradesJob?.cancel()
        tradesJob = scope.launch {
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
                if (list.isEmpty()) {
                    _ui.update { it.copy(tradesBusy = false, tradesError = "本次未返回消费流水") }
                    return@launch
                }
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
                    CardStatusService.fetchStatus(cookie, openId)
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

    fun onRefreshAuthFailed(message: String?) = _ui.update {
        it.copy(
            bound = false,
            canRecharge = false,
            busy = false,
            error = message?.takeIf { m -> m.isNotBlank() } ?: "登录已失效，请到设置里重新登录",
        )
    }



    fun applyProbeResult(ok: Boolean, error: String?) {
        reload()
        _ui.update { it.copy(bound = ok, canRecharge = ok && canRecharge(store), busy = false, error = error) }
    }


    //重入只靠 rechargeJob 挡，不要再引入「支付请求计数器」。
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

    fun onPayReturned() {
        if (!store.session.cardBound) return
        val gen = gate.current()
        scope.launch {
            ui.first { !it.busy || !it.bound }
            if (gate.isCurrent(gen) && store.session.cardBound) refresh()
        }
    }
}
