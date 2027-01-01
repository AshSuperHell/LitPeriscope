package com.openlit.litkoi.core.data.campus

import com.openlit.litkoi.core.model.User
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.serialization.Serializable
import org.json.JSONArray
import org.json.JSONException
import com.openlit.litkoi.core.data.card.CardApi
import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.core.data.net.ApiException
import com.openlit.litkoi.core.data.net.LitHttp
import com.openlit.litkoi.core.data.net.nonNullText
import com.openlit.litkoi.core.data.net.text

//电费页是服务端渲染页面，不是 AJAX；这里只做拉取与解析，CAS 换票由 ZhydWebSession 走无界面 WebView。
object ZhydService {

    const val BASE = "http://zhyd.sec.lit.edu.cn"
    const val HOME = "$BASE/zhyd/"
    const val SYDL = "$BASE/zhyd/sydl/index"
    const val YDMX = "$BASE/zhyd/ydmx/index"
    const val ZZGD = "$BASE/zhyd/zzgd/index"
    const val ZZGD_PAY = "$BASE/zhyd/zzgd/pay"

    const val HOST = "zhyd.sec.lit.edu.cn"

    const val CAS_HOST = "ids.lit.edu.cn"

    private const val UA = CardApi.UA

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
        val xtbz: String = "",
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
            fun text(name: String) = item.text(name)
            devices[roomId] = PowerDevice(
                roomId = roomId,
                device = text("device"),
                buildName = text("buildName"),
                room = text("room"),
                syl = text("syl"),
                xtbz = item.text("XTBZ"),
            )
        }
        return devices.values.toList()
    }

    fun validateRechargeAmount(raw: String): String? {
        val amount = raw.trim()
        return when {
            amount.isEmpty() -> "请输入充值金额"
            !RECHARGE_AMOUNT.matches(amount) -> "充值金额须为正数，最多保留两位小数"
            amount.none { it in '1'..'9' } -> "充值金额须大于 0 元"
            else -> null
        }
    }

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

    private val BADGE = Regex(
        """(绑定楼栋|绑定房间|剩余电量|剩余金额|剩余补助金额|剩余补助)\s*<span[^>]*>([^<]*)</span>""",
    )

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

    fun parseDailyHistory(html: String): List<DailyUsage> {
        if (html.isBlank()) return emptyList()
        val byDate = linkedMapOf<String, Double>()
        for (match in DAILY_ROW.findAll(html)) {
            val rawDate = match.groupValues[1].trim()
            val rawKwh = match.groupValues[2].trim()
            val kwh = rawKwh.toDoubleOrNull()?.takeIf { it in 0.0..1_000_000.0 } ?: continue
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
        return runCatching { LocalDate.of(y, m, d).minusDays(1).format(DATE_OUT_FMT) }.getOrNull()
    }

    fun parse(html: String): PowerInfo? {
        val fields = BADGE.findAll(html).associate { match ->
            match.groupValues[1] to match.groupValues[2].trim()
        }
        val kwh = fields["剩余电量"].nonNullText()
        if (kwh.toDoubleOrNull()?.let { it in -1_000_000.0..1_000_000.0 } != true) return null
        return PowerInfo(
            building = fields["绑定楼栋"].nonNullText(),
            room = fields["绑定房间"].nonNullText(),
            kwh = kwh,
            money = fields["剩余金额"].nonNullText(),
            subsidy = fields["剩余补助"].nonNullText(),
            subsidyMoney = fields["剩余补助金额"].nonNullText(),
        )
    }

    private class Response(
        val code: Int,
        val body: ByteArray,
        val location: String?,
    )

    private fun request(url: String, cookie: String): Response {
        val headers = buildMap {
            put("User-Agent", UA)
            put("Accept", "text/html,application/xhtml+xml")
            if (cookie.isNotBlank()) put("Cookie", cookie)
        }
        return LitHttp.blocking(LitHttp.request(url, "GET", null, headers)).use { response ->
            Response(response.code, response.body.bytes(), response.header("Location"))
        }
    }
}
