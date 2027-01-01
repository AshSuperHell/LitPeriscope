package com.openlit.litkoi.feature.bath

import com.openlit.litkoi.core.data.campus.BathAutoCancelPolicy

//三组忙碌位分开，不合并成一个 busy：预约和退订在同一个页面上，点「预约」时按钮要转圈、「退订」不能跟着灰掉，反过来也一样。
data class BathUiState(
    val bound: Boolean = false,
    val busy: Boolean = false,
    val ordering: Boolean = false,
    val revoking: Boolean = false,
    val terminalsBusy: Boolean = false,
    val loaded: Boolean = false,
    val active: ActiveOrderUi? = null,
    val selectedCode: String = "",
    val selectedSlot: String = "",
    val defaultCode: String = "",
    val bathrooms: List<BathroomUi> = emptyList(),
    val freeTerminals: Int? = null,
    val history: List<HistoryOrderUi> = emptyList(),
    val at: Long = 0L,
    val message: String? = null,
    val messageErr: Boolean = false,
    val error: String? = null,
    val boundDevices: List<BoundDeviceUi> = emptyList(),
    val boundDevicesLoaded: Boolean = false,
    val activeValve: ActiveValveUi? = null,
    val valveOpeningCode: String? = null,
    val valveClosing: Boolean = false,
    val deviceManaging: Boolean = false,
    val autoCancelOn: Boolean = false,
    val autoCancelMode: BathAutoCancelPolicy.Mode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
    val keepAliveOn: Boolean = true,
    val autoCancelMinutes: Int = BathAutoCancelPolicy.DEFAULT_ORDER_MINUTES,
    val autoCancelGuideSeen: Boolean = false,
    val autoCancelStatusLabel: String = "",
    val autoCancelLastCheckLabel: String = "",
    val autoCancelChecking: Boolean = false,
    val autoCancelCanCheckTrades: Boolean = false,
    val autoCancelCanRetry: Boolean = false,
) {
    val hasActive: Boolean get() = active != null

    val selectedBathroom: BathroomUi? get() = bathrooms.firstOrNull { it.code == selectedCode }

    val canOrder: Boolean
        get() = bound && !ordering && !revoking && !busy && selectedCode.isNotBlank() &&
            selectedSlot.isNotBlank() && active == null
}

//标错了会把用户引到错误的浴室，真机上就有人照着「开元校区第二浴池 · 女」 去找男浴，而那一间的名字里根本没写性别。
data class BathroomUi(
    val code: String,
    val name: String,
    val openRange: String,
    val slots: List<String>,
    val isDefault: Boolean,
)

data class ActiveOrderUi(
    val code: String,
    val roomName: String,
    val timeRange: String,
    val remaining: String,
    val dateLabel: String,
    val orderNo: String,
)

data class HistoryOrderUi(
    val roomName: String,
    val status: String,
    val dateLabel: String,
    val timeRange: String,
    val code: String,
    val canceled: Boolean,
)

data class BoundDeviceUi(
    val poscode: String,
    val isActive: Boolean = false,
)

data class ActiveValveUi(
    val poscode: String,
    val elapsedLabel: String,
    val staleHint: Boolean = false,
)

interface BathActions {
    fun selectBathroom(code: String)

    fun setDefaultBathroom(code: String)

    fun selectSlot(slot: String)

    fun order()

    fun revoke()

    fun refresh()

    fun openOfficial()

    fun dismissMessage()

    fun openValve(poscode: String)

    fun closeValve()

    fun dismissActiveValve()

    fun bindDevice(poscode: String)

    fun unbindDevice(poscode: String)

    fun setAutoCancelEnabled(on: Boolean)

    fun setAutoCancelMode(mode: BathAutoCancelPolicy.Mode)

    fun enableKeepAliveAndAutoCancel()

    fun setAutoCancelMinutes(minutes: Int)

    fun checkAutoCancelNow()

    fun markAutoCancelGuideSeen()
}