package com.openlit.litkoi.core.model

import kotlinx.serialization.Serializable

//amount 以元为单位，消费为负（如 -13.0），充值为正（如 10.0）； amountText 保留服务端原始两位小数文本，展示时直接复用避免浮点格式化偏差。
@Serializable
data class CardTrade(
    val merchant: String,
    val amount: Double,
    val amountText: String,
    val time: String,
) {
    val isIncome: Boolean get() = amount > 0.0

    val dateKey: String get() = time.substringBefore(' ').trim()

    val clockLabel: String
        get() = time.substringAfter(' ', "")
            .trim()
            .take(5)
}
