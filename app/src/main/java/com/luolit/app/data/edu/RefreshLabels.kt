package com.luolit.app.data.edu

/**
 * 刷新指示器上那句结论。
 *
 * 指示器是「从圆心向两端长出来」的胶囊，宽度受屏幕限制：展开时只放得下一句短话。
 * 所以这里只回答「谁出问题了」，不写「请重新登录 / 请重新绑定」这类动作提示 ——
 * 动作提示属于设置页与登录门，塞进胶囊只会把字挤成省略号。
 *
 * **用词口径**（用户要求过，不能含糊）：
 *  - 「登录已失效」= 服务端明确说未授权（cookie 无效）；
 *  - 「刷新失败」= 网络故障（HTTP 500、超时），与登录无关，不该骗人去重新登录；
 *  - 「未登录」= 本机压根没有登录数据，不在这张表里，见 [TaskViewModel.refresh]。
 *
 * 各账户的判定口径见 [EduController.refresh]：「失败」= 这个账户本来该登录
 * （有 cookie 或失效过）。
 */
internal fun refreshReasonLabel(
    jwFailed: Boolean,
    cardFailed: Boolean,
    jwAuthFailed: Boolean,
    cardAuthFailed: Boolean,
): String = when {
    jwFailed && cardFailed ->
        if (jwAuthFailed && cardAuthFailed) "两个账户都需重新登录" else "两个账户未刷新"
    jwFailed -> if (jwAuthFailed) "教务登录已失效" else "教务刷新失败"
    // 和余额卡上那行红字保持同一个词：同一个事实在两个地方用两种说法，
    // 用户会以为是两件事（截图里就出现过「统一身份需登录」和「登录已失效」并存）。
    cardFailed -> if (cardAuthFailed) "统一身份登录已失效" else "统一身份刷新失败"
    else -> ""
}
