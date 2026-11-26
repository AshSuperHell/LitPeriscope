package com.luolit.app.data

import kotlinx.serialization.Serializable
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 寝室电费（智慧用电，`zhyd.sec.lit.edu.cn`）。
 *
 * 这个站点没有独立账号：它挂在统一身份认证后面，登录链路和一校通同一条 CAS ——
 * 用 WebView 登录过一次一校通之后，`ids.lit.edu.cn` 域下的会话仍然有效，
 * 拿它去访问电费首页就会自动换到一张 `?ticket=` 并种下电费域的 JSESSIONID。
 *
 * ```
 * GET  /zhyd/                            没有电费会话 → 302 到 ids 登录页
 * GET  ids/authserver/login?service=...  带 CAS 会话 → 302 回 /zhyd/?ticket=...
 * GET  /zhyd/?ticket=...                 种下 JSESSIONID
 * GET  /zhyd/sydl/index                  服务端渲染的电量页（不是 AJAX）
 * ```
 *
 * 所以这里只做两件事：[loginFromSso] 用统一身份的会话换一张电费会话，[fetch] 读电量。
 * 解析规则来自真实页面：标签后面紧跟一枚 `mui-badge` 徽标。
 */
object ZhydService {

    const val BASE = "http://zhyd.sec.lit.edu.cn"
    const val HOME = "$BASE/zhyd/"
    const val SYDL = "$BASE/zhyd/sydl/index"
    const val YDMX = "$BASE/zhyd/ydmx/index"

    /** 电费域名（cookie 按它分组）。 */
    const val HOST = "zhyd.sec.lit.edu.cn"

    /** CAS 主机：页面里出现它说明会话已经失效、被弹回登录页了。 */
    const val CAS_HOST = "ids.lit.edu.cn"

    private const val UA = CardApi.UA

    /** 一张电费卡上的实时数字。全部保留字符串：页面本来就是两位小数，不该过 Double 再格式化。 */
    data class PowerInfo(
        val building: String = "",
        val room: String = "",
        val kwh: String = "",
        val money: String = "",
        val subsidy: String = "",
        val subsidyMoney: String = "",
    )

    /**
     * 绑定楼栋 … 剩余补助金额，后面紧跟 `<span class="mui-badge …">值</span>`。
     *
     * 「剩余补助金额」放在「剩余补助」前面：回溯也能匹配，但长的写在前更直观。
     */
    private val BADGE = Regex(
        """(绑定楼栋|绑定房间|剩余电量|剩余金额|剩余补助金额|剩余补助)\s*<span[^>]*>([^<]*)</span>""",
    )

    /** 一条每日用电明细（来自 `/zhyd/ydmx/index`）。[date] 统一为 `yyyy-MM-dd`。 */
    @Serializable
    data class DailyUsage(
        val date: String,
        val kwh: Double,
    )

    private val DAILY_ROW = Regex(
        """<li[^>]*class=["'][^"']*mui-table-view-cell[^"']*["'][^>]*>\s*(\d{4}[/-]\d{1,2}[/-]\d{1,2})\s+\d{1,2}:\d{2}:\d{2}\s*<span[^>]*>([^<]*)</span>""",
        RegexOption.IGNORE_CASE,
    )
    private val DATE_OUT_FMT = DateTimeFormatter.ISO_LOCAL_DATE

    private val MENU_HREF = Regex("""href\s*=\s*["']([^"'#]+)["']""", RegexOption.IGNORE_CASE)

    /** 带已有会话读一次电量页。会话失效时抛 `auth = true`。 */
    fun fetch(cookie: String): PowerInfo {
        val t0 = System.currentTimeMillis()
        val response = request(SYDL, cookie)
        val ms = System.currentTimeMillis() - t0
        if (response.code in 300..399) {
            AuthLog.record(
                "ZhydService",
                "fetch code=${response.code} ms=$ms loc=${AuthLog.sanitizeUrl(response.location)} keys=${AuthLog.cookieKeys(cookie)}",
            )
            throw ApiException(true, "电费登录已失效")
        }
        if (response.code !in 200..299) {
            AuthLog.record("ZhydService", "fetch code=${response.code} ms=$ms")
            throw ApiException(false, "电费服务返回 HTTP ${response.code}")
        }
        val html = String(response.body, Charsets.UTF_8)
        // 服务端偶尔不 302、而是把登录页直接吐出来
        if (html.contains(CAS_HOST)) {
            AuthLog.record("ZhydService", "fetch cas-in-body code=${response.code} ms=$ms keys=${AuthLog.cookieKeys(cookie)}")
            throw ApiException(true, "电费登录已失效")
        }
        val info = parse(html)
        if (info == null) {
            AuthLog.record("ZhydService", "fetch parse-failed code=${response.code} ms=$ms len=${html.length}")
            throw ApiException(false, "没从这个页面读到电量")
        }
        val links = MENU_HREF.findAll(html)
            .map { it.groupValues[1].trim() }
            .filter { it.contains("zhyd", ignoreCase = true) || (!it.startsWith("http") && !it.endsWith(".css") && !it.endsWith(".js")) }
            .map { AuthLog.sanitizeUrl(it) }
            .distinct()
            .take(10)
            .joinToString(",")
        AuthLog.record("ZhydService", "fetch ok code=${response.code} ms=$ms links=[$links]")
        return info
    }

