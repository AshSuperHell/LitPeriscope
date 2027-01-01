package com.openlit.litkoi.model

import com.openlit.litkoi.core.data.campus.ZhydService

data class PowerUiState(
    val building: String = "",
    val room: String = "",
    val kwh: String = "",
    val money: String = "",
    val subsidy: String = "",
    val subsidyMoney: String = "",
    val at: Long = 0L,
    val busy: Boolean = false,
    val error: String? = null,
    val dailyKwh: Double? = null,
    val daysLeft: Int? = null,
    val depleteDate: String = "",
    val forecastText: String = "",
    val sampleCount: Int = 0,
    val recentUsage: List<ZhydService.DailyUsage> = emptyList(),
    val devices: List<ZhydService.PowerDevice> = emptyList(),
    val canRecharge: Boolean = false,
    val recharging: Boolean = false,
    val rechargeError: String? = null,
) {
    val hasData: Boolean get() = kwh.isNotBlank()
}
