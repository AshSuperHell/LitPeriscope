package com.luolit.app.data.campus

import com.luolit.app.core.data.campus.BathService
import com.luolit.app.core.data.campus.WaterValveService
import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.data.AppEvent
import com.luolit.app.data.AppEvents
import com.luolit.app.data.CasSso
import com.luolit.app.data.SessionGate
import com.luolit.app.data.Store
import com.luolit.app.data.hasCampusIdentity
import com.luolit.app.model.BathUiState
import com.luolit.app.notify.AppNotifier
import java.net.URLEncoder
import java.time.LocalDate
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
 * 澡堂用水码（`ecard.lit.edu.cn/bathroom`）：浴室列表、预约、退订、空位查询。
 *
 * 从 `ui/BathController` 搬过来时改了三件事：
 *  - 状态从「整份 `UiState` 的一个字段」变成自己的 `StateFlow<BathUiState>`，
 *    不再需要 `it.copy(bath = it.bath.copy(...))` 这种两层拷贝；
 *  - 成功提示原本写进全局 `UiState.toast`（靠界面消费后清零），改成 [AppEvents] 的
 *    一次性事件；
 *  - 账号代际从 `TaskViewModel` 的私有字段改成容器里的 [SessionGate]。
 *
 * 它**不是**校园卡的一部分，虽然共用同一份会话：校园卡读余额，澡堂读写预约，
 * 失效时都靠 [CardController.fetchOrRenew] 静默续签。所以放在同一个包里、
 * 但状态与续签逻辑各管各的。
 */
