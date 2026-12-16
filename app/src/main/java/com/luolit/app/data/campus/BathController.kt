package com.luolit.app.data.campus

import com.luolit.app.core.data.campus.BathService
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
import java.net.URLEncoder
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
                    at = maxOf(cur.at, disk.at),
                )
            }
        }
    }

    /** 退出登录 / 解绑时把这一块清回初始值。 */
    fun reset() {
        _ui.value = read(store)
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
        _ui.update {
            it.copy(busy = true, error = null, message = null, messageErr = false)
        }
        scope.launch {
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
                        val synced = runCatching {
                            withBathSession { cookie, openId ->
                                BathService.fetchOverview(cookie, openId)
                            }
                        }.getOrNull()
                        if (gen != gate.current()) return@launch
                        if (synced != null) {
                            applyOverview(
                                synced,
                                gen = gen,
                                message = res.message,
                                messageErr = true,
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
                applyOverview(overview, gen = gen, message = tip, messageErr = false, toast = tip)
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
        val cur = _ui.value
        if (cur.revoking || cur.ordering || cur.busy) return
        val orderNo = orderNoInput.trim().ifBlank { cur.activeOrder?.orderNo.orEmpty() }
        if (orderNo.isBlank()) {
            _ui.update { it.copy(message = "未找到订单号，请先刷新预约状态", messageErr = true) }
            return
        }
        val gen = gate.current()
        _ui.update {
            it.copy(revoking = true, error = null, message = null, messageErr = false)
        }
        scope.launch {
            try {
                val (ok, msg) = withBathSession { cookie, openId ->
                    BathService.revokeOrder(cookie, openId, orderNo)
                }
                if (gen != gate.current()) return@launch
                if (!ok) {
                    _ui.update { it.copy(revoking = false, message = msg, messageErr = true) }
                    return@launch
                }
                withContext(Dispatchers.IO) { clearActiveOrderCache() }
                val overview = withBathSession { cookie, openId ->
                    BathService.fetchOverview(cookie, openId)
                }
                if (gen != gate.current()) return@launch
                applyOverview(
                    overview,
                    gen = gen,
                    message = "已取消浴室预约",
                    messageErr = false,
                    toast = "已取消浴室预约",
                )
            } catch (e: Exception) {
                if (gen != gate.current()) return@launch
                _ui.update {
                    it.copy(
                        bound = store.hasCampusIdentity(),
                        revoking = false,
                        message = e.message ?: "取消预约失败",
                        messageErr = true,
                    )
                }
            }
        }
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
    ) {
        val now = System.currentTimeMillis()
        val active = overview.activeOrder
        val rooms = overview.bathrooms
        val defaultCode = store.bathDefaultCode
            .takeIf { c -> c.isNotBlank() && rooms.any { it.code == c } }
            .orEmpty()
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

        withContext(Dispatchers.IO) {
            store.bathLastAt = now
            if (nextSelected.isNotBlank()) store.bathLastCode = nextSelected
            if (active != null) {
                store.bathActiveCode = active.verificationCode
                store.bathActiveRoom = active.bathroomName
                store.bathActiveRoomCode = active.bathroomCode
                store.bathActiveSlot = "${active.beginTime} - ${active.endTime}"
                store.bathActiveDate = BathService.parseOrderDate(active.orderDate)?.toString()
                    ?: active.orderDate.take(10).ifBlank { LocalDate.now().toString() }
                store.bathActiveOrderNo = active.orderNo
            } else {
                clearActiveOrderCache()
            }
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

    private fun clearActiveOrderCache() {
        store.bathActiveCode = ""
        store.bathActiveRoom = ""
        store.bathActiveRoomCode = ""
        store.bathActiveSlot = ""
        store.bathActiveDate = ""
        store.bathActiveOrderNo = ""
    }

    companion object {

        /**
         * 从磁盘读一份界面状态。
         *
         * 只要磁盘上还有未清理的有效用水码缓存就保留展示（跨天长期有效的用水码在服务端
         * `orderbathroomlist` 依然生效，直到下次刷新确认服务端已无有效单再清理），避免冷启动
         * 或网盘同步重载把还在用的预约码悄悄清掉。
         */
        fun read(store: Store): BathUiState {
            val cachedOrder = if (store.bathActiveCode.isNotBlank()) {
                val slotParts = store.bathActiveSlot.split('-')
                val begin = slotParts.getOrNull(0)?.trim().orEmpty()
                val end = slotParts.getOrNull(1)?.trim().orEmpty()
                BathService.ActiveOrder(
                    orderNo = store.bathActiveOrderNo,
                    bathroomCode = store.bathActiveRoomCode,
                    bathroomName = store.bathActiveRoom,
                    orderDate = store.bathActiveDate.ifBlank { LocalDate.now().toString() },
                    beginTime = begin,
                    endTime = end,
                    verificationCode = store.bathActiveCode,
                    verificationType = "六位预约码",
                )
            } else {
                null
            }
            return BathUiState(
                bound = store.hasCampusIdentity(),
                defaultCode = store.bathDefaultCode,
                selectedCode = store.bathDefaultCode,
                activeOrder = cachedOrder,
                at = store.bathLastAt,
            )
        }
    }
}
