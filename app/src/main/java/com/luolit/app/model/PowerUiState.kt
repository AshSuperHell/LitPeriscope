package com.luolit.app.model

import com.luolit.app.core.data.campus.ZhydService

/**
 * 寝室电费的界面状态。
 *
 * [kwh] 是剩余电量（度），[money] 是剩余金额（元）—— 两个都存字符串，页面给的就是
 * 两位小数，原样展示。会话失效时不清掉上一次的数字，和校园卡一样：
 * 一个标得出「上次更新于…」的旧数，比一片空白有用。
 */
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
    val payRequest: Long = 0L,
    val payUrl: String = "",
) {
    val hasData: Boolean get() = kwh.isNotBlank()
}
