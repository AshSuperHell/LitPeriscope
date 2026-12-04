package com.luolit.app.ui

import android.webkit.CookieManager
import com.luolit.app.core.data.campus.PowerForecast
import com.luolit.app.core.data.campus.ZhydService
import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.card.CardRechargeService
import com.luolit.app.core.data.card.CardService
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.core.data.sync.SyncCard
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.CasSso
import com.luolit.app.data.Store
import com.luolit.app.data.ZhydWebSession
import com.luolit.app.login.WebSession
import com.luolit.app.notify.KeepAliveScheduler
import com.luolit.app.notify.PowerAlertChecker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 统一身份域下的校园卡与寝室电费状态管理器。
 */
internal class CampusCardController(
    private val store: Store,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<UiState>,
    private val sessionGen: () -> Int,
    private val onUploadIfConfigured: () -> Unit,
) {
    private var rechargeJob: Job? = null
    private var powerFetchJob: Job? = null
    private var powerRechargeJob: Job? = null
    private var ssoTestJob: Job? = null

    fun loadCard(): CardUi = readCard(store)

    fun loadCard(previous: CardUi): CardUi = loadCard().copy(
        bindRequest = previous.bindRequest,
        recharging = previous.recharging,
        rechargeError = previous.rechargeError,
        payRequest = previous.payRequest,
        payUrl = previous.payUrl,
    )

    fun loadPower(previous: PowerUi): PowerUi {
        val power = readPower(store)
        return power.copy(
            busy = previous.busy,
            recharging = previous.recharging,
            rechargeError = previous.rechargeError,
            payRequest = if (power.canRecharge) previous.payRequest else 0L,
            payUrl = if (power.canRecharge) previous.payUrl else "",
        )
    }

    companion object {
        private const val INCOMPLETE_CARD = "校园卡未登录或信息不完整，请登录或刷新余额后重试"
        private const val INCOMPLETE_POWER = "电费登录或房间信息不完整，请刷新电费后重试"

        private fun canRecharge(store: Store): Boolean =
            store.session.cardBound && store.cardNo.isNotBlank() && store.cardWaterOpenId.isNotBlank()

        private fun canRechargePower(store: Store, devices: List<ZhydService.PowerDevice>): Boolean =
            store.session.zhydCookie.isNotBlank() && store.powerRoom.isNotBlank() && devices.any { it.roomId.isNotBlank() }

        fun readCard(store: Store): CardUi = CardUi(
            bound = store.session.cardBound,
            balance = store.cardBalance,
            name = store.cardName,
            cardNo = store.cardNo,
            department = store.cardDept,
            validUntil = store.cardValid,
            at = store.cardAt,
            canRecharge = canRecharge(store),
        )

        fun readSsoAuto(store: Store): EduAutoUi = EduAutoUi(
            enabled = store.session.secrets.has(SecretStore.Scope.Sso),
            autoLogin = store.preference.ssoAutoLoginOn,
            blockedReason = store.preference.ssoAutoBlockedReason,
        )

        fun readPower(store: Store): PowerUi {
            val devices = store.readPowerDevices()
            val daily = store.readPowerDaily()
            val history = store.readPowerHistory()
            val est = PowerForecast.estimateBest(daily, history, store.powerKwh.toDoubleOrNull())
            return PowerUi(
                building = store.powerBuilding,
                room = store.powerRoom,
                kwh = store.powerKwh,
                money = store.powerMoney,
                subsidy = store.powerSubsidy,
                subsidyMoney = store.powerSubsidyMoney,
                at = store.powerAt,
                dailyKwh = est.dailyKwh,
                daysLeft = est.daysLeft,
                depleteDate = est.depleteDate,
                forecastText = est.summary,
                sampleCount = est.sampleCount,
                recentUsage = daily.take(30),
                devices = devices,
                canRecharge = canRechargePower(store, devices),
            )
        }
    }

    fun requestBind() = state.update {
        it.copy(card = it.card.copy(bindRequest = it.card.bindRequest + 1))
    }

    fun consumeBindRequest() = state.update {
        it.copy(card = it.card.copy(bindRequest = 0L))
    }

    private fun idsKeysInWebView(): String = AuthLog.cookieKeys(CasSso.readIdsCookie())

    private fun currentSsoAuto(
        testBusy: Boolean = state.value.ssoAuto.testBusy,
        testOk: Boolean? = state.value.ssoAuto.testOk,
        testMessage: String? = state.value.ssoAuto.testMessage,
    ): EduAutoUi = readSsoAuto(store).copy(
        testBusy = testBusy,
        testOk = testOk,
        testMessage = testMessage,
    )

    fun onCardCookie(cookie: String?) {
        if (!CardApi.hasSession(cookie)) return
        AuthLog.record("CardMgr", "bound cookie=${AuthLog.cookieKeys(cookie)} ids=${idsKeysInWebView()}")
        val changedSession = cookie != store.session.cardCookie
        if (changedSession) {
            rechargeJob?.cancel()
            store.cardWaterOpenId = ""
        }
        store.session.cardCookie = cookie!!
        store.session.cardEverBound = true
        store.preference.ssoAutoBlockedReason = ""
        store.preference.ssoAutoLastFailAt = 0L
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        state.update {
            it.copy(
                card = it.card.copy(
                    bound = true,
                    canRecharge = it.card.cardNo.isNotBlank() && canRecharge(store),
                    busy = true,
                    error = null,
                    rechargeError = if (changedSession) null else it.card.rechargeError,
                    payRequest = if (changedSession) 0L else it.card.payRequest,
                    payUrl = if (changedSession) "" else it.card.payUrl,
                ),
                ssoAuto = currentSsoAuto(),
            )
        }
        fetchCard()
        fetchPower()
    }

    fun refreshCard() {
        if (!store.session.cardBound) {
            AuthLog.record("CardMgr", "refreshCard -> not bound, opening login")
            requestBind()
            return
        }
        if (state.value.card.busy) return
        state.update { it.copy(card = it.card.copy(busy = true, error = null)) }
        fetchCard()
    }

    fun rechargeCard(amount: Int) {
        if (rechargeJob?.isCompleted == false || state.value.card.payRequest != 0L) return
        val amountError = CardRechargeService.validateAmount(amount)
        val error = amountError ?: if (canRecharge(store)) null else INCOMPLETE_CARD
        if (error != null) {
            rechargeFailed(error)
            return
        }

        val gen = sessionGen()
        val cookie = store.session.cardCookie
        val cardNo = store.cardNo
        val openId = store.cardWaterOpenId
        state.update { it.copy(card = it.card.copy(recharging = true, rechargeError = null)) }
        rechargeJob = scope.launch {
            try {
                val url = try {
                    withContext(Dispatchers.IO) { CardRechargeService.createAbcOrder(cookie, openId, cardNo, amount) }
                } catch (e: ApiException) {
                    if (!e.auth) throw e
                    if (gen != sessionGen()) return@launch
                    val info = fetchOrRenewCard(cookie, CasSso.readIdsCookie(), forceRenew = true)
                    if (gen != sessionGen()) return@launch
                    cacheCardInfo(info)
                    state.update { it.copy(card = loadCard(it.card).copy(busy = it.card.busy), ssoAuto = currentSsoAuto()) }
                    if (!canRecharge(store)) throw ApiException(false, INCOMPLETE_CARD)
                    val renewedCardNo = store.cardNo
                    if (renewedCardNo != cardNo) throw ApiException(false, "校园卡账户已变化，请确认学工号后重试")
                    val renewedCookie = store.session.cardCookie
                    val renewedOpenId = store.cardWaterOpenId
                    withContext(Dispatchers.IO) {
                        CardRechargeService.createAbcOrder(renewedCookie, renewedOpenId, renewedCardNo, amount)
                    }
                }
                if (gen != sessionGen()) return@launch
                if (!canRecharge(store) || store.cardNo != cardNo) throw ApiException(false, INCOMPLETE_CARD)
                state.update {
                    it.copy(card = it.card.copy(
                        recharging = false,
                        rechargeError = null,
                        payUrl = url,
                        payRequest = it.card.payRequest + 1,
                    ))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != sessionGen()) return@launch
                val failure = e as? ApiException
                if (failure?.auth == true) failAuth(failure.message)
                rechargeFailed(failure?.message ?: "校园卡充值下单失败")
            } finally {
                state.update {
                    if (it.card.recharging) it.copy(card = it.card.copy(recharging = false)) else it
                }
            }
        }
    }

    private fun rechargeFailed(message: String) = state.update {
        it.copy(
            card = it.card.copy(
                canRecharge = it.card.bound && it.card.cardNo.isNotBlank() && canRecharge(store),
                recharging = false,
                rechargeError = message,
            ),
            toast = message,
        )
    }

    fun consumePayRequest() = state.update {
        it.copy(card = it.card.copy(payRequest = 0L, payUrl = ""))
    }

    fun onCardPayReturned() {
        if (!store.session.cardBound) return
        val gen = sessionGen()
        scope.launch {
            state.first { !it.card.busy || !it.card.bound }
            if (gen == sessionGen() && store.session.cardBound) refreshCard()
        }
    }

    private fun cacheCardInfo(info: CardApi.CardInfo) {
        if (info.waterOpenId.isNotBlank() || (info.cardNo.isNotBlank() && info.cardNo != store.cardNo)) {
            store.cardWaterOpenId = info.waterOpenId
        }
        store.importCard(SyncCard(info.balance, info.name, info.cardNo, info.department, info.validUntil, System.currentTimeMillis()))
    }

    fun failAuth(reasonMessage: String? = null) {
        AuthLog.record("CardMgr", "failAuth ids=${idsKeysInWebView()}")
        store.session.cardCookie = ""
        val fallbackMsg = if (store.preference.ssoAutoBlockedReason.isNotBlank()) {
            CasAutoAuth.blockedMessage(store.preference.ssoAutoBlockedReason)
        } else {
            "登录已失效，请到设置里重新登录"
        }
        state.update {
            it.copy(
                card = it.card.copy(
                    bound = false,
                    canRecharge = false,
                    payRequest = 0L,
                    payUrl = "",
                    busy = false,
                    error = reasonMessage?.takeIf { m -> m.isNotBlank() } ?: fallbackMsg,
                ),
                ssoAuto = currentSsoAuto(),
            )
        }
    }

    fun fetchCard() {
        val cookie = store.session.cardCookie
        val gen = sessionGen()
        val idsCookie = CasSso.readIdsCookie()
        scope.launch {
            try {
                val info = fetchOrRenewCard(cookie, idsCookie)
                if (gen != sessionGen()) return@launch
                withContext(Dispatchers.IO) { cacheCardInfo(info) }
                if (gen != sessionGen()) return@launch
                state.update {
                    it.copy(
                        card = loadCard(it.card),
                        ssoAuto = currentSsoAuto(),
                    )
                }
                runCatching { KeepAliveScheduler.sync(store.appContext, store) }
                onUploadIfConfigured()
            } catch (e: ApiException) {
                if (gen != sessionGen()) return@launch
                state.update { it.copy(ssoAuto = currentSsoAuto()) }
                if (e.auth) {
                    failAuth(e.message)
                } else {
                    state.update {
                        it.copy(card = it.card.copy(
                            canRecharge = it.card.bound && it.card.cardNo.isNotBlank() && canRecharge(store),
                            busy = false,
                            error = e.message ?: "读取余额失败",
                        ))
                    }
                }
            }
        }
    }

    /**
     * 先用当前 `ecard` 会话读余额；若提示会话过期（`auth = true`），仅在 `ids.lit.edu.cn`
     * 仍有有效 `TGC` 时走隐身 WebView 静默换取新 `JSESSIONID`，不触发动态验证码；无 `TGC` 时直接短路返回失效。
     */
    suspend fun fetchOrRenewCard(cookie: String, idsCookie: String, forceRenew: Boolean = false): CardApi.CardInfo {
        if (!forceRenew && cookie.isNotBlank()) {
            val first = runCatching { withContext(Dispatchers.IO) { CardService.fetch(cookie) } }
            first.getOrNull()?.let {
                if (it.waterOpenId.isNotBlank()) {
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
                    if (it.waterOpenId.isNotBlank()) {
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

            val finalCookie = silentCookie ?: when (
                val autoRes = CasAutoAuth.tryAutoLoginIfEnabled(store.appContext, store, bypassCooldown = true)
            ) {
                is CasAutoAuth.Result.Success -> autoRes.ecardCookie
                is CasAutoAuth.Result.DynamicCodeRequired -> throw ApiException(true, autoRes.message)
                is CasAutoAuth.Result.BadCredentials -> throw ApiException(true, autoRes.message)
                is CasAutoAuth.Result.Failed -> throw ApiException(true, autoRes.message)
                is CasAutoAuth.Result.Skipped -> {
                    val blocked = store.preference.ssoAutoBlockedReason
                    val msg = if (blocked.isNotBlank()) CasAutoAuth.blockedMessage(blocked) else "校园卡登录已失效，请重新绑定"
                    throw ApiException(true, msg)
                }
            }
            withContext(Dispatchers.IO) {
                store.session.cardCookie = finalCookie
                store.session.cardEverBound = true
            }
            AuthLog.record("CardMgr", "silent renew ok cookie=${AuthLog.cookieKeys(finalCookie)}")
            val info = withContext(Dispatchers.IO) { CardService.fetch(finalCookie) }
            if (info.waterOpenId.isNotBlank()) {
                withContext(Dispatchers.IO) { store.cardWaterOpenId = info.waterOpenId }
            }
            info
        }
    }

    private suspend fun <T> fetchOrRenewPower(cookie: String, fetch: (String) -> T): Pair<String, T> {
        if (cookie.isNotBlank()) {
            try {
                return cookie to withContext(Dispatchers.IO) { fetch(cookie) }
            } catch (e: ApiException) {
                if (!e.auth) throw e
            }
        }
        return CasSso.withPowerRenewLock {
            val latestCookie = store.session.zhydCookie
            if (latestCookie.isNotBlank() && latestCookie != cookie) {
                try {
                    return@withPowerRenewLock latestCookie to withContext(Dispatchers.IO) { fetch(latestCookie) }
                } catch (e: ApiException) {
                    if (!e.auth) throw e
                }
            }
            var session = ZhydWebSession.obtain(store.appContext)
            if (session == null) {
                when (val result = CasAutoAuth.tryAutoLoginIfEnabled(store.appContext, store, bypassCooldown = true)) {
                    is CasAutoAuth.Result.Success -> session = ZhydWebSession.obtain(store.appContext)
                    is CasAutoAuth.Result.DynamicCodeRequired -> throw ApiException(true, result.message)
                    is CasAutoAuth.Result.BadCredentials -> throw ApiException(true, result.message)
                    is CasAutoAuth.Result.Failed -> throw ApiException(true, result.message)
                    is CasAutoAuth.Result.Skipped -> Unit
                }
            }
            val renewed = session?.takeIf { it.isNotBlank() } ?: throw ApiException(
                true,
                store.preference.ssoAutoBlockedReason.takeIf { it.isNotBlank() }?.let { CasAutoAuth.blockedMessage(it) }
                    ?: "统一身份认证需重新登录",
            )
            // 旧会话已被拒绝，只有服务端校验成功后才能恢复充值。
            try {
                renewed to withContext(Dispatchers.IO) { fetch(renewed) }
            } catch (e: ApiException) {
                throw ApiException(true, e.message ?: "无法验证电费登录状态")
            }
        }
    }

    private suspend fun refreshPowerDevices(cookie: String, gen: Int): List<ZhydService.PowerDevice> {
        val result = withContext(Dispatchers.IO) { runCatching { ZhydService.fetchRechargeDevices(cookie) } }
        if (gen != sessionGen()) return emptyList()
        if (store.session.zhydCookie != cookie) return store.readPowerDevices()
        val failure = result.exceptionOrNull()
        if (failure != null) {
            val auth = (failure as? ApiException)?.auth == true
            AuthLog.record("PowerMgr", "recharge devices failed auth=$auth")
            if (!auth) return store.readPowerDevices()
            store.session.zhydCookie = ""
        }
        val devices = result.getOrDefault(emptyList())
        store.writePowerDevices(devices)
        return devices
    }

    private fun cachePowerInfo(cookie: String, info: ZhydService.PowerInfo, at: Long) {
        if (store.session.zhydCookie != cookie || store.powerRoom != info.room) store.writePowerDevices(emptyList())
        store.session.zhydCookie = cookie
        store.powerBuilding = info.building
        store.powerRoom = info.room
        store.powerKwh = info.kwh
        store.powerMoney = info.money
        store.powerSubsidy = info.subsidy
        store.powerSubsidyMoney = info.subsidyMoney
        store.powerAt = at
    }

    fun fetchPower() {
        val power = state.value.power
        if (power.busy || powerFetchJob?.isActive == true || powerRechargeJob?.isActive == true || power.payRequest != 0L) return
        val gen = sessionGen()
        val saved = store.session.zhydCookie
        val idsCookie = CasSso.readIdsCookie()
        val hasTgc = CasSso.hasTgc(idsCookie)
        val webPowerCookie = runCatching {
            CookieManager.getInstance().getCookie("http://${ZhydService.HOST}/zhyd/")
        }.getOrNull().orEmpty()
        val initialCookie = when {
            saved.isNotBlank() -> saved
            hasTgc && webPowerCookie.contains("JSESSIONID") -> webPowerCookie
            else -> ""
        }
        if (initialCookie.isBlank() && !hasTgc && !CasAutoAuth.canAttempt(store)) {
            AuthLog.record("PowerMgr", "fetchPower skip: no session and no TGC ids=${AuthLog.cookieKeys(idsCookie)}")
            val blocked = store.preference.ssoAutoBlockedReason
            state.update {
                it.copy(
                    power = it.power.copy(
                        busy = false,
                        canRecharge = false,
                        payRequest = 0L,
                        payUrl = "",
                        error = if (blocked.isNotBlank()) CasAutoAuth.blockedMessage(blocked) else "统一身份未登录，请重新绑定校园卡",
                    ),
                )
            }
            return
        }
        AuthLog.record(
            "PowerMgr",
            "fetchPower start saved=${AuthLog.cookieKeys(saved)} web=${AuthLog.cookieKeys(webPowerCookie)} ids=${AuthLog.cookieKeys(idsCookie)}",
        )
        state.update { it.copy(power = it.power.copy(busy = true, error = null)) }
        powerFetchJob = scope.launch {
            try {
                val (cookie, data) = fetchOrRenewPower(initialCookie, ZhydService::fetch)
                if (gen != sessionGen()) return@launch
                val at = System.currentTimeMillis()
                val (cachedDaily, needDaily) = withContext(Dispatchers.IO) {
                    val cached = store.readPowerDaily()
                    val need = PowerForecast.shouldFetchDaily(
                        cached = cached,
                        cachedRoom = store.powerDailyRoom,
                        cachedAt = store.powerDailyAt,
                        currentRoom = data.room,
                        nowAt = at,
                    )
                    cached to need
                }
                val fetchedDaily = if (needDaily) {
                    withContext(Dispatchers.IO) {
                        runCatching { ZhydService.fetchDailyHistory(cookie) }.getOrDefault(emptyList())
                    }
                } else {
                    emptyList()
                }
                if (gen != sessionGen()) return@launch
                cachePowerInfo(cookie, data, at)
                val (dailyList, est) = withContext(Dispatchers.IO) {
                    val daily = if (fetchedDaily.isNotEmpty()) {
                        store.writePowerDaily(fetchedDaily, room = data.room, at = at)
                        fetchedDaily
                    } else {
                        cachedDaily
                    }
                    val history = store.recordPowerSample(data, at)
                    PowerAlertChecker.evaluateAndNotify(store.appContext, store, data.kwh, data.room, at)
                    daily to PowerForecast.estimateBest(daily, history, data.kwh.trim().toDoubleOrNull(), nowAt = at)
                }
                if (gen != sessionGen()) return@launch
                val cachedDevices = store.readPowerDevices()
                state.update {
                    it.copy(
                        power = it.power.copy(
                            building = data.building,
                            room = data.room,
                            kwh = data.kwh,
                            money = data.money,
                            subsidy = data.subsidy,
                            subsidyMoney = data.subsidyMoney,
                            at = at,
                            busy = false,
                            error = null,
                            dailyKwh = est.dailyKwh,
                            daysLeft = est.daysLeft,
                            depleteDate = est.depleteDate,
                            forecastText = est.summary,
                            sampleCount = est.sampleCount,
                            recentUsage = dailyList.take(30),
                            devices = cachedDevices,
                            canRecharge = canRechargePower(store, cachedDevices),
                        ),
                    )
                }
                AuthLog.record("PowerMgr", "fetchPower ok")
                runCatching { KeepAliveScheduler.sync(store.appContext, store) }
                val devices = refreshPowerDevices(cookie, gen)
                if (gen != sessionGen()) return@launch
                state.update {
                    it.copy(power = it.power.copy(devices = devices, canRecharge = canRechargePower(store, devices)))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != sessionGen()) return@launch
                val auth = (e as? ApiException)?.auth == true
                AuthLog.record("PowerMgr", "fetchPower failed auth=$auth msg=${e.message}")
                if (auth) store.session.zhydCookie = ""
                state.update {
                    it.copy(
                        power = it.power.copy(
                            busy = false,
                            canRecharge = !auth && canRechargePower(store, it.power.devices),
                            payRequest = 0L,
                            payUrl = "",
                            error = if (auth) "统一身份未登录，请重新绑定校园卡" else (e.message ?: "读取电费失败"),
                        ),
                    )
                }
            }
        }
    }

    fun rechargePower(amountRaw: String, roomId: String = "") {
        val power = state.value.power
        if (powerRechargeJob?.isActive == true || power.payRequest != 0L) return
        val target = power.devices.firstOrNull { it.roomId.isNotBlank() && (roomId.isEmpty() || it.roomId == roomId) }
        val error = ZhydService.validateRechargeAmount(amountRaw) ?: when {
            !power.canRecharge || !canRechargePower(store, power.devices) -> INCOMPLETE_POWER
            target == null -> "未找到可充值的房间，请刷新电费后重试"
            else -> null
        }
        if (error != null || target == null) {
            powerRechargeFailed(error ?: INCOMPLETE_POWER)
            return
        }

        val gen = sessionGen()
        val amount = ZhydService.normalizeRechargeAmount(amountRaw)
        state.update { it.copy(power = it.power.copy(recharging = true, rechargeError = null)) }
        powerRechargeJob = scope.launch {
            try {
                powerFetchJob?.join()
                if (gen != sessionGen()) return@launch
                val cookie = store.session.zhydCookie
                val room = store.powerRoom
                if (cookie.isBlank() || room.isBlank()) throw ApiException(false, INCOMPLETE_POWER)
                val (session, verified) = fetchOrRenewPower(cookie) {
                    ZhydService.fetch(it) to ZhydService.fetchRechargeDevices(it)
                }
                if (gen != sessionGen()) return@launch
                val (info, devices) = verified
                store.session.zhydCookie = session
                if (info.room != room) {
                    store.writePowerDevices(emptyList())
                    throw ApiException(false, "绑定房间已变化，请刷新电费后重试")
                }
                store.writePowerDevices(devices)
                state.update {
                    it.copy(power = it.power.copy(devices = devices, canRecharge = canRechargePower(store, devices)))
                }
                val device = devices.firstOrNull { it.roomId == target.roomId }
                    ?: throw ApiException(false, "未找到可充值的房间，请刷新电费后重试")

                val cookieManager = CookieManager.getInstance()
                val origin = "${ZhydService.BASE}/"
                session.split(';').map { it.trim() }.filter { '=' in it }
                    .distinctBy { it.substringBefore('=') }
                    .forEach { cookiePair ->
                        cookieManager.setCookie(origin, "$cookiePair; Path=/")
                        // Servlet 会话通常作用于 /zhyd，覆盖该路径上的旧 JSESSIONID。
                        if (cookiePair.startsWith("JSESSIONID=")) {
                            cookieManager.setCookie(origin, "$cookiePair; Path=/zhyd")
                        }
                    }
                withContext(Dispatchers.IO) { cookieManager.flush() }
                if (gen != sessionGen()) return@launch
                val url = ZhydService.buildPayUrl(amount, device.roomId, device.xtbz)
                state.update {
                    it.copy(power = it.power.copy(
                        recharging = false,
                        rechargeError = null,
                        payUrl = url,
                        payRequest = it.power.payRequest + 1,
                    ))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != sessionGen()) return@launch
                val failure = e as? ApiException
                if (failure?.auth == true) store.session.zhydCookie = ""
                AuthLog.record("PowerMgr", "recharge failed auth=${failure?.auth == true}")
                powerRechargeFailed(failure?.message ?: "无法打开电费充值，请稍后重试")
            }
        }
    }

    private fun powerRechargeFailed(message: String) = state.update {
        val devices = store.readPowerDevices()
        val allowed = canRechargePower(store, devices)
        it.copy(
            power = it.power.copy(
                devices = devices,
                canRecharge = allowed,
                recharging = false,
                rechargeError = message,
                payRequest = 0L,
                payUrl = "",
            ),
            toast = if (allowed) it.toast else message,
        )
    }

    fun consumePowerPayRequest() = state.update {
        it.copy(power = it.power.copy(payRequest = 0L, payUrl = ""))
    }

    fun onPowerPayReturned() {
        val gen = sessionGen()
        scope.launch {
            powerFetchJob?.join()
            if (gen == sessionGen() && store.powerRoom.isNotBlank()) fetchPower()
        }
    }

    fun saveSsoCredentials(account: String, password: String) {
        val user = account.trim()
        if (user.isEmpty() || password.isEmpty()) {
            state.update { it.copy(ssoAuto = it.ssoAuto.copy(error = "学号和密码都要填")) }
            return
        }
        val gen = sessionGen()
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                store.session.secrets.remember(SecretStore.Scope.Sso, user, password)
            }
            if (gen != sessionGen()) return@launch
            if (saved) {
                withContext(Dispatchers.IO) {
                    store.preference.ssoAutoBlockedReason = ""
                    store.preference.ssoAutoLastFailAt = 0L
                }
            }
            state.update {
                if (saved) {
                    it.copy(
                        ssoAuto = currentSsoAuto(),
                        toast = "统一身份账号密码已加密存本机（不上传）",
                    )
                } else {
                    it.copy(ssoAuto = it.ssoAuto.copy(error = "这台机器存不了本地加密凭证"))
                }
            }
        }
    }

    fun setSsoAutoLogin(on: Boolean) {
        if (on && !store.session.secrets.has(SecretStore.Scope.Sso)) {
            state.update {
                it.copy(
                    ssoAuto = currentSsoAuto().copy(error = "请先在下方保存统一身份账号密码"),
                    toast = "请先保存统一身份账号密码",
                )
            }
            return
        }
        store.preference.ssoAutoLoginOn = on
        if (on) {
            store.preference.ssoAutoBlockedReason = ""
            store.preference.ssoAutoLastFailAt = 0L
        }
        state.update {
            it.copy(
                ssoAuto = currentSsoAuto(),
                toast = if (on) "已开启统一身份掉线自动重登（遇动态码停手）" else "已关闭统一身份掉线自动重登",
            )
        }
    }

    /** 仅清掉当前登录态（TGC 与子站 JSESSIONID），保留统一身份账号密码与自动重登配置，方便反复测试掉线恢复。 */
    fun simulateSsoOffline() {
        AuthLog.record("CasTest", "simulate offline (clear cookies, keep Sso creds)")
        rechargeJob?.cancel()
        powerFetchJob?.cancel()
        powerRechargeJob?.cancel()
        ssoTestJob?.cancel()
        store.session.cardCookie = ""
        store.session.zhydCookie = ""
        store.preference.ssoAutoBlockedReason = ""
        store.preference.ssoAutoLastFailAt = 0L
        WebSession.clear()
        state.update {
            it.copy(
                card = it.card.copy(
                    bound = false, canRecharge = false, recharging = false, rechargeError = null,
                    payRequest = 0L, payUrl = "", busy = false, error = "已模拟掉线（保留自动重登凭证）",
                ),
                power = it.power.copy(
                    busy = false, error = "已模拟掉线", canRecharge = false, recharging = false,
                    rechargeError = null, payRequest = 0L, payUrl = "",
                ),
                ssoAuto = currentSsoAuto(
                    testBusy = false,
                    testOk = null,
                    testMessage = "已清空 TGC 与子站会话（账号密码已保留），可下拉刷新或直接点「模拟掉线并测试重登」",
                ),
                toast = "已模拟掉线（保留账号密码）",
            )
        }
    }

    /** 清空现有会话后立即执行一次完整自动过滑块重登并校验校园卡与电费接口。 */
    fun testSsoAutoLogin() {
        if (state.value.ssoAuto.testBusy) return
        if (!store.session.secrets.has(SecretStore.Scope.Sso)) {
            state.update {
                it.copy(
                    ssoAuto = currentSsoAuto(
                        testBusy = false,
                        testOk = false,
                        testMessage = "请先在上方保存统一身份账号密码",
                    ).copy(error = "请先在上方保存统一身份账号密码"),
                    toast = "请先保存统一身份账号密码",
                )
            }
            return
        }
        val gen = sessionGen()
        val t0 = System.currentTimeMillis()
        AuthLog.record("CasTest", "start clear-and-relogin")
        rechargeJob?.cancel()
        powerFetchJob?.cancel()
        powerRechargeJob?.cancel()
        store.session.cardCookie = ""
        store.session.zhydCookie = ""
        store.preference.ssoAutoBlockedReason = ""
        store.preference.ssoAutoLastFailAt = 0L
        WebSession.clear()
        state.update {
            it.copy(
                card = it.card.copy(
                    bound = false, canRecharge = false, recharging = false, rechargeError = null,
                    payRequest = 0L, payUrl = "", busy = true, error = null,
                ),
                power = it.power.copy(
                    busy = true, error = null, canRecharge = false, recharging = false,
                    rechargeError = null, payRequest = 0L, payUrl = "",
                ),
                ssoAuto = currentSsoAuto(
                    testBusy = true,
                    testOk = null,
                    testMessage = "已清空当前会话，正在自动过滑块重登…",
                ).copy(error = null),
            )
        }
        ssoTestJob = scope.launch {
            val res = CasAutoAuth.tryAutoLoginIfEnabled(
                context = store.appContext,
                store = store,
                timeoutMs = 18_000L,
                bypassCooldown = true,
                force = true,
            )
            if (gen != sessionGen()) return@launch
            when (res) {
                is CasAutoAuth.Result.Success -> {
                    val cardRes = withContext(Dispatchers.IO) { runCatching { CardService.fetch(res.ecardCookie) } }
                    val cardInfo = cardRes.getOrNull()
                    if (cardInfo != null) {
                        withContext(Dispatchers.IO) {
                            store.session.cardCookie = res.ecardCookie
                            store.session.cardEverBound = true
                            cacheCardInfo(cardInfo)
                        }
                    }
                    val zhydCookie = ZhydWebSession.obtain(store.appContext)
                    val powerInfo = if (!zhydCookie.isNullOrBlank()) {
                        withContext(Dispatchers.IO) { runCatching { ZhydService.fetch(zhydCookie) }.getOrNull() }
                    } else {
                        null
                    }
                    if (gen != sessionGen()) return@launch
                    if (powerInfo != null && !zhydCookie.isNullOrBlank()) {
                        val at = System.currentTimeMillis()
                        cachePowerInfo(zhydCookie, powerInfo, at)
                        withContext(Dispatchers.IO) {
                            store.recordPowerSample(powerInfo, at)
                        }
                        refreshPowerDevices(zhydCookie, gen)
                    }
                    if (gen != sessionGen()) return@launch
                    val ms = System.currentTimeMillis() - t0
                    val ok = cardInfo != null
                    val cardSummary = if (cardInfo != null) "校园卡 ¥${cardInfo.balance}" else "校园卡验证失败"
                    val powerSummary = if (powerInfo != null) "电费 ${powerInfo.kwh}度" else "电费未拉取"
                    val msg = "${if (ok) "重登成功" else "拿到会话但验卡失败"}（${"%.1f".format(ms / 1000.0)}s）：$cardSummary · $powerSummary"
                    AuthLog.record("CasTest", "done ok=$ok ms=$ms card=${cardInfo != null} zhyd=${powerInfo != null}")
                    if (ok) runCatching { KeepAliveScheduler.sync(store.appContext, store) }
                    state.update {
                        it.copy(
                            card = readCard(store).copy(
                                bound = ok,
                                canRecharge = ok && canRecharge(store),
                                busy = false,
                                error = cardRes.exceptionOrNull()?.message,
                            ),
                            power = readPower(store).copy(
                                busy = false,
                                error = if (powerInfo == null) "电费拉取失败" else null,
                            ),
                            ssoAuto = currentSsoAuto(
                                testBusy = false,
                                testOk = ok,
                                testMessage = msg,
                            ),
                            toast = if (ok) "自动重登测试成功" else "重登后验卡失败",
                        )
                    }
                }
                else -> {
                    val ms = System.currentTimeMillis() - t0
                    val err = when (res) {
                        is CasAutoAuth.Result.DynamicCodeRequired -> res.message
                        is CasAutoAuth.Result.BadCredentials -> res.message
                        is CasAutoAuth.Result.Failed -> res.message
                        is CasAutoAuth.Result.Skipped -> "跳过：${res.reason}"
                        is CasAutoAuth.Result.Success -> ""
                    }
                    AuthLog.record("CasTest", "failed ms=$ms err=$err")
                    state.update {
                        it.copy(
                            card = readCard(store).copy(bound = false, canRecharge = false, busy = false, error = err),
                            power = readPower(store).copy(busy = false, error = err),
                            ssoAuto = currentSsoAuto(
                                testBusy = false,
                                testOk = false,
                                testMessage = "重登失败（${"%.1f".format(ms / 1000.0)}s）：$err",
                            ),
                            toast = err,
                        )
                    }
                }
            }
        }
    }

    fun clearSsoCredentials() {
        store.preference.ssoAutoLoginOn = false
        store.preference.ssoAutoBlockedReason = ""
        store.preference.ssoAutoLastFailAt = 0L
        scope.launch(Dispatchers.IO) { store.session.secrets.forget(SecretStore.Scope.Sso) }
        state.update {
            it.copy(
                ssoAuto = EduAutoUi(),
                toast = "已清除统一身份本地账号密码",
            )
        }
    }

    fun unbind() {
        AuthLog.record("CardMgr", "unbind card & power")
        rechargeJob?.cancel()
        powerFetchJob?.cancel()
        powerRechargeJob?.cancel()
        ssoTestJob?.cancel()
        store.clearCard()
        store.clearPower()
        store.clearCheckin()
        WebSession.clear()
        store.preference.ssoAutoLoginOn = false
        scope.launch(Dispatchers.IO) { store.session.secrets.forget(SecretStore.Scope.Sso) }
        store.preference.autoCardRefreshOn = false
        state.update {
            it.copy(
                card = CardUi(),
                power = PowerUi(),
                bath = BathUi(),
                ssoAuto = EduAutoUi(),
                cardRefresh = it.cardRefresh.copy(enabled = false),
                toast = "已解绑校园卡",
            )
        }
    }
}
