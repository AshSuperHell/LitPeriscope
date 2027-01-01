package com.openlit.litkoi.data.campus

import android.webkit.CookieManager
import com.openlit.litkoi.core.data.campus.PowerForecast
import com.openlit.litkoi.core.data.campus.ZhydService
import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.core.data.net.ApiException
import com.openlit.litkoi.data.AppEvent
import com.openlit.litkoi.data.AppEvents
import com.openlit.litkoi.data.CasAutoAuth
import com.openlit.litkoi.data.CasSso
import com.openlit.litkoi.data.SessionGate
import com.openlit.litkoi.data.Store
import com.openlit.litkoi.data.ZhydWebSession
import com.openlit.litkoi.model.PowerUiState
import com.openlit.litkoi.notify.KeepAliveScheduler
import com.openlit.litkoi.notify.PowerAlertChecker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PowerController(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
) {

    private var fetchJob: Job? = null
    private var rechargeJob: Job? = null

    private val _ui = MutableStateFlow(read(store))
    val ui: StateFlow<PowerUiState> = _ui.asStateFlow()

    companion object {

        private const val INCOMPLETE = "电费登录或房间信息不完整，请刷新电费后重试"

        private fun canRecharge(store: Store, devices: List<ZhydService.PowerDevice>): Boolean =
            store.session.zhydCookie.isNotBlank() &&
                store.powerRoom.isNotBlank() &&
                devices.any { it.roomId.isNotBlank() }

        fun read(store: Store): PowerUiState {
            val devices = store.readPowerDevices()
            val daily = store.readPowerDaily()
            val history = store.readPowerHistory()
            val est = PowerForecast.estimateBest(daily, history, store.powerKwh.toDoubleOrNull())
            return PowerUiState(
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
                canRecharge = canRecharge(store, devices),
            )
        }
    }

    fun reload() = _ui.update {
        read(store).copy(
            busy = it.busy,
            recharging = it.recharging,
            rechargeError = it.rechargeError,
        )
    }

    fun reset() {
        resetBusy()
        _ui.value = PowerUiState()
    }

    fun resetBusy() {
        fetchJob?.cancel()
        rechargeJob?.cancel()
        fetchJob = null
        rechargeJob = null
        _ui.update { it.copy(busy = false, recharging = false) }
    }


    fun fetch() {
        val power = _ui.value
        if (power.busy || fetchJob?.isActive == true || rechargeJob?.isActive == true) return
        val gen = gate.current()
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
        if (initialCookie.isBlank() && !hasTgc && !CasAutoAuth.canAttempt(store, bypassCooldown = true)) {
            AuthLog.record("PowerMgr", "fetchPower skip: no session and no TGC ids=${AuthLog.cookieKeys(idsCookie)}")
            _ui.update {
                it.copy(
                    busy = false,
                    canRecharge = false,
                    error = ssoBlockedText(store, "统一身份未登录，请重新绑定校园卡"),
                )
            }
            return
        }
        AuthLog.record(
            "PowerMgr",
            "fetchPower start saved=${AuthLog.cookieKeys(saved)} web=${AuthLog.cookieKeys(webPowerCookie)} ids=${AuthLog.cookieKeys(idsCookie)}",
        )
        _ui.update { it.copy(busy = true, error = null) }
        fetchJob = scope.launch {
            try {
                val (cookie, data) = fetchOrRenew(initialCookie, ZhydService::fetch)
                if (!gate.isCurrent(gen)) return@launch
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
                if (!gate.isCurrent(gen)) return@launch
                val beforePower = listOf(
                    store.powerBuilding, store.powerRoom, store.powerKwh,
                    store.powerMoney, store.powerSubsidy, store.powerSubsidyMoney,
                )
                val beforeDevices = store.readPowerDevices()
                adoptInfo(cookie, data, at)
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
                if (!gate.isCurrent(gen)) return@launch
                val cachedDevices = store.readPowerDevices()
                _ui.update {
                    it.copy(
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
                        canRecharge = canRecharge(store, cachedDevices),
                    )
                }
                AuthLog.record("PowerMgr", "fetchPower ok")
                runCatching { KeepAliveScheduler.sync(store.appContext, store) }
                val devices = refreshDevices(cookie, gen)
                if (!gate.isCurrent(gen)) return@launch
                _ui.update {
                    it.copy(devices = devices, canRecharge = canRecharge(store, devices))
                }
                val afterPower = listOf(
                    store.powerBuilding, store.powerRoom, store.powerKwh,
                    store.powerMoney, store.powerSubsidy, store.powerSubsidyMoney,
                )
                if (afterPower != beforePower || fetchedDaily.isNotEmpty() || devices != beforeDevices) {
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                val auth = (e as? ApiException)?.auth == true
                AuthLog.record("PowerMgr", "fetchPower failed auth=$auth msg=${e.message}")
                if (auth) store.session.zhydCookie = ""
                _ui.update {
                    it.copy(
                        busy = false,
                        canRecharge = !auth && canRecharge(store, it.devices),
                        error = if (auth) "统一身份未登录，请重新绑定校园卡" else (e.message ?: "读取电费失败"),
                    )
                }
            }
        }
    }

    private suspend fun <T> fetchOrRenew(cookie: String, fetch: (String) -> T): Pair<String, T> {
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
                    is CasAutoAuth.Result.Skipped -> throw skippedRenewException(
                        reason = result.reason,
                        transient = result.transient,
                        blockedReason = store.preference.ssoAutoBlockedReason,
                        fallback = "统一身份认证需重新登录",
                    )
                }
            }
            val renewed = session?.takeIf { it.isNotBlank() }
                ?: throw ApiException(true, ssoBlockedText(store, "统一身份认证需重新登录"))
            try {
                renewed to withContext(Dispatchers.IO) { fetch(renewed) }
            } catch (e: ApiException) {
                throw ApiException(true, e.message ?: "无法验证电费登录状态")
            }
        }
    }

    fun adoptInfo(cookie: String, info: ZhydService.PowerInfo, at: Long) {
        if (store.powerRoom != info.room) store.writePowerDevices(emptyList())
        store.session.zhydCookie = cookie
        store.powerBuilding = info.building
        store.powerRoom = info.room
        store.powerKwh = info.kwh
        store.powerMoney = info.money
        store.powerSubsidy = info.subsidy
        store.powerSubsidyMoney = info.subsidyMoney
        store.powerAt = at
    }

    suspend fun refreshDevices(cookie: String, gen: Int): List<ZhydService.PowerDevice> {
        val result = withContext(Dispatchers.IO) { runCatching { ZhydService.fetchRechargeDevices(cookie) } }
        if (!gate.isCurrent(gen)) return emptyList()
        if (store.session.zhydCookie != cookie) return store.readPowerDevices()
        val failure = result.exceptionOrNull()
        if (failure != null) {
            val auth = (failure as? ApiException)?.auth == true
            AuthLog.record("PowerMgr", "recharge devices failed auth=$auth")
            if (!auth) return store.readPowerDevices()
            store.session.zhydCookie = ""
        }
        val devices = result.getOrNull()?.takeIf { it.isNotEmpty() } ?: return store.readPowerDevices()
        store.writePowerDevices(devices)
        return devices
    }



    fun applyProbeResult(error: String?) {
        reload()
        _ui.update { it.copy(busy = false, error = error) }
    }


    //重入只靠 rechargeJob 挡；payRequest 那个闩的坑见 CardController.recharge。
    fun recharge(amountRaw: String, roomId: String = "") {
        val power = _ui.value
        if (rechargeJob?.isActive == true) return
        val target = power.devices.firstOrNull {
            it.roomId.isNotBlank() && (roomId.isEmpty() || it.roomId == roomId)
        }
        val error = ZhydService.validateRechargeAmount(amountRaw) ?: when {
            !power.canRecharge || !canRecharge(store, power.devices) -> INCOMPLETE
            target == null -> "未找到可充值的房间，请刷新电费后重试"
            else -> null
        }
        if (error != null || target == null) {
            rechargeFailed(error ?: INCOMPLETE)
            return
        }

        val gen = gate.current()
        val amount = ZhydService.normalizeRechargeAmount(amountRaw)
        _ui.update { it.copy(recharging = true, rechargeError = null) }
        rechargeJob = scope.launch {
            try {
                fetchJob?.join()
                if (!gate.isCurrent(gen)) return@launch
                val cookie = store.session.zhydCookie
                val room = store.powerRoom
                if (cookie.isBlank() || room.isBlank()) throw ApiException(false, INCOMPLETE)
                val (session, verified) = fetchOrRenew(cookie) {
                    ZhydService.fetch(it) to ZhydService.fetchRechargeDevices(it)
                }
                if (!gate.isCurrent(gen)) return@launch
                val (info, devices) = verified
                store.session.zhydCookie = session
                if (info.room != room) {
                    store.writePowerDevices(emptyList())
                    throw ApiException(false, "绑定房间已变化，请刷新电费后重试")
                }
                if (devices.isEmpty()) throw ApiException(false, "未返回可充值房间，请稍后重试")
                store.writePowerDevices(devices)
                _ui.update { it.copy(devices = devices, canRecharge = canRecharge(store, devices)) }
                val device = devices.firstOrNull { it.roomId == target.roomId }
                    ?: throw ApiException(false, "未找到可充值的房间，请刷新电费后重试")

                //支付页是系统浏览器打开的，cookie 必须同步到 WebView 的罐子里
                //否则用户点开就是未登录。
                val cookieManager = CookieManager.getInstance()
                val origin = "${ZhydService.BASE}/"
                session.split(';').map { it.trim() }.filter { '=' in it }
                    .distinctBy { it.substringBefore('=') }
                    .forEach { cookiePair ->
                        cookieManager.setCookie(origin, "$cookiePair; Path=/")
                        if (cookiePair.startsWith("JSESSIONID=")) {
                            cookieManager.setCookie(origin, "$cookiePair; Path=/zhyd")
                        }
                    }
                withContext(Dispatchers.IO) { cookieManager.flush() }
                if (!gate.isCurrent(gen)) return@launch
                val url = ZhydService.buildPayUrl(amount, device.roomId, device.xtbz)
                _ui.update {
                    it.copy(
                        recharging = false,
                        rechargeError = null,
                    )
                }
                events.emit(AppEvent.OpenPay(url, "power"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                val failure = e as? ApiException
                if (failure?.auth == true) store.session.zhydCookie = ""
                AuthLog.record("PowerMgr", "recharge failed auth=${failure?.auth == true}")
                rechargeFailed(failure?.message ?: "无法打开电费充值，请稍后重试")
            }
        }
    }

    private fun rechargeFailed(message: String) {
        val devices = store.readPowerDevices()
        val allowed = canRecharge(store, devices)
        _ui.update {
            it.copy(
                devices = devices,
                canRecharge = allowed,
                recharging = false,
                rechargeError = message,
            )
        }
        if (!allowed) events.toast(message)
    }

    fun onPayReturned() {
        val gen = gate.current()
        scope.launch {
            fetchJob?.join()
            if (gate.isCurrent(gen) && store.powerRoom.isNotBlank()) fetch()
        }
    }
}
