package com.luolit.app.data

import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 统一身份认证（CAS）纯接口登录。
 *
 * 链路和浏览器里走的一模一样，只是把「手动拖滑块」换成了 [SliderCaptcha]：
 *
 * ```
 * GET  /authserver/login?service=...      拿 execution + salt + ids 会话
 * POST /authserver/captcha/gen            拿底图/碎片图 + id
 * POST /authserver/captcha/check          提交位移，换 32 位 captcha token
 * POST /authserver/login                  表单（密码 AES-CBC 加密）+ token
 *   → 302 ecard?ticket=... → 302 ecard 首页（这里 Set-Cookie 才有 JSESSIONID）
 * ```
 *
 * 只返回 ecard 域的 cookie；余额仍由 [CardService] 去读。
 * 服务端如果在最后一步把 ticket 弄丢了（偶发），整体重试一次。
 */
object CasAuth {

    private const val IDS = "http://ids.lit.edu.cn"
    private const val ECARD = "http://ecard.lit.edu.cn"
    private const val LOGIN = "$IDS/authserver/login?service=" +
        "http%3A%2F%2Fecard.lit.edu.cn%2Fhomesso%2FopenHomePage"
    private const val GEN = "$IDS/authserver/captcha/gen?type=SLIDER"
    private const val CHECK = "$IDS/authserver/captcha/check"
    private const val SUBMIT = "$IDS/authserver/login"

    private const val UA = "Mozilla/5.0 (Linux; Android 14; 23127PN0CC) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"

