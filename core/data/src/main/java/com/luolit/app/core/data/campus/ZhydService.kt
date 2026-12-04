package com.luolit.app.core.data.campus

import com.luolit.app.core.model.User
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.serialization.Serializable
import org.json.JSONArray
import org.json.JSONException
import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException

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
 * 所以这里只做电费页面拉取与解析（[fetch]、[fetchDailyHistory]）；CAS 静默换票由 [ZhydWebSession] 走无界面 WebView 完成。
 * 解析规则来自真实页面：标签后面紧跟一枚 `mui-badge` 徽标。
 */
object ZhydService {

    const val BASE = "http://zhyd.sec.lit.edu.cn"
    const val HOME = "$BASE/zhyd/"
    const val SYDL = "$BASE/zhyd/sydl/index"
    const val YDMX = "$BASE/zhyd/ydmx/index"
    const val ZZGD = "$BASE/zhyd/zzgd/index"
    const val ZZGD_PAY = "$BASE/zhyd/zzgd/pay"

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

    @Serializable
    data class PowerDevice(
        val roomId: String,
        val device: String = "",
        val buildName: String = "",
        val room: String = "",
        val syl: String = "",
        val xtbz: String = "null",
    )

    private val RECHARGE_INFO_LIST = Regex("""\bthis\.infoList\s*=\s*(?=\[)""")
    private val RECHARGE_AMOUNT = Regex("""\d+(\.\d{1,2})?""")

    fun parseRechargeDevices(html: String): List<PowerDevice> {
        val assignment = RECHARGE_INFO_LIST.find(html) ?: return emptyList()
        val start = assignment.range.last + 1
        var depth = 0
        var inString = false
        var escaped = false
        var end = start
        while (end < html.length) {
            val char = html[end++]
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
            } else {
                when (char) {
                    '"' -> inString = true
                    '[' -> depth++
                    ']' -> if (--depth == 0) break
                }
            }
        }
        if (depth != 0) return emptyList()
        val array = try {
            JSONArray(html.substring(start, end))
        } catch (_: JSONException) {
            return emptyList()
        }
        val devices = linkedMapOf<String, PowerDevice>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val roomId = when (val value = item.opt("roomId")) {
                is String -> value
                is Number -> value.toString()
                else -> continue
            }
            if (roomId.isBlank() || roomId in devices) continue
            fun text(name: String) = if (item.isNull(name)) "" else item.optString(name)
            devices[roomId] = PowerDevice(
                roomId = roomId,
                device = text("device"),
                buildName = text("buildName"),
                room = text("room"),
                syl = text("syl"),
                xtbz = if (item.isNull("XTBZ") || !item.has("XTBZ")) "null" else item.opt("XTBZ").toString(),
            )
        }
        return devices.values.toList()
    }

    /** 所有合法金额都能直接按数字字符判断正值，无需转成浮点数。 */
    fun validateRechargeAmount(raw: String): String? {
        val amount = raw.trim()
        return when {
            amount.isEmpty() -> "请输入充值金额"
            !RECHARGE_AMOUNT.matches(amount) -> "充值金额须为正数，最多保留两位小数"
            amount.none { it in '1'..'9' } -> "充值金额须大于 0 元"
            else -> null
        }
    }

    /** 规范化已通过 [validateRechargeAmount] 校验的金额。 */
    fun normalizeRechargeAmount(raw: String): String {
        val parts = raw.trim().split('.', limit = 2)
        val whole = parts[0].trimStart('0').ifEmpty { "0" }
        return if (parts.size == 2) "$whole.${parts[1]}" else whole
    }

    fun buildPayUrl(amount: String, roomId: String, xtbz: String = "null"): String {
        fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name())
        return "$ZZGD_PAY?orderAmount=${encode(amount)}&XTBZ=${encode(xtbz.ifEmpty { "null" })}&roomId=${encode(roomId)}"
    }

    fun fetchRechargeDevices(cookie: String): List<PowerDevice> {
        if (cookie.isBlank()) return emptyList()
        val response = request(ZZGD, cookie)
        val html = String(response.body, Charsets.UTF_8)
        if (response.code in 300..399 || response.code == 401 || response.code == 403 || html.contains(CAS_HOST)) {
            AuthLog.record("ZhydZzgd", "fetch auth code=${response.code}")
            throw ApiException(true, "电费登录已失效")
        }
        if (response.code !in 200..299) {
            AuthLog.record("ZhydZzgd", "fetch code=${response.code}")
            return emptyList()
        }
        val devices = parseRechargeDevices(html)
        AuthLog.record("ZhydZzgd", "fetch count=${devices.size}")
        return devices
    }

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
        if (response.code in 300..399 || response.code == 401 || response.code == 403) {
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

    /** 从 `/zhyd/ydmx/index` 页面解析每日耗电量列表（如 `2026/11/26 0:01:37` 实际结算 `2026-11-25` 用电量 + `<span class="mui-badge...">4.22</span>`）。 */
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

    /** 智慧用电在次日凌晨 00:00~00:10 结算前一日总用电量，因此记录日期统一减一天。 */
    private fun normalizeDate(raw: String): String? {
        val parts = raw.split('/', '-')
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        return runCatching { LocalDate.of(y, m, d).minusDays(1).format(DATE_OUT_FMT) }.getOrNull()
    }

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
            return Response(code, bytes, conn.getHeaderField("Location"))
        } catch (e: IOException) {
            throw ApiException(false, "网络请求失败：${e.message ?: "连接中断"}")
        } finally {
            conn?.disconnect()
        }
    }
}
