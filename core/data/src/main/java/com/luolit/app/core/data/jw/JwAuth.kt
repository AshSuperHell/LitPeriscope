package com.luolit.app.core.data.jw

import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitApi
import com.luolit.app.core.data.net.LitHttp
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody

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

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    data class Session(val cookie: String)

    /**
     * 真登录一次。
     *
     * @throws ApiException 账号密码错、验证码识别不出来、网络失败。失败不会留下半个会话。
     */
    suspend fun login(
        account: String,
        password: String,
        solver: CaptchaSolver? = null,
        log: (String) -> Unit = {},
    ): Session {
        val jar = Jar()
        val client = LitHttp.newClient { cookieJar(jar) }

        log("① 打开教务登录页")
        val page = callGet(client, "$BASE/", referer = "$BASE/")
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
                code = fetchCode(client, solver)
                if (code != null && code.length != 4) log("识别结果 '$code' 不是 4 位，换一张")
            }

            submits++
            log("③ 识别结果 '$code'，提交第 $submits 次")
            val body = LitHttp.form(
                linkedMapOf(
                    "account" to account,
                    "pwd" to encryptPassword(password, code),
                    "verifycode" to code,
                ),
            )
            val response = callPost(client, "$BASE/new/login", body, referer = "$BASE/")
            if (response.code !in 200..299) {
                throw ApiException(false, "登录接口返回 HTTP ${response.code}")
            }

            val payload = runCatching {
                json.parseToJsonElement(response.text()).jsonObject
            }.getOrNull() ?: throw ApiException(false, "登录接口返回了看不懂的内容")

            val result = payload["code"]?.jsonPrimitive?.intOrNull ?: -1
            val message = payload["message"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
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
                throw ApiException(false, "需要手机端扫码双因素认证，请手动登录", codeRequired = true)
            }
            // 只有验证码错才重提；账号密码错再试也是白扣次数
            if (!message.contains("验证码")) {
                val rejected = listOf("密码", "账号", "帐号", "学号", "用户名").any(message::contains)
                throw ApiException(false, lastError, credentialsRejected = rejected)
            }
            log("验证码不正确，换一张再试")
        }
        throw ApiException(false, lastError)
    }

    private suspend fun fetchCode(client: OkHttpClient, solver: CaptchaSolver?): String? {
        val response = callGet(client, "$BASE/yzm?d=${System.currentTimeMillis()}", referer = "$BASE/")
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

    private class Body(val code: Int, val body: ByteArray) {
        fun text(): String = body.toString(Charsets.UTF_8)
    }

    private suspend fun callGet(client: OkHttpClient, url: String, referer: String?): Body =
        exchange(client, LitHttp.request(url, "GET", null, headers(referer)))

    private suspend fun callPost(
        client: OkHttpClient,
        url: String,
        body: RequestBody,
        referer: String?,
    ): Body = exchange(client, LitHttp.request(url, "POST", body, headers(referer)))

    private suspend fun exchange(client: OkHttpClient, request: Request): Body =
        LitHttp.execute(client, request).use { response ->
            Body(response.code, response.body.bytes())
        }

    private fun headers(referer: String?): Map<String, String> = buildMap {
        put("User-Agent", UA)
        put("Accept", "application/json, text/javascript, */*; q=0.01")
        if (referer != null) put("Referer", referer)
    }

    /**
     * 只打 `lljw` 一个域，按 cookie 名覆盖即可。
     *
     * 交给 OkHttp 的 [CookieJar] 之后，`Set-Cookie` 的 Path / 过期时间 / 多值都由它解析，
     * 不用再自己 `substringBefore(';')`。
     */
    private class Jar : CookieJar {
        private val store = LinkedHashMap<String, Cookie>()

        override fun loadForRequest(url: HttpUrl): List<Cookie> = store.values.toList()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            cookies.forEach { store[it.name] = it }
        }

        fun header(): String = store.values.joinToString("; ") { "${it.name}=${it.value}" }
    }
}
