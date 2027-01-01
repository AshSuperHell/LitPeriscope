package com.openlit.litkoi.data.edu

internal fun refreshReasonLabel(
    jwFailed: Boolean,
    cardFailed: Boolean,
    jwAuthFailed: Boolean,
    cardAuthFailed: Boolean,
): String = when {
    jwFailed && cardFailed ->
        if (jwAuthFailed && cardAuthFailed) "两个账户都需重新登录" else "两个账户未刷新"
    jwFailed -> if (jwAuthFailed) "教务登录已失效" else "教务刷新失败"
    //用户会以为是两件事（截图里就出现过「统一身份需登录」和「登录已失效」并存）。
    cardFailed -> if (cardAuthFailed) "统一身份登录已失效" else "统一身份刷新失败"
    else -> ""
}
