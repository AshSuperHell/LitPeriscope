package com.luolit.app.data

import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/**
 * 账号同步码：把登录态（JSESSIONID）在一台设备上打包，另一台扫码导入。
 *
 * 两点设计取舍：
 * 1. 同步出来的是「同一条会话」，不是新登录 —— 所以不会把原设备踢下线，
 *    这也是不直接让对方重新登录的原因（教务系统同一账号重复登录会顶号）。
 * 2. 二维码里就是凭据本身，没有真正的加密（对方设备没有共享密钥）。
 *    因此加了有效期与校验和，并且界面上明确提示「只在自己设备间使用」。
 */
@Serializable
data class SyncPayload(
    val v: Int = 1,
    val cookie: String = "",
    val name: String = "",
    val id: String = "",
    /** 生成时刻（毫秒），用于判断是否过期。 */
    val at: Long = 0L,
) {
    fun isExpired(now: Long = System.currentTimeMillis()): Boolean =
        at <= 0 || now - at > SyncCodec.TTL_MILLIS
}

object SyncCodec {

    /** 二维码有效期：2 分钟，够走过去扫一下，又不至于长期挂在屏幕上。 */
    const val TTL_MILLIS = 2 * 60 * 1000L

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(payload: SyncPayload): String {
        val body = json.encodeToString(SyncPayload.serializer(), payload).toByteArray(Charsets.UTF_8)
        val encoded = Base64.encodeToString(body, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        return "$PREFIX$encoded.${checksum(encoded)}"
    }

    fun decode(text: String): SyncPayload? {
        val trimmed = text.trim()
        if (!trimmed.startsWith(PREFIX)) return null
        val rest = trimmed.removePrefix(PREFIX)
        val dot = rest.lastIndexOf('.')
        if (dot <= 0) return null
        val encoded = rest.substring(0, dot)
        val sum = rest.substring(dot + 1)
        if (checksum(encoded) != sum) return null
        return runCatching {
            val bytes = Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            json.decodeFromString(SyncPayload.serializer(), bytes.toString(Charsets.UTF_8))
        }.getOrNull()?.takeIf { it.cookie.contains("JSESSIONID") }
    }

    /** 短校验和：挡住拍照识别里的个别错字，不做安全用途。 */
    private fun checksum(encoded: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(encoded.toByteArray(Charsets.UTF_8))
        return digest.take(4).joinToString("") { "%02x".format(it) }
    }

    private const val PREFIX = "LUOLIT1:"
}
