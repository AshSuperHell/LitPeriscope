package com.luolit.app.data.campus

import android.webkit.CookieManager
import com.luolit.app.core.data.campus.PowerForecast
import com.luolit.app.core.data.campus.ZhydService
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.data.AppEvent
import com.luolit.app.data.AppEvents
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.CasSso
import com.luolit.app.data.SessionGate
import com.luolit.app.data.Store
import com.luolit.app.data.ZhydWebSession
import com.luolit.app.model.PowerUiState
import com.luolit.app.notify.KeepAliveScheduler
import com.luolit.app.notify.PowerAlertChecker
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

/**
 * 寝室电费（`zhyd.lit.edu.cn`，智慧用电）：读数、用量预测、充值。
 *
 * 和 [CardController] 同源（都靠统一身份的 CAS 会话），但**不是同一件事**：
 *  - 换票路径不同：电费走 [ZhydWebSession.obtain]，校园卡走 `CasSso.obtainSessionWeb` + TGC；
 *  - 失效后果不同：电费会话过期不该把校园卡账号也判成失效，反之亦然。
 * 所以两份状态、两把续签锁，各管各的。
 *
 * 唯一的跨域点是「登录回来后顺手刷新电费」，那个动作在 [CampusCoordinator]。
 */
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

        /** 从磁盘读一份界面状态，顺带算好用量预测。 */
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

    /** 重读磁盘，保留进行中的刷新/充值/支付。 */
    fun reload() = _ui.update {
        val power = read(store)
        power.copy(
            busy = it.busy,
            recharging = it.recharging,
            rechargeError = it.rechargeError,
            payRequest = if (power.canRecharge) it.payRequest else 0L,
            payUrl = if (power.canRecharge) it.payUrl else "",
        )
    }

    /** 退出登录 / 解绑：连瞬时字段一起清掉。 */
    fun reset() {
        fetchJob?.cancel()
        rechargeJob?.cancel()
        _ui.value = PowerUiState()
    }

    /* ---------------- 读数 ---------------- */

    fun fetch() {
        val power = _ui.value
        if (power.busy || fetchJob?.isActive == true || rechargeJob?.isActive == true || power.payRequest != 0L) return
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
        if (initialCookie.isBlank() && !hasTgc && !CasAutoAuth.canAttempt(store)) {
            AuthLog.record("PowerMgr", "fetchPower skip: no session and no TGC ids=${AuthLog.cookieKeys(idsCookie)}")
            _ui.update {
                it.copy(
                    busy = false,
                    canRecharge = false,
                    payRequest = 0L,
                    payUrl = "",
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
                        payRequest = 0L,
                        payUrl = "",
                        error = if (auth) "统一身份未登录，请重新绑定校园卡" else (e.message ?: "读取电费失败"),
                    )
                }
            }
        }
    }

    /**
     * 先用电费会话读数；被拒时依次尝试：别的协程刚换好的新会话 → 隐身 WebView 换票
     * → 存过密码的自动重登。
     */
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
                    // 电费这边 `Skipped` 不判死：下面还有 WebView 会话可试
                    is CasAutoAuth.Result.Skipped -> Unit
                }
            }
            val renewed = session?.takeIf { it.isNotBlank() }
                ?: throw ApiException(true, ssoBlockedText(store, "统一身份认证需重新登录"))
            // 旧会话已被拒绝，只有服务端校验成功后才能恢复充值。
            try {
                renewed to withContext(Dispatchers.IO) { fetch(renewed) }
            } catch (e: ApiException) {
                throw ApiException(true, e.message ?: "无法验证电费登录状态")
            }
        }
    }

    /** 把一次读数落到磁盘。给 [CampusCoordinator] 的重登测试复用。 */
    fun adoptInfo(cookie: String, info: ZhydService.PowerInfo, at: Long) {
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

    /** 刷新可充值房间列表。会话被拒时顺手清掉 cookie。给 [CampusCoordinator] 复用。 */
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
        val devices = result.getOrDefault(emptyList())
        store.writePowerDevices(devices)
        return devices
    }

    /* ---------------- 诊断（由 CampusCoordinator 驱动） ---------------- */

    /** 模拟掉线：会话已被协调器清掉，这里只把界面切成「失效但数据还在」。 */
    fun markOffline(message: String) {
        fetchJob?.cancel()
        rechargeJob?.cancel()
        _ui.update {
            it.copy(
                busy = false,
                error = message,
                canRecharge = false,
                recharging = false,
                rechargeError = null,
                payRequest = 0L,
                payUrl = "",
            )
        }
    }

    /** 重登测试开始：清掉界面上的会话痕迹，等结果回来再贴。 */
    fun prepareProbe() {
        fetchJob?.cancel()
        rechargeJob?.cancel()
        _ui.update {
            it.copy(
                busy = true,
                error = null,
                canRecharge = false,
                recharging = false,
                rechargeError = null,
                payRequest = 0L,
                payUrl = "",
            )
        }
    }

    /** 重登测试结束：把拉取结果贴到界面上。 */
    fun applyProbeResult(error: String?) {
        reload()
        _ui.update { it.copy(busy = false, error = error) }
    }

    /* ---------------- 充值 ---------------- */

    fun recharge(amountRaw: String, roomId: String = "") {
        val power = _ui.value
        if (rechargeJob?.isActive == true || power.payRequest != 0L) return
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
                store.writePowerDevices(devices)
                _ui.update { it.copy(devices = devices, canRecharge = canRecharge(store, devices)) }
                val device = devices.firstOrNull { it.roomId == target.roomId }
                    ?: throw ApiException(false, "未找到可充值的房间，请刷新电费后重试")

                // 支付页是系统浏览器打开的，cookie 必须同步到 WebView 的罐子里，
                // 否则用户点开就是未登录。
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
                if (!gate.isCurrent(gen)) return@launch
                val url = ZhydService.buildPayUrl(amount, device.roomId, device.xtbz)
                _ui.update {
                    it.copy(
                        recharging = false,
                        rechargeError = null,
                        payUrl = url,
                        payRequest = it.payRequest + 1,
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
                payRequest = 0L,
                payUrl = "",
            )
        }
        // 还能充的时候不弹 toast：错误已经显示在卡片上了，再弹一次是噪音。
        if (!allowed) events.toast(message)
    }

    fun consumePayRequest() = _ui.update { it.copy(payRequest = 0L, payUrl = "") }

    /** 支付页回来：等这轮读数跑完再拉一次（充值到账有延迟）。 */
    fun onPayReturned() {
        val gen = gate.current()
        scope.launch {
            fetchJob?.join()
            if (gate.isCurrent(gen) && store.powerRoom.isNotBlank()) fetch()
        }
    }
}
