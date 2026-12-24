package com.luolit.app.model

import com.luolit.app.core.model.CardTrade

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
    val bindRequest: Long = 0L,
    val canRecharge: Boolean = false,
    val recharging: Boolean = false,
    val rechargeError: String? = null,
    val trades: List<CardTrade> = emptyList(),
    val tradesAt: Long = 0L,
    val tradesDays: Int = 0,
    val tradesBusy: Boolean = false,
    val tradesError: String? = null,
    val cardStatus: String = "",
    val statusBusy: Boolean = false,
    val statusError: String? = null,
) {
    val hasBalance: Boolean get() = balance.isNotBlank()
}
