package com.luolit.app.data.campus

import com.luolit.app.core.data.net.ApiException
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.Store

/**
 * 自动重登结果 → 「拿到 ecard cookie」或「抛出带原因的异常」。
 *
 * 这段分支原来在校园卡与电费两处各抄了一遍，文案还不完全一致。拆 Controller 时收成一处，
 * 避免以后改「动态码」的提示只改了一边。
 *
 * 注意电费不能直接用这个：那边 `Skipped` 是「不抛，继续试 WebView 会话」，
 * 而不是直接判死。差异保留在 [PowerController] 里，没有为了统一而扭曲语义。
 */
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

/**
 * 把 `CasAutoAuth.Result.Skipped` 映射成给上层的异常：
 *  - `cooldown` / `burst-dedup` / `recent-ok` 只是瞬时节流，不是账号真失效，
 *    必须以 `auth = false` 返回，避免触发 [CardController.failAuth] 把本地绑定状态抹掉；
 *  - 当日失败达上限或已触发风控熔断时，才按 `auth = true` 提示用户处理。
 */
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

/** `Skipped` 的兜底文案：优先说清「为什么被阻断」，没有原因才用调用方给的通话。 */
internal fun ssoBlockedText(store: Store, fallback: String = "校园卡登录已失效，请重新绑定"): String {
    val blocked = store.preference.ssoAutoBlockedReason
    return if (blocked.isNotBlank()) CasAutoAuth.blockedMessage(blocked) else fallback
}