    /** 拉取 `/zhyd/ydmx/index` 每日用电明细，按日期倒序去重。失败或过期返回空列表，不打断主电量展示。 */
    fun fetchDailyHistory(cookie: String): List<DailyUsage> {
        if (cookie.isBlank()) return emptyList()
        val t0 = System.currentTimeMillis()
        val response = request(YDMX, cookie)
        val ms = System.currentTimeMillis() - t0
        if (response.code !in 200..299) {
            AuthLog.record("ZhydYdmx", "fetch code=${response.code} ms=$ms")
            return emptyList()
        }
        val html = String(response.body, Charsets.UTF_8)
        if (html.contains(CAS_HOST)) {
            AuthLog.record("ZhydYdmx", "fetch cas-in-body ms=$ms")
            return emptyList()
        }
        val records = parseDailyHistory(html)
        AuthLog.record("ZhydYdmx", "fetch ok count=${records.size} ms=$ms")
        return records
    }

    /** 从 `/zhyd/ydmx/index` 页面解析每日耗电量列表（如 `2026/11/26 0:01:37` + `<span class="mui-badge...">4.22</span>`）。 */
    fun parseDailyHistory(html: String): List<DailyUsage> {
        if (html.isBlank()) return emptyList()
        val byDate = linkedMapOf<String, Double>()
        for (match in DAILY_ROW.findAll(html)) {
            val rawDate = match.groupValues[1].trim()
            val rawKwh = match.groupValues[2].trim()
            val kwh = rawKwh.toDoubleOrNull() ?: continue
            if (!kwh.isFinite() || kwh < 0.0) continue
            val iso = normalizeDate(rawDate) ?: continue
            byDate.putIfAbsent(iso, kwh)
        }
        return byDate.entries
            .map { DailyUsage(date = it.key, kwh = it.value) }
            .sortedByDescending { it.date }
            .take(60)
    }

    private fun normalizeDate(raw: String): String? {
        val parts = raw.split('/', '-')
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        return runCatching { LocalDate.of(y, m, d).format(DATE_OUT_FMT) }.getOrNull()
    }

    /**
     * 用统一身份认证的 CAS 会话换一个电费会话。
     *
     * @param idsCookie `CookieManager.getCookie("http://ids.lit.edu.cn")`
     * @return 电费域的 cookie（形如 `JSESSIONID=...`）；CAS 会话也失效时返回 null。
     *
     * 整个过程只走重定向，不提交任何表单：CAS 认得 `ids` 域的会话，会把 ticket
     * 直接回给我们。停在 ids 主机（登录页）就说明会话没了。
     */
    fun loginFromSso(idsCookie: String): String? = CasSso.loginFromSso(
        homeUrl = HOME,
        targetHost = HOST,
        cookieScopeUrl = "http://$HOST/",
        idsCookie = idsCookie,
        userAgent = UA,
        logTag = "ZhydSso",
    )

    /** 从「剩余用电」页面里抠出楼栋 / 房间 / 电量 / 金额；抠不到电量返回 null。 */
    fun parse(html: String): PowerInfo? {
        val fields = BADGE.findAll(html).associate { match ->
            match.groupValues[1] to match.groupValues[2].trim()
        }
        val kwh = fields["剩余电量"] ?: return null
        return PowerInfo(
            building = fields["绑定楼栋"].orEmpty(),
            room = fields["绑定房间"].orEmpty(),
            kwh = kwh,
            money = fields["剩余金额"].orEmpty(),
            subsidy = fields["剩余补助"].orEmpty(),
            subsidyMoney = fields["剩余补助金额"].orEmpty(),
        )
    }

    private class Response(
        val code: Int,
        val body: ByteArray,
        val location: String?,
        val setCookies: List<String>,
    )

    private fun request(url: String, cookie: String): Response {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept", "text/html,application/xhtml+xml")
                if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            val cookies = conn.headerFields
                .filterKeys { it?.equals("Set-Cookie", ignoreCase = true) == true }
                .values
                .flatten()
            return Response(code, bytes, conn.getHeaderField("Location"), cookies)
        } catch (e: IOException) {
            throw ApiException(false, "网络请求失败：${e.message ?: "连接中断"}")
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * 极简 cookie jar：按主机分组，顺手把响应里的 Set-Cookie 收进来。
     *
     * 不能只把一段 cookie 串在所有请求上：ids 的会话发给电费域没有意义，
     * 电费域的 JSESSIONID 发回 ids 更是串味。按主机分开最不容易出错。
     */
    private class CookieJar {
        private val byHost = mutableMapOf<String, MutableMap<String, String>>()

        fun seed(host: String, cookie: String) {
            val values = byHost.getOrPut(host.lowercase()) { mutableMapOf() }
            cookie.split(';').forEach { part ->
                val name = part.substringBefore('=', "").trim()
                if (name.isNotEmpty()) values[name] = part.substringAfter('=', "").trim()
            }
        }

        fun absorb(url: String, lines: List<String>) {
            val values = byHost.getOrPut(URL(url).host.lowercase()) { mutableMapOf() }
            lines.forEach { line ->
                val first = line.substringBefore(';')
                val name = first.substringBefore('=', "").trim()
                if (name.isNotEmpty()) values[name] = first.substringAfter('=', "").trim()
            }
        }

        fun header(url: String): String {
            val values = byHost[URL(url).host.lowercase()] ?: return ""
            return values.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }
    }
}