class BathController(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
    private val card: CardController,
) {

    private val _ui = MutableStateFlow(read(store))
    val ui: StateFlow<BathUiState> = _ui.asStateFlow()

    init {
        // 冷启动/升级后若本机已有尚未通知过的有效预约码，立即在通知栏补挂一次
        _ui.value.activeOrder?.let { existing ->
            scope.launch(Dispatchers.IO) {
                syncBathNotification(existing, force = false)
            }
        }
    }

    /** 导入同步包后从磁盘重读澡堂缓存，同时保留内存里已加载的浴室列表与历史。 */
    fun reload() {
        val disk = read(store)
        _ui.update { cur ->
            if (!cur.loaded) {
                disk
            } else {
                cur.copy(
                    bound = disk.bound,
                    defaultCode = disk.defaultCode.ifBlank { cur.defaultCode },
                    selectedCode = cur.selectedCode.ifBlank { disk.selectedCode },
                    activeOrder = disk.activeOrder ?: cur.activeOrder,
                    boundDevices = if (cur.boundDevicesLoaded) cur.boundDevices else disk.boundDevices,
                    activeValve = disk.activeValve ?: cur.activeValve,
                    at = maxOf(cur.at, disk.at),
                )
            }
        }
    }

    /** 退出登录 / 解绑时把这一块清回初始值。 */
    fun reset() {
        runCatching { AppNotifier.cancelBath(store.appContext) }
        _ui.value = read(store)
    }

    fun resetBusy() {
        _ui.update {
            it.copy(
                busy = false, ordering = false, revoking = false, terminalsBusy = false,
                valveOpeningCode = null, valveClosing = false, deviceManaging = false,
            )
        }
    }

    /**
     * 清掉结果横幅。
     *
     * 横幅是状态字段（下单成功、退订失败都写这里），界面点一下就该消失。
     * 不借 `refresh()` 代劳：那会顺带发一次网络请求 —— 用户只想把一行字收起来。
     */
    fun dismissMessage() {
        if (_ui.value.message == null) return
        _ui.update { it.copy(message = null, messageErr = false) }
    }

    fun refresh() {
        val cur = _ui.value
        if (cur.busy || cur.ordering || cur.revoking) return
        // 没有任何统一身份（校园卡会话、绑过卡的痕迹、Sso 凭证、CAS 的 TGC 都没有）时
        // 不要发请求：withBathSession 会走 fetchOrRenew，最终只会拿到一个 auth 失败，
        // 却把页面说成「登录已失效」。
        if (!store.hasCampusIdentity()) {
            _ui.update { it.copy(bound = false, error = null) }
            return
        }
        val gen = gate.current()
        val now = System.currentTimeMillis()
        val expiredLocalValve = _ui.value.activeValve?.let { isValveExpired(it, now) } == true
        if (expiredLocalValve) {
            scope.launch(Dispatchers.IO) { clearActiveValveCache(store) }
        }
        _ui.update {
            it.copy(
                busy = true,
                error = null,
                message = null,
                messageErr = false,
                activeValve = if (expiredLocalValve) null else it.activeValve,
            )
        }
        scope.launch {
            val devicesJob = launch { refreshBoundDevicesSilently(gen) }
            try {
                val overview = withBathSession { cookie, openId ->
                    BathService.fetchOverview(cookie, openId)
                }
                if (gen != gate.current()) return@launch
                applyOverview(overview, gen = gen)
            } catch (e: Exception) {
                if (gen != gate.current()) return@launch
                val auth = (e as? ApiException)?.auth == true
                // 澡堂自己的会话失效，不代表一卡通（ecard JSESSIONID）失效。
                // 以前这里顺手把 cardCookie 清了，结果概览刷新一拉澡堂，
                // 设置页的统一身份就变红 —— 下次刷新又绿，完全是误报。
                AuthLog.record("BathMgr", "refresh failed auth=$auth msg=${e.message}")
                _ui.update {
                    it.copy(
                        // 失败只代表「这次没拿到」，不代表「没绑定」：
                        // 只要本机还有统一身份（会话/凭证/TGC 任一），就保留 bound，
                        // 让页面显示真实原因，而不是把用户赶去重新绑定。
                        bound = store.hasCampusIdentity(),
                        busy = false,
                        error = e.message ?: "读取浴室预约信息失败",
                    )
                }
            } finally {
                devicesJob.join()
            }
        }
    }

    /** 独立拉取绑定设备列表与未关阀日志；失败绝不影响浴室预约主列表。 */
    private suspend fun refreshBoundDevicesSilently(gen: Int) {
        val result = runCatching {
            withBathSession { cookie, openId ->
                val devices = WaterValveService.fetchBoundDevices(cookie, openId)
                WaterValveService.fetchUnclosedRecords(cookie, openId)
                devices
            }
        }
        if (gen != gate.current()) return
        result.getOrNull()?.takeIf { it.isNotEmpty() }?.let { list ->
            withContext(Dispatchers.IO) {
                store.bathBoundDevices = list.map { it.poscode }
            }
            if (gen != gate.current()) return
            _ui.update {
                it.copy(boundDevices = list, boundDevicesLoaded = true)
            }
        } ?: result.exceptionOrNull()?.let { e ->
            AuthLog.record("BathMgr", "boundDevices skip msg=${AuthLog.sanitizeMessage(e.message.orEmpty())}")
        }
    }

    /* ---------------- 绑定设备远程开阀 / 关阀 ---------------- */

    /**
     * 开启指定 6 位设备号水阀。
     *
     * 刻意不因本地已有 `activeValve` 而拦截：大多数人会直接在机器上关水，
     * 页面状态可能滞后，拦住用户会导致下次洗澡没法直接再开阀。
     */
    fun openValve(poscodeInput: String) {
        val code = poscodeInput.trim()
        if (!WaterValveService.isValidPoscode(code)) {
            _ui.update { it.copy(message = "请输入 6 位数字设备号", messageErr = true) }
            return
        }
        val cur = _ui.value
        if (cur.valveOpeningCode != null || cur.valveClosing) return
        if (!store.hasCampusIdentity()) {
            _ui.update { it.copy(bound = false, message = "请先绑定统一身份", messageErr = true) }
            return
        }
        val gen = gate.current()
        _ui.update {
            it.copy(valveOpeningCode = code, error = null, message = null, messageErr = false)
        }
        scope.launch {
            try {
                val res = withBathSession { cookie, openId ->
                    WaterValveService.openValve(cookie, openId, code)
                }
                if (gen != gate.current()) return@launch
                if (!res.ok) {
                    _ui.update {
                        it.copy(
                            valveOpeningCode = null,
                            message = res.message.ifBlank { "开阀失败" },
                            messageErr = true,
                        )
                    }
                    events.toast(res.message.ifBlank { "开阀失败" })
                    return@launch
                }
                val active = WaterValveService.ActiveValve(
                    poscode = code,
                    openAppId = res.openAppId,
                    openedAt = System.currentTimeMillis(),
                )
                withContext(Dispatchers.IO) {
                    store.bathActiveValveCode = active.poscode
                    store.bathActiveValveOpenAppId = active.openAppId
                    store.bathActiveValveAt = active.openedAt
                }
                if (gen != gate.current()) return@launch
                val tip = "已开启设备 $code，可在机器上直接关水或在此远程关阀"
                _ui.update {
                    it.copy(
                        bound = true,
                        valveOpeningCode = null,
                        activeValve = active,
                        message = tip,
                        messageErr = false,
                    )
                }
                events.toast("已开启设备 $code")
            } catch (e: Exception) {
                if (gen != gate.current()) return@launch
                val msg = e.message ?: "开阀失败"
                AuthLog.record("BathMgr", "openValve failed msg=${AuthLog.sanitizeMessage(msg)}")
                _ui.update {
                    it.copy(
                        bound = store.hasCampusIdentity(),
                        valveOpeningCode = null,
                        message = msg,
                        messageErr = true,
                    )
                }
                events.toast(msg)
            }
        }
    }

    /**
     * 远程关闭当前开阀设备。
     *
     * `WATER10005`（开阀记录不存在）视为「已在机器端关水」并直接同步清掉本地态；
     * 其它失败保留 `activeValve`，并在提示里指引用户点「已在机器上关水」避免卡死。
     */
    fun closeValve() {
        val cur = _ui.value
        val active = cur.activeValve ?: return
        if (cur.valveClosing || cur.valveOpeningCode != null) return
        val gen = gate.current()
        _ui.update {
            it.copy(valveClosing = true, error = null, message = null, messageErr = false)
        }
        scope.launch {
            try {
                val res = withBathSession { cookie, openId ->
                    WaterValveService.closeValve(
                        cookie = cookie,
                        waterOpenId = openId,
                        poscode = active.poscode,
                        openAppId = active.openAppId,
                    )
                }
                if (gen != gate.current()) return@launch
                if (res.ok) {
                    withContext(Dispatchers.IO) { clearActiveValveCache(store) }
                    if (gen != gate.current()) return@launch
                    val tip = res.message.ifBlank { "已关闭水阀" }
                    _ui.update {
                        it.copy(
                            valveClosing = false,
                            activeValve = null,
                            message = tip,
                            messageErr = false,
                        )
                    }
                    events.toast(tip)
                } else {
                    val tip = "${res.message.ifBlank { "关阀失败" }}；若已在机器上关水，可点「已在机器上关水」清除"
                    _ui.update {
                        it.copy(
                            valveClosing = false,
                            message = tip,
                            messageErr = true,
                        )
                    }
                    events.toast(res.message.ifBlank { "关阀失败" })
                }
            } catch (e: Exception) {
                if (gen != gate.current()) return@launch
                val reason = e.message ?: "网络异常"
                AuthLog.record("BathMgr", "closeValve failed msg=${AuthLog.sanitizeMessage(reason)}")
                val tip = "关阀失败：$reason；若已在机器上关水，可点「已在机器上关水」清除"
                _ui.update {
                    it.copy(
                        bound = store.hasCampusIdentity(),
                        valveClosing = false,
                        message = tip,
                        messageErr = true,
                    )
                }
                events.toast("关阀失败：$reason")
            }
        }
    }

    /** 纯本地清除开阀状态（零网络请求）：用户在机器上手动关水后用它一键复位。 */
    fun dismissActiveValve() {
        if (_ui.value.activeValve == null) return
        scope.launch(Dispatchers.IO) { clearActiveValveCache(store) }
        _ui.update {
            it.copy(
                activeValve = null,
                valveClosing = false,
                message = "已清除本地开阀状态",
                messageErr = false,
            )
        }
        events.toast("已清除本地开阀状态")
    }

    fun bindDevice(poscodeInput: String) {
        val code = poscodeInput.trim()
        if (!WaterValveService.isValidPoscode(code)) {
            _ui.update { it.copy(message = "请输入 6 位数字设备号", messageErr = true) }
            return
        }
        if (_ui.value.deviceManaging) return
        if (!store.hasCampusIdentity()) {
            _ui.update { it.copy(bound = false, message = "请先绑定统一身份", messageErr = true) }
            return
        }
        val gen = gate.current()
        _ui.update { it.copy(deviceManaging = true, message = null, messageErr = false) }
        scope.launch {
            try {
                val res = withBathSession { cookie, openId ->
                    WaterValveService.bindDevice(cookie, openId, code)
                }
                if (gen != gate.current()) return@launch
                if (res.ok) {
                    refreshBoundDevicesSilently(gen)
                    if (gen != gate.current()) return@launch
                    val tip = res.message.ifBlank { "已绑定设备 $code" }
                    _ui.update { it.copy(deviceManaging = false, message = tip, messageErr = false) }
                    events.toast(tip)
                } else {
                    val tip = res.message.ifBlank { "绑定设备失败" }
                    _ui.update { it.copy(deviceManaging = false, message = tip, messageErr = true) }
                    events.toast(tip)
                }
            } catch (e: Exception) {
                if (gen != gate.current()) return@launch
                val msg = e.message ?: "绑定设备失败"
                _ui.update { it.copy(deviceManaging = false, message = msg, messageErr = true) }
                events.toast(msg)
            }
        }
    }

    fun unbindDevice(poscode: String) {
        val code = poscode.trim()
        if (code.isBlank() || _ui.value.deviceManaging) return
        val gen = gate.current()
        _ui.update { it.copy(deviceManaging = true, message = null, messageErr = false) }
        scope.launch {
            try {
                val res = withBathSession { cookie, openId ->
                    WaterValveService.unbindDevice(cookie, openId, code)
                }
                if (gen != gate.current()) return@launch
                if (res.ok) {
                    val updated = _ui.value.boundDevices.filterNot { it.poscode == code }
                    withContext(Dispatchers.IO) {
                        store.bathBoundDevices = updated.map { it.poscode }
                    }
                    refreshBoundDevicesSilently(gen)
                    if (gen != gate.current()) return@launch
                    val tip = res.message.ifBlank { "已解除绑定 $code" }
                    _ui.update {
                        it.copy(
                            deviceManaging = false,
                            boundDevices = if (it.boundDevicesLoaded) it.boundDevices else updated,
                            message = tip,
                            messageErr = false,
                        )
                    }
                    events.toast(tip)
                } else {
                    val tip = res.message.ifBlank { "解绑设备失败" }
                    _ui.update { it.copy(deviceManaging = false, message = tip, messageErr = true) }
                    events.toast(tip)
                }
            } catch (e: Exception) {
                if (gen != gate.current()) return@launch
                val msg = e.message ?: "解绑设备失败"
                _ui.update { it.copy(deviceManaging = false, message = msg, messageErr = true) }
                events.toast(msg)
            }
        }
    }

    /**
     * 请外壳打开官方澡堂页。
     *
     * 澡堂接口偶尔会返回 `Noauthentication: true`，而同一份 ecard 会话读余额是正常的：
     * 这种时候只能让用户在官方页里亲自操作一次。打开时会共享 CookieManager，
     * 已有统一身份会话可直接进；页面里做的操作回来后再刷新一次即可同步。
     */
    fun requestOpenWeb() {
        val openId = store.cardWaterOpenId
        // 用水服务首页：就是 ecard 首页「用水服务」那个入口（id=16）。
        // 不能直接用 bathroomOrderPage，那个页面在非微信环境会返回 404「请使用微信客户端访问」。
        val base = "${CardApi.BASE}/waterpage/waterHomePage"
        val url = if (openId.isBlank()) {
            "$base?id=16"
        } else {
            "$base?openid=${URLEncoder.encode(openId, "UTF-8")}&id=16"
        }
        events.emit(AppEvent.OpenWeb(url, tag = "bath"))
    }

    fun setDefaultBathroom(code: String) {
        val clean = code.trim()
        if (clean.isBlank()) return
        val rooms = _ui.value.bathrooms
        val room = rooms.firstOrNull { it.code == clean }
        val slot = room?.slots?.firstOrNull().orEmpty()
        scope.launch(Dispatchers.IO) {
            store.bathDefaultCode = clean
            store.bathLastCode = clean
        }
        _ui.update {
            it.copy(
                defaultCode = clean,
                selectedCode = clean,
                selectedSlot = slot,
                freeTerminals = null,
                message = null,
                messageErr = false,
            )
        }
        if (slot.contains("-")) {
            fetchFreeTerminalsFor(clean, slot, gate.current())
        }
    }

    fun selectBathroom(code: String) {
        val room = _ui.value.bathrooms.firstOrNull { it.code == code } ?: return
        val slot = room.slots.firstOrNull().orEmpty()
        scope.launch(Dispatchers.IO) { store.bathLastCode = code }
        _ui.update {
            it.copy(
                selectedCode = code,
                selectedSlot = slot,
                freeTerminals = null,
                message = null,
                messageErr = false,
            )
        }
        if (slot.contains("-")) {
            fetchFreeTerminalsFor(code, slot, gate.current())
        }
    }

    fun selectSlot(slot: String) {
        val code = _ui.value.selectedCode
        if (code.isBlank()) return
        _ui.update {
            it.copy(
                selectedSlot = slot,
                freeTerminals = null,
                message = null,
                messageErr = false,
            )
        }
        if (slot.contains("-")) {
            fetchFreeTerminalsFor(code, slot, gate.current())
        }
    }

    fun order(codeInput: String, slotInput: String) {
        val cur = _ui.value
        if (cur.ordering || cur.revoking || cur.busy) return
        val code = codeInput.trim().ifBlank { cur.selectedCode.ifBlank { cur.defaultCode } }
        val room = cur.bathrooms.firstOrNull { it.code == code }
        val slot = slotInput.trim().ifBlank { cur.selectedSlot.ifBlank { room?.slots?.firstOrNull().orEmpty() } }
        val parts = slot.split('-')
        if (code.isBlank() || parts.size != 2) {
            _ui.update {
                it.copy(
                    message = if (code.isBlank()) "请先选择默认浴室" else "当前不在该浴室开放时间内",
                    messageErr = true,
                )
            }
            return
        }
        val beginTime = parts[0].trim()
        val endTime = parts[1].trim()
        val today = LocalDate.now().toString()
        val gen = gate.current()
        _ui.update {
            it.copy(ordering = true, error = null, message = null, messageErr = false)
        }
        scope.launch {
            try {
                val res = withBathSession { cookie, openId ->
                    BathService.orderBathroom(
                        cookie = cookie,
                        waterOpenId = openId,
                        bathroomCode = code,
                        orderDate = today,
                        beginTime = beginTime,
                        endTime = endTime,
                    )
                }
                if (gen != gate.current()) return@launch
                if (!res.ok) {
                    // 服务端明确提示「已有用水码」时顺手拉一次最新列表，把已有订单拉回界面，
                    // 避免用户既看不到码又无法退订。
                    if (res.code == "WATER10007") {
                        val hadDismissed = withContext(Dispatchers.IO) {
                            store.bathDismissedOrderNo.isNotBlank()
                        }
                        val synced = runCatching {
                            withBathSession { cookie, openId ->
                                BathService.fetchOverview(cookie, openId)
                            }
                        }.getOrNull()
                        if (gen != gate.current()) return@launch
                        if (synced != null) {
                            val dupMsg = if (hadDismissed) {
                                "学校端仍有未退订的预约码，已重新显示；如需退订请再试或前往官方澡堂页"
                            } else {
                                res.message
                            }
                            applyOverview(
                                synced,
                                gen = gen,
                                message = dupMsg,
                                messageErr = true,
                                revealDismissed = true,
                                forceNotify = true,
                            )
                            return@launch
                        }
                    }
                    _ui.update {
                        it.copy(ordering = false, message = res.message, messageErr = true)
                    }
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    store.bathLastCode = code
                    if (store.bathDefaultCode.isBlank()) store.bathDefaultCode = code
                    store.bathLocalRetained = false
                    store.bathDismissedOrderNo = ""
                }
                val fetched = withBathSession { cookie, openId ->
                    BathService.fetchOverview(cookie, openId)
                }
                if (gen != gate.current()) return@launch
                // 刚下单成功时服务端列表偶尔存在短暂同步延迟：若紧接着那次拉取没带回 activeOrder，
                // 用 orderBathroom 刚返回的 verificationCode 兜底保留，不把刚约到的码抹掉。
                val overview = if (fetched.activeOrder == null && res.verificationCode.isNotBlank()) {
                    val roomName = room?.name
                        ?: fetched.bathrooms.firstOrNull { it.code == code }?.name
                        ?: "浴室 $code"
                    fetched.copy(
                        activeOrder = BathService.ActiveOrder(
                            orderNo = "",
                            bathroomCode = code,
                            bathroomName = roomName,
                            orderDate = today,
                            beginTime = beginTime,
                            endTime = endTime,
                            verificationCode = res.verificationCode,
                            verificationType = "六位预约码",
                        ),
                    )
                } else {
                    fetched
                }
                val tip = if (res.verificationCode.isNotBlank()) {
                    "预约成功 · 用水码 ${res.verificationCode}"
                } else {
                    "预约成功"
                }
                applyOverview(
                    overview,
                    gen = gen,
                    message = tip,
                    messageErr = false,
                    toast = tip,
                    forceNotify = true,
                )
            } catch (e: Exception) {
                if (gen != gate.current()) return@launch
                // 同上：澡堂失败不动一卡通凭据
                _ui.update {
                    it.copy(
                        bound = store.hasCampusIdentity(),
                        ordering = false,
                        message = e.message ?: "预约失败",
                        messageErr = true,
                    )
                }
            }
        }
    }

    fun revoke(orderNoInput: String) {
        launchRevoke(orderNoInput)
    }

    /** 供通知栏广播接收器等待智能取消完成，避免进程被过早回收。 */
    suspend fun revokeAndAwait(orderNoInput: String) {
        launchRevoke(orderNoInput)?.join()
    }

    private fun launchRevoke(orderNoInput: String): Job? {
        val cur = _ui.value
        if (cur.revoking || cur.ordering || cur.busy) return null
        val active = cur.activeOrder ?: return null
        val orderNo = orderNoInput.trim().ifBlank { active.orderNo }
        val orderKey = orderKeyOf(orderNo, active.verificationCode)
        val gen = gate.current()
        _ui.update {
            it.copy(revoking = true, error = null, message = null, messageErr = false)
        }
        return scope.launch {
            val localRetained = withContext(Dispatchers.IO) { store.bathLocalRetained }
            // 1. 已确认学校端销毁（仅本地留着供吹风机等继续使用）或缺少订单号：不调学校接口，直接本地清除
            if (localRetained || orderNo.isBlank()) {
                withContext(Dispatchers.IO) {
                    clearActiveOrderCache()
                    store.bathDismissedOrderNo = ""
                }
                if (gen != gate.current()) return@launch
                AuthLog.record("BathMgr", "revoke local-only retained=$localRetained")
                finishLocalClear(
                    message = "已清除预约码",
                    toast = "已清除预约码",
                )
                return@launch
            }

            // 2. 先核对学校端是否仍挂着这单：若已销毁就不调退订接口；接口异常则直接兜底本地隐藏
            val latest = runCatching {
                withBathSession { cookie, openId ->
                    BathService.fetchOverview(cookie, openId)
                }
            }.getOrNull()
            if (gen != gate.current()) return@launch

            if (latest == null) {
                AuthLog.record("BathMgr", "revoke fallback local-dismiss reason=overview-failed")
                dismissLocally(
                    orderKey = orderKey,
                    message = "已从本地清除，学校接口暂时异常；如无法重新预约请进官方澡堂页处理",
                    toast = "已从本地清除预约码",
                )
                return@launch
            }

            val serverActive = latest.activeOrder
            if (serverActive == null || serverActive.orderNo != orderNo) {
                AuthLog.record("BathMgr", "revoke local-only reason=already-gone-on-server")
                withContext(Dispatchers.IO) {
                    clearActiveOrderCache()
                    store.bathDismissedOrderNo = ""
                }
                applyOverview(
                    latest,
                    gen = gen,
                    message = "已清除预约码",
                    messageErr = false,
                    toast = "已清除预约码",
                    allowClearCached = true,
                )
                return@launch
            }

            // 3. 学校端仍有效（例如未刷水选错了浴室）：走真实退订接口；失败或异常时兜底本地清除并隐藏
            val revokeRes = runCatching {
                withBathSession { cookie, openId ->
                    BathService.revokeOrder(cookie, openId, orderNo)
                }
            }
            if (gen != gate.current()) return@launch

            val (ok, msg) = revokeRes.getOrElse { e ->
                false to (e.message ?: "网络异常")
            }
            if (!ok) {
                AuthLog.record("BathMgr", "revoke fallback local-dismiss reason=$msg")
                dismissLocally(
                    orderKey = orderKey,
                    message = "已从本地清除（学校端未确认退订：$msg）；如无法重新预约请进官方澡堂页处理",
                    toast = "已从本地清除预约码",
                )
                return@launch
            }

            withContext(Dispatchers.IO) {
                clearActiveOrderCache()
                store.bathDismissedOrderNo = ""
            }
            val overview = runCatching {
                withBathSession { cookie, openId ->
                    BathService.fetchOverview(cookie, openId)
                }
            }.getOrNull()
            if (gen != gate.current()) return@launch
            if (overview != null) {
                applyOverview(
                    overview,
                    gen = gen,
                    message = "已取消浴室预约",
                    messageErr = false,
                    toast = "已取消浴室预约",
                    allowClearCached = true,
                )
            } else {
                finishLocalClear(
                    message = "已取消浴室预约",
                    toast = "已取消浴室预约",
                )
            }
        }
    }

    private suspend fun dismissLocally(
        orderKey: String,
        message: String,
        toast: String,
    ) {
        withContext(Dispatchers.IO) {
            clearActiveOrderCache()
            store.bathDismissedOrderNo = orderKey
        }
        finishLocalClear(message = message, toast = toast)
    }

    private fun finishLocalClear(
        message: String,
        toast: String,
    ) {
        runCatching { AppNotifier.cancelBath(store.appContext) }
        _ui.update {
            it.copy(
                revoking = false,
                activeOrder = null,
                message = message,
                messageErr = false,
                error = null,
            )
        }
        events.toast(toast)
    }

    /**
     * 把一次 [BathService.BathOverview] 落到状态与磁盘上。
     *
     * 选中项的三段兜底（当前选中 → 落盘默认 → 当前订单所在 → 空）是刻意的：
     * 刷新后浴室列表可能少了某一间，直接沿用旧 code 会让界面选中一个不存在的项。
     */
    private suspend fun applyOverview(
        overview: BathService.BathOverview,
        gen: Int,
        message: String? = null,
        messageErr: Boolean = false,
        toast: String? = null,
        allowClearCached: Boolean = false,
        revealDismissed: Boolean = false,
        forceNotify: Boolean = false,
    ) {
        val now = System.currentTimeMillis()
        val serverActive = overview.activeOrder
        val rooms = overview.bathrooms
        val defaultCode = store.bathDefaultCode
            .takeIf { c -> c.isNotBlank() && rooms.any { it.code == c } }
            .orEmpty()

        val active = withContext(Dispatchers.IO) {
            store.bathLastAt = now
            val resolved = resolveAndPersistActiveOrder(
                store = store,
                serverActive = serverActive,
                allowClearCached = allowClearCached,
                revealDismissed = revealDismissed,
            )
            syncBathNotification(resolved, force = forceNotify)
            resolved
        }

        val currentSelected = _ui.value.selectedCode
        val nextSelected = when {
            rooms.any { it.code == currentSelected } -> currentSelected
            defaultCode.isNotBlank() -> defaultCode
            active != null && rooms.any { it.code == active.bathroomCode } -> active.bathroomCode
            else -> ""
        }
        val selectedRoom = rooms.firstOrNull { it.code == nextSelected }
        val prevSlot = _ui.value.selectedSlot
        val nextSlot = when {
            selectedRoom == null -> ""
            prevSlot.isNotBlank() && selectedRoom.slots.contains(prevSlot) -> prevSlot
            else -> selectedRoom.slots.firstOrNull().orEmpty()
        }
        if (nextSelected.isNotBlank()) {
            withContext(Dispatchers.IO) { store.bathLastCode = nextSelected }
        }

        _ui.update {
            it.copy(
                bound = true,
                busy = false,
                ordering = false,
                revoking = false,
                loaded = true,
                defaultCode = defaultCode,
                selectedCode = nextSelected,
                selectedSlot = nextSlot,
                bathrooms = rooms,
                activeOrder = active,
                history = overview.history,
                at = now,
                message = message,
                messageErr = messageErr,
                error = null,
            )
        }
        toast?.let { events.toast(it) }

        if (nextSelected.isNotBlank() && nextSlot.contains("-")) {
            fetchFreeTerminalsFor(nextSelected, nextSlot, gen)
        }
    }

    private fun fetchFreeTerminalsFor(code: String, slot: String, gen: Int) {
        val parts = slot.split('-')
        if (parts.size != 2) return
        val begin = parts[0].trim()
        val end = parts[1].trim()
        _ui.update { it.copy(terminalsBusy = true) }
        scope.launch {
            val count = runCatching {
                withBathSession { cookie, openId ->
                    BathService.fetchFreeTerminals(cookie, openId, code, begin, end)
                }
            }.getOrNull()
            if (gen != gate.current()) return@launch
            _ui.update {
                if (it.selectedCode == code && it.selectedSlot == slot) {
                    it.copy(terminalsBusy = false, freeTerminals = count ?: it.freeTerminals)
                } else {
                    // 回包时用户已经切走了：只把转圈停掉，别把旧浴室的空位数写到新选中项上
                    it.copy(terminalsBusy = false)
                }
            }
        }
    }

    /**
     * 拿到一份「能查澡堂」的会话：cookie + 澡堂专属 openId。
     *
     * openId 只有校园卡的换票接口会返回，所以哪怕 cookie 看起来还在，只要 openId 是空的
     * 也得走一次 [CardController.fetchOrRenew]。请求中途被判失效时再续一次——续签本身
     * 带锁，重复调用不会开出第二个 WebView。
     */
    private suspend fun <T> withBathSession(block: (cookie: String, openId: String) -> T): T {
        var cookie = withContext(Dispatchers.IO) { store.session.cardCookie }
        var openId = withContext(Dispatchers.IO) { store.cardWaterOpenId }
        if (!CardApi.hasSession(cookie) || openId.isBlank()) {
            val info = card.fetchOrRenew(cookie, CasSso.readIdsCookie())
            cookie = withContext(Dispatchers.IO) { store.session.cardCookie }
            openId = info.waterOpenId.ifBlank { withContext(Dispatchers.IO) { store.cardWaterOpenId } }
        }
        return try {
            withContext(Dispatchers.IO) { block(cookie, openId) }
        } catch (e: ApiException) {
            if (!e.auth) throw e
            val info = card.fetchOrRenew("", CasSso.readIdsCookie())
            val freshCookie = withContext(Dispatchers.IO) { store.session.cardCookie }
            val freshOpenId = info.waterOpenId.ifBlank { withContext(Dispatchers.IO) { store.cardWaterOpenId } }
            withContext(Dispatchers.IO) { block(freshCookie, freshOpenId) }
        }
    }

    private fun syncBathNotification(order: BathService.ActiveOrder?, force: Boolean) {
        if (order == null || order.verificationCode.isBlank()) {
            AppNotifier.cancelBath(store.appContext)
            store.bathNotifiedKey = ""
            return
        }
        val key = orderKeyOf(order.orderNo, order.verificationCode)
        if (!force && key.isNotBlank() && key == store.bathNotifiedKey) return
        val timeRange = listOf(order.beginTime.trim(), order.endTime.trim())
            .filter { it.isNotEmpty() }
            .joinToString("–")
        val posted = runCatching {
            AppNotifier.showBath(
                context = store.appContext,
                code = order.verificationCode,
                roomName = order.bathroomName,
                timeRange = timeRange,
                orderNo = order.orderNo,
            )
        }.getOrDefault(false)
        if (posted && key.isNotBlank()) {
            store.bathNotifiedKey = key
        }
    }

    private fun clearActiveOrderCache() {
        store.bathActiveCode = ""
        store.bathActiveRoom = ""
        store.bathActiveRoomCode = ""
        store.bathActiveSlot = ""
        store.bathActiveDate = ""
        store.bathActiveOrderNo = ""
        store.bathLocalRetained = false
        store.bathNotifiedKey = ""
    }

    companion object {

        /** 本地开阀态超过 30 分钟视为已结束并自动清理，避免在机器端关水后长期滞留。 */
        const val WATER_ACTIVE_EXPIRE_MS = 30 * 60_000L

        internal fun isValveExpired(active: WaterValveService.ActiveValve, nowMillis: Long): Boolean =
            active.openedAt <= 0L || (nowMillis - active.openedAt) >= WATER_ACTIVE_EXPIRE_MS

        private fun clearActiveValveCache(store: Store) {
            store.bathActiveValveCode = ""
            store.bathActiveValveOpenAppId = ""
            store.bathActiveValveAt = 0L
        }

        private fun readCachedActiveValve(
            store: Store,
            nowMillis: Long = System.currentTimeMillis(),
        ): WaterValveService.ActiveValve? {
            val code = store.bathActiveValveCode.trim()
            if (code.isBlank()) return null
            val candidate = WaterValveService.ActiveValve(
                poscode = code,
                openAppId = store.bathActiveValveOpenAppId.trim(),
                openedAt = store.bathActiveValveAt,
            )
            if (isValveExpired(candidate, nowMillis)) {
                clearActiveValveCache(store)
                return null
            }
            return candidate
        }

        internal fun orderKeyOf(orderNo: String, verificationCode: String): String =
            orderNo.trim().ifBlank { verificationCode.trim() }

        /**
         * 合并服务端返回与本地缓存的预约单，并落盘。
         *
         *  - 服务端有单：若与用户因退订异常而本地隐藏的订单一致（且非 `revealDismissed`），继续隐藏；
         *    否则覆盖写入并清除本地保留/隐藏标记。
         *  - 服务端无单：仅在 `allowClearCached`（已确认取消）或本地本就无缓存时清空；
         *    普通刷新保留本地缓存并标记 `bathLocalRetained = true`，防止刷完淋浴后预约码消失导致无法刷吹风机。
         */
        internal fun resolveAndPersistActiveOrder(
            store: Store,
            serverActive: BathService.ActiveOrder?,
            allowClearCached: Boolean,
            revealDismissed: Boolean,
        ): BathService.ActiveOrder? {
            if (serverActive != null) {
                val key = orderKeyOf(serverActive.orderNo, serverActive.verificationCode)
                if (!revealDismissed && key.isNotBlank() && key == store.bathDismissedOrderNo) {
                    store.bathActiveCode = ""
                    store.bathActiveRoom = ""
                    store.bathActiveRoomCode = ""
                    store.bathActiveSlot = ""
                    store.bathActiveDate = ""
                    store.bathActiveOrderNo = ""
                    store.bathLocalRetained = false
                    return null
                }
                store.bathActiveCode = serverActive.verificationCode
                store.bathActiveRoom = serverActive.bathroomName
                store.bathActiveRoomCode = serverActive.bathroomCode
                store.bathActiveSlot = "${serverActive.beginTime} - ${serverActive.endTime}"
                store.bathActiveDate = BathService.parseOrderDate(serverActive.orderDate)?.toString()
                    ?: serverActive.orderDate.take(10).ifBlank { LocalDate.now().toString() }
                store.bathActiveOrderNo = serverActive.orderNo
                store.bathLocalRetained = false
                store.bathDismissedOrderNo = ""
                return serverActive
            }
            store.bathDismissedOrderNo = ""
            if (allowClearCached || store.bathActiveCode.isBlank()) {
                store.bathActiveCode = ""
                store.bathActiveRoom = ""
                store.bathActiveRoomCode = ""
                store.bathActiveSlot = ""
                store.bathActiveDate = ""
                store.bathActiveOrderNo = ""
                store.bathLocalRetained = false
                return null
            }
            store.bathLocalRetained = true
            return readCachedOrder(store)
        }

        private fun readCachedOrder(store: Store): BathService.ActiveOrder? {
            if (store.bathActiveCode.isBlank()) return null
            val slotParts = store.bathActiveSlot.split('-')
            val begin = slotParts.getOrNull(0)?.trim().orEmpty()
            val end = slotParts.getOrNull(1)?.trim().orEmpty()
            return BathService.ActiveOrder(
                orderNo = store.bathActiveOrderNo,
                bathroomCode = store.bathActiveRoomCode,
                bathroomName = store.bathActiveRoom,
                orderDate = store.bathActiveDate.ifBlank { LocalDate.now().toString() },
                beginTime = begin,
                endTime = end,
                verificationCode = store.bathActiveCode,
                verificationType = "六位预约码",
            )
        }

        /**
         * 从磁盘读一份界面状态。
         *
         * 只要磁盘上还有未清理的有效用水码缓存就保留展示（包含服务端刷完自动销毁后本地主动保留的码，
         * 直到用户手动取消或预约新码），避免冷启动、网盘同步重载或刷新把还在用的预约码悄悄清掉。
         */
        fun read(store: Store): BathUiState {
            val cachedDevices = store.bathBoundDevices.map { WaterValveService.BoundDevice(it) }
            return BathUiState(
                bound = store.hasCampusIdentity(),
                defaultCode = store.bathDefaultCode,
                selectedCode = store.bathDefaultCode,
                activeOrder = readCachedOrder(store),
                at = store.bathLastAt,
                boundDevices = cachedDevices,
                boundDevicesLoaded = cachedDevices.isNotEmpty(),
                activeValve = readCachedActiveValve(store),
            )
        }
    }
}
