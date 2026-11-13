package com.luolit.app.ui

/**
 * 刷新胶囊上那句结论。
 *
 * 胶囊是「从图标左边长出来」的，宽度受屏幕限制：展开时只放得下一句短话。
 * 所以这里只回答「谁出问题了」，不写「请重新登录 / 请重新绑定」这类动作提示 ——
 * 动作提示属于设置页与登录门，塞进胶囊只会把字挤成省略号。
 *
 * 各账户的判定口径见 [TaskViewModel.refresh]：
 * 「失败」= 这个账户本来该登录（有 cookie 或失效过）；「登录失效」= 服务端明确说未授权，
 * 与网络故障（HTTP 500、超时）不是一回事，后者该说「刷新失败」，别让人白跑一趟去重新登录。
 */
internal fun refreshReasonLabel(
    jwFailed: Boolean,
    cardFailed: Boolean,
    jwAuthFailed: Boolean,
    cardAuthFailed: Boolean,
): String = when {
    jwFailed && cardFailed ->
        if (jwAuthFailed && cardAuthFailed) "所有登录失效" else "两个账户都未刷新"
    jwFailed -> if (jwAuthFailed) "教务登录失效" else "教务刷新失败"
    cardFailed -> if (cardAuthFailed) "智慧洛理登录失效" else "智慧洛理刷新失败"
    else -> ""
}
