package com.openlit.litkoi.data.campus

import com.openlit.litkoi.core.data.net.ApiException
import com.openlit.litkoi.data.CasAutoAuth
import com.openlit.litkoi.data.Store

//注意电费不能直接用这个：那边 Skipped 是「不抛，继续试 WebView 会话」，而不是直接判死。
internal fun CasAutoAuth.Result.ecardOrThrow(store: Store): String = when (this) {
    is CasAutoAuth.Result.Success -> ecardCookie
    is CasAutoAuth.Result.DynamicCodeRequired -> throw ApiException(true, message)
    is CasAutoAuth.Result.BadCredentials -> throw ApiException(true, message)
    is CasAutoAuth.Result.Failed -> throw ApiException(true, message)
    is CasAutoAuth.Result.Skipped -> throw skippedRenewException(
        reason = reason,
        transient = transient,
        blockedReason = store.preference.ssoAutoBlockedReason,
    )
}

//cooldown / burst-dedup / recent-ok 只是瞬时节流，不是账号真失效，必须以 auth = false 返回，避免触发 CardController.failAuth 把本地绑定状态抹掉
internal fun skippedRenewException(
    reason: String,
    transient: Boolean,
    blockedReason: String,
    fallback: String = "校园卡登录已失效，请重新绑定",
): ApiException {
    if (transient) {
        return when (reason) {
            "cooldown", "burst-dedup" -> ApiException(false, "自动重登冷却中，请稍后再试")
            "recent-ok" -> ApiException(false, "刚刚尝试过自动登录，请稍后再试")
            else -> ApiException(true, reason.ifBlank { fallback })
        }
    }
    val msg = if (blockedReason.isNotBlank()) CasAutoAuth.blockedMessage(blockedReason) else fallback
    return ApiException(true, msg)
}

internal fun ssoBlockedText(store: Store, fallback: String = "校园卡登录已失效，请重新绑定"): String {
    val blocked = store.preference.ssoAutoBlockedReason
    return if (blocked.isNotBlank()) CasAutoAuth.blockedMessage(blocked) else fallback
}
