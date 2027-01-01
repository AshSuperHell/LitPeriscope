package com.openlit.litkoi.model

import com.openlit.litkoi.core.data.campus.BathAutoCancelPolicy
import com.openlit.litkoi.core.data.campus.BathService
import com.openlit.litkoi.core.data.campus.WaterValveService

//三组「同名的忙碌位」是故意分开的，不要合并成一个 busy：预约和退订都跑在同一个页面上，用户点「预约」时按钮要转圈、但「退订」按钮不能跟着一起灰掉，反过来也一样。
data class BathUiState(
    val bound: Boolean = false,
    val busy: Boolean = false,
    val ordering: Boolean = false,
    val revoking: Boolean = false,
    val terminalsBusy: Boolean = false,
    val loaded: Boolean = false,
    val defaultCode: String = "",
    val selectedCode: String = "",
    val selectedSlot: String = "",
    val freeTerminals: Int? = null,
    val bathrooms: List<BathService.Bathroom> = emptyList(),
    val activeOrder: BathService.ActiveOrder? = null,
    val history: List<BathService.HistoryOrder> = emptyList(),
    val at: Long = 0L,
    val message: String? = null,
    val messageErr: Boolean = false,
    val error: String? = null,
    val boundDevices: List<WaterValveService.BoundDevice> = emptyList(),
    val boundDevicesLoaded: Boolean = false,
    val activeValve: WaterValveService.ActiveValve? = null,
    val valveOpeningCode: String? = null,
    val valveClosing: Boolean = false,
    val deviceManaging: Boolean = false,
    val activeOrderAt: Long = 0L,
    val autoCancelOn: Boolean = false,
    val autoCancelMode: BathAutoCancelPolicy.Mode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
    val autoCancelMinutes: Int = BathAutoCancelPolicy.DEFAULT_ORDER_MINUTES,
    val autoCancelGuideSeen: Boolean = false,
    val autoCancelMatchedCount: Int = 0,
    val autoCancelDetectedAt: Long = 0L,
    val autoCancelLastCheckAt: Long = 0L,
    val autoCancelStatus: String = "",
    val autoCancelChecking: Boolean = false,
) {
    val hasActiveOrder: Boolean get() = activeOrder != null
}
