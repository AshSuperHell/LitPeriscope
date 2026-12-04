package com.luolit.app.core.data.jw

import com.luolit.app.core.model.User
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitApi

/**
 * 教务自有登录口（`POST /new/login`）的纯接口登录。
 *
 *  - 只要一张 4 位字符验证码（`GET /yzm`），没有滑块、没有企业微信动态码；
 *  - 密码加密是 AES-ECB，key = 验证码重复四次（16 字节），输出小写 hex；
 *  - 登录成功返回 `code >= 0`，会话是 `lljw` 域的 `JSESSIONID`。
 *
 * 流程与网页里那段 jQuery 一一对应：
 *
 * ```
 * GET  /                      拿 JSESSIONID
 * GET  /yzm?d=<ts>            取验证码图 → [CaptchaSolver]
 * POST /new/login             account / pwd(hex) / verifycode
 *   code >= 0                 成功
 *   code == -302              手机端扫码双因素，交给用户手动
 *   其它                      验证码错重试一次；账号密码错立刻停
 * ```
 *
 * 服务端有尝试次数限制（失败会递减），所以识别结果长度不是 4 时不提交，只换图。
 */
object JwAuth {

    private const val BASE = LitApi.BASE
    private const val UA = LitApi.UA
    private const val MAX_REFETCH = 3
    private const val MAX_SUBMITS = 2

    data class Session(val cookie: String)

    /**
     * 真登录一次。
     *
     * @throws ApiException 账号密码错、验证码识别不出来、网络失败。失败不会留下半个会话。
     */
    fun login(
        account: String,
        password: String,
        solver: CaptchaSolver? = null,
        log: (String) -> Unit = {},
    ): Session {
        val jar = CookieJar()

        log("① 打开教务登录页")
        val page = request("$BASE/", "GET", jar, null, null)
        if (page.code !in 200..299) {
            throw ApiException(false, "教务登录页返回 HTTP ${page.code}")
        }

        var submits = 0
        var refetches = 0
        var lastError = "验证码识别失败，请手动登录"

        while (submits < MAX_SUBMITS) {
            var code: String? = null
            while (code == null || code.length != 4) {
                if (refetches >= MAX_REFETCH) throw ApiException(false, lastError)
                refetches++
                code = fetchCode(jar, solver)
                if (code != null && code.length != 4) log("识别结果 '$code' 不是 4 位，换一张")
            }

            submits++
            log("③ 识别结果 '$code'，提交第 $submits 次")
            val body = buildString {
                append("account=").append(encode(account))
                append("&pwd=").append(encryptPassword(password, code))
                append("&verifycode=").append(encode(code))
            }
            val response = request(
                "$BASE/new/login",
                "POST",
                jar,
                body.toByteArray(Charsets.UTF_8),
                "$BASE/",
            )
            if (response.code !in 200..299) {
                throw ApiException(false, "登录接口返回 HTTP ${response.code}")
            }

            val json = runCatching {
                JSONObject(String(response.body, Charsets.UTF_8))
            }.getOrNull() ?: throw ApiException(false, "登录接口返回了看不懂的内容")

            val result = json.optInt("code", -1)
            val message = json.optString("message").trim()
            if (result >= 0) {
                val cookie = jar.header()
                if (!cookie.contains("JSESSIONID")) {
                    throw ApiException(false, "登录成功但没拿到教务会话")
                }
                log("④ 登录成功")
                return Session(cookie)
            }

            lastError = message.ifBlank { "登录失败（code=$result）" }
            if (result == -302) {
                throw ApiException(false, "需要手机端扫码双因素认证，请手动登录")
            }
            // 只有验证码错才重提；账号密码错再试也是白扣次数
            if (!message.contains("验证码")) throw ApiException(false, lastError)
            log("验证码不正确，换一张再试")
        }
        throw ApiException(false, lastError)
    }

    private fun fetchCode(jar: CookieJar, solver: CaptchaSolver?): String? {
        val response = request("$BASE/yzm?d=${System.currentTimeMillis()}", "GET", jar, null, "$BASE/")
        if (response.code !in 200..299 || response.body.size < 100) return null
        return solver?.solve(response.body)?.trim()
    }

    /** 教务登录页的密码加密：key = 验证码 ×4，AES/ECB/PKCS5，输出小写 hex。 */
    fun encryptPassword(password: String, code: String): String {
        val key = (code + code + code + code).toByteArray(Charsets.UTF_8)
        require(key.size == 16) { "验证码不是 4 位" }
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val bytes = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        return buildString(bytes.size * 2) {
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                append("0123456789abcdef"[v shr 4])
                append("0123456789abcdef"[v and 0x0F])
            }
        }
    }

    private class Response(val code: Int, val body: ByteArray)

    private fun request(
        url: String,
        method: String,
        jar: CookieJar,
        body: ByteArray?,
        referer: String?,
    ): Response {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                requestMethod = method
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept", "application/json, text/javascript, */*; q=0.01")
                if (referer != null) setRequestProperty("Referer", referer)
                val cookie = jar.header()
                if (cookie.isNotEmpty()) setRequestProperty("Cookie", cookie)
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    setRequestProperty("X-Requested-With", "XMLHttpRequest")
                    setFixedLengthStreamingMode(body.size)
                    outputStream.use { it.write(body) }
                }
            }
            jar.absorb(conn)
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return Response(code, stream?.use { it.readBytes() } ?: ByteArray(0))
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            throw ApiException(false, "网络请求失败：${e.message ?: "连接中断"}")
        } finally {
            conn?.disconnect()
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    /** 只打 lljw 一个域，按 cookie 名覆盖即可。 */
    private class CookieJar {
        private val cookies = mutableMapOf<String, String>()

        fun absorb(conn: HttpURLConnection) {
            val values = conn.headerFields
                .filterKeys { it?.equals("Set-Cookie", ignoreCase = true) == true }
                .values
                .flatten()
            for (raw in values) {
                val first = raw.substringBefore(';')
                val name = first.substringBefore('=', "").trim()
                if (name.isEmpty()) continue
                cookies[name] = first.substringAfter('=', "").trim()
            }
        }

        fun header(): String = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }
}
