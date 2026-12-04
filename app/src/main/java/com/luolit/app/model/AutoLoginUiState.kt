package com.luolit.app.model

/**
 * 自动登录的界面状态。
 *
 * 教务与统一身份认证共用这一份结构，但**实例是两份、互不影响**：
 * 教务走自己的 `/new/login`（图片验证码），统一身份走 CAS（滑块 + 可选企业微信动态码），
 * 两套凭证分开存、分开开关。
 *
 * [enabled] 只看「本机有没有这一域的凭证」。
 * [busy] 覆盖「保存前真登录验证」的整段时间（含验证码识别）。
 */
data class AutoLoginUiState(
    val enabled: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val autoLogin: Boolean = false,
    val blockedReason: String = "",
    val testBusy: Boolean = false,
    val testOk: Boolean? = null,
    val testMessage: String? = null,
)