    private const val MAX_SLIDER_TRIES = 3
    private const val MAX_TICKET_TRIES = 2
    /** HTTP 200 进入第二步时，最多让用户填几次企业微信动态码。 */
    private const val MAX_CODE_ROUNDS = 2

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val EXECUTION = Regex("""name="execution"[^>]*value="([^"]*)"""", RegexOption.IGNORE_CASE)
    private val SALT = Regex("""id="salt"[^>]*value="([^"]*)"""", RegexOption.IGNORE_CASE)
    private val ERROR = Regex("""id="error"[^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    private val CODE_FIELD = Regex("""name=["']code["']""", RegexOption.IGNORE_CASE)
    private val ACTION = Regex("""action=["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val NAME = Regex("""name=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val VALUE = Regex("""value=["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val INPUT_TAG = Regex("""<(?:input|button)\b[^>]*>""", RegexOption.IGNORE_CASE)

    data class Session(val cookie: String)

    private class TicketLost(message: String) : Exception(message)

    private class HttpError(val code: Int, message: String) : Exception(message)

    /**
     * @param fingerprint 固定的 32 位设备指纹，见 [Store.casFingerprint]
     * @param requestCode 需要企业微信动态码时调用；返回用户输入的 6 位数字，返回 null 表示取消。
     *                    **只有用户在场的手动/保存流程才传**；后台静默重登传 null，
     *                    遇到动态码就直接失败，不把界面挂住。
     * @return ecard 域的 Cookie，可直接交给 [CardService.fetch]
     */
    suspend fun login(
        account: String,
        password: String,
        fingerprint: String,
        log: (String) -> Unit = {},
        requestCode: (suspend (String) -> String?)? = null,
    ): Session {
        var lastError: String? = null
        repeat(MAX_TICKET_TRIES) { attempt ->
            try {
                return once(account, password, fingerprint, log, requestCode)
            } catch (e: TicketLost) {
                lastError = e.message
                if (attempt + 1 < MAX_TICKET_TRIES) log("ticket 丢了，整体重试一次")
            }
        }
        throw ApiException(false, lastError ?: "自动登录没成功")
    }

    private suspend fun once(
        account: String,
        password: String,
        fingerprint: String,
        log: (String) -> Unit,
        requestCode: (suspend (String) -> String?)?,
    ): Session {
        val jar = CookieJar()

        log("① 打开统一身份认证登录页")
        val loginPage = String(getFollowing(LOGIN, jar, log).body, Charsets.UTF_8)
        val execution = EXECUTION.find(loginPage)?.groupValues?.get(1)
            ?: throw ApiException(false, "登录页改版了，自动登录要跟着改")
        val salt = SALT.find(loginPage)?.groupValues?.get(1)
            ?: throw ApiException(false, "登录页改版了，密码加密方式对不上")
        log("② 取到 execution / salt（${salt.length} 位）")

        val token = solveSlider(jar, log)
        log("④ 验证码通过，拿到 ${token.length} 位 token")

        val encrypted = encryptPassword(password, salt)
        log("⑤ 提交表单（密码已按页面那套 AES-CBC 加密）")
        val form = buildList {
            add("username" to account)
            add("password" to encrypted)
            add("execution" to execution)
            add("_eventId" to "submit")
            add("captcha" to token)
            add("browserFingerprint" to fingerprint)
        }.joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }

        var response = request(
            SUBMIT,
            "POST",
            jar,
            mapOf(
                "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8",
                "Referer" to LOGIN,
            ),
            form.toByteArray(Charsets.UTF_8),
        )

        /*
         * 登录成功是 302 + ticket。返回 200 有两种情况：
         *  1. 账号密码错：页面里有 #error；
         *  2. 学校要求二级认证：CAS 在流程内部 forward 到企业微信动态码页，
         *     页面里是一张只有 execution / _eventId / code 三个字段的表单。
         * 第二种不能替用户读动态码（那是第二个独立秘密），但可以在用户填完后继续提交。
         */
        var codeRounds = 0
        while (true) {
            if (response.code in 200..299) {
                val html = String(response.body, Charsets.UTF_8)
                val codeForm = parseCodeForm(html)
                if (codeForm != null) {
                    if (requestCode == null) {
                        throw ApiException(false, "需要企业微信动态验证码，请手动登录", codeRequired = true)
                    }
                    if (codeRounds >= MAX_CODE_ROUNDS) {
                        throw ApiException(false, "企业微信动态验证码多次未通过，请手动登录", codeRequired = true)
                    }
                    codeRounds++
                    log("⑥ 需要企业微信动态验证码，等待手动输入（第 $codeRounds 次）")
                    val code = requestCode("企业微信动态验证码")?.trim().orEmpty()
                    if (code.isEmpty()) throw ApiException(false, "已取消自动登录")
                    response = request(
                        codeForm.action,
                        "POST",
                        jar,
                        mapOf(
                            "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8",
                            "Referer" to SUBMIT,
                        ),
                        codeForm.body(code),
                    )
                    continue
                }
                val message = ERROR.find(html)
                    ?.groupValues?.get(1)
                    ?.replace(Regex("<[^>]+>"), " ")
                    ?.replace("&nbsp;", " ")
                    ?.trim()
                throw ApiException(false, message?.takeIf { it.isNotBlank() } ?: "登录没通过（HTTP ${response.code}）")
            }
            if (response.code !in 300..399) {
                throw ApiException(false, "登录没通过（HTTP ${response.code}）")
            }
            break
        }

        var location = response.location
            ?: throw TicketLost("登录通过了，但没拿到 ticket")
        if (!location.contains("ticket=", ignoreCase = true)) {
            throw TicketLost("登录通过了，但没拿到 ticket")
        }
        location = URL(URL(SUBMIT), location).toString()

        log("⑥ 跟随 ticket 落到一校通首页")
        getFollowing(location, jar, log)

        var cookie = jar.header(ECARD)
        if (!cookie.contains("JSESSIONID")) {
            // 有些天数 ecard 的 302 只种了别的 cookie，再要一次首页
            runCatching { getFollowing("$ECARD/homesso/openHomePage", jar, log) }
            cookie = jar.header(ECARD)
        }
        if (!cookie.contains("JSESSIONID")) {
            throw ApiException(
                false,
                "登录通过了，但没拿到校园卡的会话（ecard 域 cookie：$cookie）",
            )
        }
        return Session(cookie)
    }

    /** 拿图 → 找缺口 → 校验；没过就换一张，最多 [MAX_SLIDER_TRIES] 张。 */
    private fun solveSlider(jar: CookieJar, log: (String) -> Unit): String {
        var lastError: String? = null
        repeat(MAX_SLIDER_TRIES) { attempt ->
            val generated = generate(jar)
            val offset = SliderCaptcha.offsetOf(generated.background, generated.template)
            if (offset < 0) {
                lastError = "滑块没能自动通过"
            } else {
                log("③ 看图找缺口：位移 ${offset}px")
                val token = check(jar, generated.id, offset)
                if (!token.isNullOrBlank()) return token
                lastError = "滑块没过"
                if (attempt + 1 < MAX_SLIDER_TRIES) log("这张没过（容差 ±10px），换一张重来")
            }
        }
        throw ApiException(false, lastError ?: "滑块没能自动通过，请改用网页登录")
    }

    private class Generated(
        val id: String,
        val background: android.graphics.Bitmap,
        val template: android.graphics.Bitmap,
    )

    private fun generate(jar: CookieJar): Generated {
        val response = request(
            GEN,
            "POST",
            jar,
            mapOf(
                "Referer" to LOGIN,
                "X-Requested-With" to "XMLHttpRequest",
                "Accept" to "application/json, text/plain, */*",
            ),
            ByteArray(0),
        )
        if (response.code !in 200..299) {
            throw ApiException(false, "验证码接口返回 HTTP ${response.code}")
        }
        val root = runCatching {
            json.parseToJsonElement(String(response.body, Charsets.UTF_8)).jsonObject
        }.getOrNull() ?: throw ApiException(false, "验证码接口返回了看不懂的内容")

        val id = (root["id"] as? JsonPrimitive)?.content
            ?: throw ApiException(false, "验证码接口没给 id")
        val captcha = when (val element = root["captcha"]) {
            is JsonObject -> element
            is JsonPrimitive -> runCatching { json.parseToJsonElement(element.content).jsonObject }.getOrNull()
            else -> null
        } ?: throw ApiException(false, "验证码接口没给图片")
        val background = decodeImage((captcha["backgroundImage"] as? JsonPrimitive)?.content)
            ?: throw ApiException(false, "验证码底图坏了")
        val template = decodeImage((captcha["templateImage"] as? JsonPrimitive)?.content)
            ?: throw ApiException(false, "验证码碎片图坏了")
        return Generated(id, background, template)
    }

    private fun check(jar: CookieJar, id: String, offset: Int): String? {
        val now = System.currentTimeMillis()
        val track = JsonArray(
            (0..19).map { i ->
                buildJsonObject {
                    put("x", offset * i / 19)
                    put("y", 0)
                    put("type", "move")
                }
            },
        )
        val body = buildJsonObject {
            put("id", id)
            put("data", buildJsonObject {
                put("bgImageWidth", 600)
                put("bgImageHeight", 360)
                put("sliderImageWidth", 110)
                put("sliderImageHeight", 360)
                put("startSlidingTime", now)
                put("endSlidingTime", now)
                put("trackList", track)
            })
        }.toString()

        val response = request(
            CHECK,
            "POST",
            jar,
            mapOf(
                "Content-Type" to "application/json;charset=UTF-8",
                "Referer" to LOGIN,
                "X-Requested-With" to "XMLHttpRequest",
                "Accept" to "application/json, text/plain, */*",
            ),
            body.toByteArray(Charsets.UTF_8),
        )
        if (response.code !in 200..299) return null
        val root = runCatching {
            json.parseToJsonElement(String(response.body, Charsets.UTF_8)).jsonObject
        }.getOrNull() ?: return null
        if ((root["code"] as? JsonPrimitive)?.content != "200") return null
        return (root["data"] as? JsonObject)
            ?.get("id")
            ?.let { (it as? JsonPrimitive)?.content }
            ?.takeIf { it.isNotBlank() }
    }

    /**
     * 解析二级认证页里的动态码表单。
     *
     * 只认同时满足两条的表单：有 `name="code"` 输入、且有 `execution` 字段。
     * 普通错误页（账号密码错）没有 code 输入，不会被误判成需要动态码。
     */
    private class CodeForm(val action: String, val fields: Map<String, String>) {
        fun body(code: String): ByteArray {
            val all = LinkedHashMap(fields).apply { put("code", code) }
            return all.entries.joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }
                .toByteArray(Charsets.UTF_8)
        }
    }

    private fun parseCodeForm(html: String): CodeForm? {
        val formRegex = Regex(
            """<form\b([^>]*)>(.*?)</form>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        for (match in formRegex.findAll(html)) {
            val body = match.groupValues[2]
            if (!CODE_FIELD.containsMatchIn(body)) continue
            val fields = inputs(body)
            if (fields["execution"].isNullOrEmpty()) continue
            val action = ACTION.find(match.groupValues[1])?.groupValues?.get(1).orEmpty()
            return CodeForm(
                action = if (action.isBlank()) SUBMIT else URL(URL(SUBMIT), action).toString(),
                fields = fields,
            )
        }
        // 兜底：页面结构被换行/嵌套拆坏、取不到 <form>，但 code + execution 确实在
        if (CODE_FIELD.containsMatchIn(html)) {
            val fields = inputs(html)
            if (!fields["execution"].isNullOrEmpty()) return CodeForm(SUBMIT, fields)
        }
        return null
    }

    private fun inputs(html: String): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        for (tag in INPUT_TAG.findAll(html)) {
            val text = tag.value
            val name = NAME.find(text)?.groupValues?.get(1) ?: continue
            if (name == "code") continue
            out[name] = VALUE.find(text)?.groupValues?.get(1).orEmpty()
        }
        return out
    }

    private fun decodeImage(dataUrl: String?): android.graphics.Bitmap? {
        if (dataUrl.isNullOrBlank()) return null
        val raw = dataUrl.substringAfter("base64,", dataUrl)
        return runCatching {
            val bytes = Base64.decode(raw, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    /** CAS 页面那套：key = salt（16 字节），IV 固定，PKCS5 + Base64。 */
    fun encryptPassword(password: String, salt: String): String {
        val key = salt.toByteArray(Charsets.UTF_8)
        require(key.size == 16) { "salt 不是 16 字节" }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "AES"),
            IvParameterSpec("1234567890abcdef".toByteArray(Charsets.UTF_8)),
        )
        return Base64.encodeToString(cipher.doFinal(password.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private class Response(
        val code: Int,
        val body: ByteArray,
        val location: String?,
    ) {
        val isRedirect: Boolean get() = code in 300..399
    }

    private fun getFollowing(start: String, jar: CookieJar, log: (String) -> Unit): Response {
        var url = start
        var hop = 0
        while (hop++ < 6) {
            val response = request(url, "GET", jar, mapOf("Referer" to LOGIN), null)
            if (!response.isRedirect) return response
            val next = response.location ?: return response
            url = URL(URL(url), next).toString()
            log("   → $url")
        }
        throw ApiException(false, "跳转次数太多，自动登录没完成")
    }

    private fun request(
        url: String,
        method: String,
        jar: CookieJar,
        headers: Map<String, String>,
        body: ByteArray?,
    ): Response {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                requestMethod = method
                setRequestProperty("User-Agent", UA)
                val cookie = jar.header(url)
                if (cookie.isNotEmpty()) setRequestProperty("Cookie", cookie)
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
                if (body != null) {
                    doOutput = true
                    setFixedLengthStreamingMode(body.size)
                    outputStream.use { it.write(body) }
                }
            }
            jar.absorb(url, conn)
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            return Response(code, bytes, conn.getHeaderField("Location"))
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            throw ApiException(false, "网络请求失败：${e.message ?: "连接中断"}")
        } finally {
            conn?.disconnect()
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    /**
     * 极简 cookie jar：按响应主机名分组（不猜 Domain 属性）。
     *
     * ids 和 ecard 是两个域，各自只管自己的 JSESSIONID；按主机名存最不容易串味。
     */
    private class CookieJar {
        private val byHost = mutableMapOf<String, MutableMap<String, String>>()

        fun absorb(url: String, conn: HttpURLConnection) {
            val host = URL(url).host.lowercase()
            val values = conn.headerFields
                .filterKeys { it?.equals("Set-Cookie", ignoreCase = true) == true }
                .values
                .flatten()
            for (raw in values) {
                val first = raw.substringBefore(';')
                val name = first.substringBefore('=', "").trim()
                if (name.isEmpty()) continue
                val value = first.substringAfter('=', "").trim()
                byHost.getOrPut(host) { mutableMapOf() }[name] = value
            }
        }

        fun header(url: String): String {
            val host = URL(url).host.lowercase()
            val cookies = byHost[host] ?: return ""
            return cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }
    }
}
