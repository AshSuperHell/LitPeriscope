package com.luolit.app.model

import com.luolit.app.core.model.CardTrade

/**
 * 校园卡余额的界面状态。
 *
 * [bound] 指「本机有卡片登录态」；[balance] 为空表示已绑定但还没读到数字。
 * [error] 只在绑定/刷新失败时短暂存在，界面上据此给出「重新绑定」而不是一片空白。
 */
data class CardUiState(
    val bound: Boolean = false,
    val balance: String = "",
    val name: String = "",
    val cardNo: String = "",
    val department: String = "",
    val validUntil: String = "",
    val at: Long = 0L,
    val busy: Boolean = false,
    val error: String? = null,
    /** 「该打开绑定页了」的计数器：外壳监听它去拉起登录页。 */
    val bindRequest: Long = 0L,
    val canRecharge: Boolean = false,
    val recharging: Boolean = false,
    val rechargeError: String? = null,
    /** 校园卡消费流水（仅本机缓存，不进 WebDAV）。 */
    val trades: List<CardTrade> = emptyList(),
    val tradesAt: Long = 0L,
    val tradesDays: Int = 0,
    val tradesBusy: Boolean = false,
    val tradesError: String? = null,
    /** 校园卡实时账户状态（如「正常」「挂失」）。 */
    val cardStatus: String = "",
    val statusBusy: Boolean = false,
    val statusError: String? = null,
    val lossBusy: Boolean = false,
) {
    /** 有数字可显示。 */
    val hasBalance: Boolean get() = balance.isNotBlank()
}
