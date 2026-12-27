package com.luolit.app.core.data.net

import kotlinx.serialization.json.JsonElement

/** 接口错误：auth=true 表示登录态失效。 */
class ApiException(
    val auth: Boolean,
    message: String,
    val raw: JsonElement? = null,
    /** 统一身份认证进入了企业微信动态码步骤：后台静默登录必须停手，改由用户手动完成。 */
    val codeRequired: Boolean = false,
    val credentialsRejected: Boolean = false,
) : Exception(message)
