package com.luolit.app.ui

import com.luolit.app.core.data.campus.BathService
import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.data.CasSso
import com.luolit.app.data.Store
import com.luolit.app.data.campus.CardController
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 澡堂用水码（`ecard.lit.edu.cn/bathroom`）状态管理器。
 */
internal class BathController(
    private val store: Store,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<UiState>,
    private val sessionGen: () -> Int,
    private val card: CardController,
) {

    fun initialUi(): BathUi {
        val today = LocalDate.now().toString()
        val cachedOrder = if (
            store.bathActiveDate == today &&
            store.bathActiveCode.isNotBlank()
        ) {
            val slotParts = store.bathActiveSlot.split('-')
            val begin = slotParts.getOrNull(0)?.trim().orEmpty()
            val end = slotParts.getOrNull(1)?.trim().orEmpty()
            BathService.ActiveOrder(
                orderNo = store.bathActiveOrderNo,
                bathroomCode = store.bathActiveRoomCode,
                bathroomName = store.bathActiveRoom,
                orderDate = today,
                beginTime = begin,
                endTime = end,
                verificationCode = store.bathActiveCode,
                verificationType = "六位预约码",
            )
        } else {
            null
        }
        return BathUi(
            bound = store.session.cardBound,
            defaultCode = store.bathDefaultCode,
            selectedCode = store.bathDefaultCode,
            activeOrder = cachedOrder,
            at = store.bathLastAt,
        )
    }

    fun refresh() {
        val cur = state.value.bath
        if (cur.busy || cur.ordering || cur.revoking) return
        val gen = sessionGen()
        state.update {
            it.copy(
                bath = it.bath.copy(
                    busy = true,
                    error = null,
                    message = null,
                    messageErr = false,
                ),
            )
        }
        scope.launch {
            try {
                val overview = withBathSession { cookie, openId ->
                    BathService.fetchOverview(cookie, openId)
                }
                if (gen != sessionGen()) return@launch
                applyOverview(overview, gen = gen)
            } catch (e: Exception) {
                if (gen != sessionGen()) return@launch
                val auth = (e as? ApiException)?.auth == true
                if (auth) {
                    withContext(Dispatchers.IO) { store.session.cardCookie = "" }
                }
                AuthLog.record("BathMgr", "refresh failed auth=$auth msg=${e.message}")
                state.update {
                    it.copy(
                        bath = it.bath.copy(
                            bound = !auth && store.session.cardBound,
                            busy = false,
                            error = e.message ?: "读取浴室预约信息失败",
                        ),
                    )
                }
            }
        }
    }

    fun setDefaultBathroom(code: String) {
        val clean = code.trim()
        if (clean.isBlank()) return
        val rooms = state.value.bath.bathrooms
        val room = rooms.firstOrNull { it.code == clean }
        val slot = room?.slots?.firstOrNull().orEmpty()
        scope.launch(Dispatchers.IO) {
            store.bathDefaultCode = clean
            store.bathLastCode = clean
        }
        state.update {
            it.copy(
                bath = it.bath.copy(
                    defaultCode = clean,
                    selectedCode = clean,
                    selectedSlot = slot,
                    freeTerminals = null,
                    message = null,
                    messageErr = false,
                ),
            )
        }
        if (slot.contains("-")) {
            fetchFreeTerminalsFor(clean, slot, sessionGen())
        }
    }

    fun selectBathroom(code: String) {
        val rooms = state.value.bath.bathrooms
        val room = rooms.firstOrNull { it.code == code } ?: return
        val slot = room.slots.firstOrNull().orEmpty()
        scope.launch(Dispatchers.IO) { store.bathLastCode = code }
        state.update {
            it.copy(
                bath = it.bath.copy(
                    selectedCode = code,
                    selectedSlot = slot,
                    freeTerminals = null,
                    message = null,
                    messageErr = false,
                ),
            )
        }
        if (slot.contains("-")) {
            fetchFreeTerminalsFor(code, slot, sessionGen())
        }
    }

    fun selectSlot(slot: String) {
        val code = state.value.bath.selectedCode
        if (code.isBlank()) return
        state.update {
            it.copy(
                bath = it.bath.copy(
                    selectedSlot = slot,
                    freeTerminals = null,
                    message = null,
                    messageErr = false,
                ),
            )
        }
        if (slot.contains("-")) {
            fetchFreeTerminalsFor(code, slot, sessionGen())
        }
    }

    fun order(codeInput: String, slotInput: String) {
        val cur = state.value.bath
        if (cur.ordering || cur.revoking || cur.busy) return
        val code = codeInput.trim().ifBlank { cur.selectedCode.ifBlank { cur.defaultCode } }
        val room = cur.bathrooms.firstOrNull { it.code == code }
        val slot = slotInput.trim().ifBlank { cur.selectedSlot.ifBlank { room?.slots?.firstOrNull().orEmpty() } }
        val parts = slot.split('-')
        if (code.isBlank() || parts.size != 2) {
            state.update {
                it.copy(
                    bath = it.bath.copy(
                        message = if (code.isBlank()) "请先选择默认浴室" else "当前不在该浴室开放时间内",
                        messageErr = true,
                    ),
                )
            }
            return
        }
        val beginTime = parts[0].trim()
        val endTime = parts[1].trim()
        val today = LocalDate.now().toString()
        val gen = sessionGen()
        state.update {
            it.copy(
                bath = it.bath.copy(
                    ordering = true,
                    error = null,
                    message = null,
                    messageErr = false,
                ),
            )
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
                if (gen != sessionGen()) return@launch
                if (!res.ok) {
                    state.update {
                        it.copy(
                            bath = it.bath.copy(
                                ordering = false,
                                message = res.message,
                                messageErr = true,
                            ),
                        )
                    }
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    store.bathLastCode = code
                    if (store.bathDefaultCode.isBlank()) store.bathDefaultCode = code
                }
                val overview = withBathSession { cookie, openId ->
                    BathService.fetchOverview(cookie, openId)
                }
                if (gen != sessionGen()) return@launch
                val tip = if (res.verificationCode.isNotBlank()) {
                    "预约成功 · 用水码 ${res.verificationCode}"
                } else {
                    "预约成功"
                }
                applyOverview(overview, gen = gen, message = tip, messageErr = false, toast = tip)
            } catch (e: Exception) {
                if (gen != sessionGen()) return@launch
                val auth = (e as? ApiException)?.auth == true
                if (auth) withContext(Dispatchers.IO) { store.session.cardCookie = "" }
                state.update {
                    it.copy(
                        bath = it.bath.copy(
                            bound = !auth && store.session.cardBound,
                            ordering = false,
                            message = e.message ?: "预约失败",
                            messageErr = true,
                        ),
                    )
                }
            }
        }
    }

    fun revoke(orderNoInput: String) {
        val cur = state.value.bath
        if (cur.revoking || cur.ordering || cur.busy) return
        val orderNo = orderNoInput.trim().ifBlank { cur.activeOrder?.orderNo.orEmpty() }
        if (orderNo.isBlank()) {
            state.update {
                it.copy(
                    bath = it.bath.copy(
                        message = "未找到订单号，请先刷新预约状态",
                        messageErr = true,
                    ),
                )
            }
            return
        }
        val gen = sessionGen()
        state.update {
            it.copy(
                bath = it.bath.copy(
                    revoking = true,
                    error = null,
                    message = null,
                    messageErr = false,
                ),
            )
        }
        scope.launch {
            try {
                val (ok, msg) = withBathSession { cookie, openId ->
                    BathService.revokeOrder(cookie, openId, orderNo)
                }
                if (gen != sessionGen()) return@launch
                if (!ok) {
                    state.update {
                        it.copy(
                            bath = it.bath.copy(
                                revoking = false,
                                message = msg,
                                messageErr = true,
                            ),
                        )
                    }
                    return@launch
                }
                withContext(Dispatchers.IO) { clearActiveOrderCache() }
                val overview = withBathSession { cookie, openId ->
                    BathService.fetchOverview(cookie, openId)
                }
                if (gen != sessionGen()) return@launch
                applyOverview(
                    overview,
                    gen = gen,
                    message = "已取消浴室预约",
                    messageErr = false,
                    toast = "已取消浴室预约",
                )
            } catch (e: Exception) {
                if (gen != sessionGen()) return@launch
                val auth = (e as? ApiException)?.auth == true
                if (auth) withContext(Dispatchers.IO) { store.session.cardCookie = "" }
                state.update {
                    it.copy(
                        bath = it.bath.copy(
                            bound = !auth && store.session.cardBound,
                            revoking = false,
                            message = e.message ?: "取消预约失败",
                            messageErr = true,
                        ),
                    )
                }
            }
        }
    }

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
        val currentSelected = state.value.bath.selectedCode
        val nextSelected = when {
            rooms.any { it.code == currentSelected } -> currentSelected
            defaultCode.isNotBlank() -> defaultCode
            active != null && rooms.any { it.code == active.bathroomCode } -> active.bathroomCode
            else -> ""
        }
        val selectedRoom = rooms.firstOrNull { it.code == nextSelected }
        val prevSlot = state.value.bath.selectedSlot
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
                store.bathActiveDate = active.orderDate.take(10).ifBlank { LocalDate.now().toString() }
                store.bathActiveOrderNo = active.orderNo
            } else {
                clearActiveOrderCache()
            }
        }

        state.update {
            it.copy(
                bath = it.bath.copy(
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
                ),
                toast = toast ?: it.toast,
            )
        }

        if (nextSelected.isNotBlank() && nextSlot.contains("-")) {
            fetchFreeTerminalsFor(nextSelected, nextSlot, gen)
        }
    }

    private fun fetchFreeTerminalsFor(code: String, slot: String, gen: Int) {
        val parts = slot.split('-')
        if (parts.size != 2) return
        val begin = parts[0].trim()
        val end = parts[1].trim()
        state.update { it.copy(bath = it.bath.copy(terminalsBusy = true)) }
        scope.launch {
            val count = runCatching {
                withBathSession { cookie, openId ->
                    BathService.fetchFreeTerminals(cookie, openId, code, begin, end)
                }
            }.getOrNull()
            if (gen != sessionGen()) return@launch
            state.update {
                if (it.bath.selectedCode == code && it.bath.selectedSlot == slot) {
                    it.copy(
                        bath = it.bath.copy(
                            terminalsBusy = false,
                            freeTerminals = count ?: it.bath.freeTerminals,
                        ),
                    )
                } else {
                    it.copy(bath = it.bath.copy(terminalsBusy = false))
                }
            }
        }
    }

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
}
