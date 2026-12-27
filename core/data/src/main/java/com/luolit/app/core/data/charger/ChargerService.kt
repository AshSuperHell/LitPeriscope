package com.luolit.app.core.data.charger

import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitHttp
import com.luolit.app.core.data.net.text
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 智慧充电家（`cdj.topwayzk.com`）的公开只读接口。
 *
 * 只调用无需登录的公开端点：
 *  - `GET /userapi/chargerstatus?ids=...` 批量实时插座状态
 *  - `GET /userapi/charger/{id}` 单个充电桩详情（含插座列表与计费规则）
 *
 * 站点 → 充电桩 ID 列表接口需要微信登录态，不在本 App 中调用；
 * 充电桩目录由 `assets/charger-catalog.json` 提供，实时状态仍每次从接口读取。
 */
object ChargerService {

    private const val BASE = "https://cdj.topwayzk.com"

    private val API_HEADERS = mapOf(
        "Accept" to "application/json",
        "X-Requested-With" to "XMLHttpRequest",
        "User-Agent" to "Mozilla/5.0 (Linux; Android 17; V2339FA) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Version/4.0 Chrome/156.0.8078.81 Mobile Safari/537.36 " +
            "XWEB/1560063 MicroMessenger/8.0.81 WeChat/arm64",
    )

    data class Status(
        val chargerId: Long,
        val chargerStatus: String,
        val portStatuses: List<String>,
    )

    data class Detail(
        val id: Long,
        val sn: String,
        val name: String,
        val stationId: Long,
        val stationName: String,
        val address: String,
        val lat: Double?,
        val lng: Double?,
        val portCount: Int,
        val portStatuses: List<String>,
        val chargerStatus: String,
        val priceLines: List<String>,
        val priceSummary: String,
        val serviceTel: String,
    )

    /**
     * 一次最多查 80 个 ID，避免 GET URL 在代理/服务端被截断。
     * 公开接口，不需要 Cookie。
     */
    suspend fun fetchStatuses(ids: List<Long>): Map<Long, Status> = withContext(Dispatchers.IO) {
        val result = LinkedHashMap<Long, Status>()
        if (ids.isEmpty()) return@withContext result
        ids.distinct().chunked(STATUS_CHUNK).forEach { chunk ->
            val url = "$BASE/userapi/chargerstatus?ids=" + chunk.joinToString(",")
            val body = LitHttp.text(LitHttp.request(url, headers = API_HEADERS))
            val array = runCatching { JSONArray(body) }.getOrElse {
                throw ApiException(false, "充电桩状态解析失败")
            }
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optLong("chargerId", 0L)
                if (id <= 0L) continue
                val status = item.text("chargerStatus")
                val portsArray = item.optJSONArray("allPortStatus")
                val ports = if (portsArray == null) {
                    emptyList()
                } else {
                    List(portsArray.length().coerceAtMost(MAX_PORTS)) { index -> portsArray.text(index) }
                }
                result[id] = Status(id, status, ports)
            }
        }
        result
    }

    suspend fun fetchCharger(id: Long): Detail = withContext(Dispatchers.IO) {
        val body = LitHttp.text(LitHttp.request("$BASE/userapi/charger/$id", headers = API_HEADERS))
        val root = runCatching { JSONObject(body) }.getOrElse {
            throw ApiException(false, "充电桩详情解析失败")
        }
        if (root.optBoolean("success", true) == false && root.has("errMsg")) {
            throw ApiException(false, root.text("errMsg").ifBlank { "读取充电桩失败" })
        }

        val portsArray = root.optJSONArray("ports")
        val portCount = (root.optInt("portCountA10", 0).coerceIn(0, MAX_PORTS) +
            root.optInt("portCountA16", 0).coerceIn(0, MAX_PORTS)).coerceAtMost(MAX_PORTS)
        val enabled = MutableList(portCount) { true }
        if (portsArray != null) {
            for (i in 0 until portsArray.length()) {
                val port = portsArray.optJSONObject(i) ?: continue
                val index = port.optInt("port", -1)
                if (index in enabled.indices) enabled[index] = port.optBoolean("enabled", true)
            }
        }

        val statusObject = root.optJSONObject("chargerStatus")
        val chargerStatus = statusObject?.text("chargerStatus").orEmpty()
        val rawStatuses = statusObject?.optJSONArray("allPortStatus")?.let { array ->
            List(array.length().coerceAtMost(MAX_PORTS)) { index -> array.text(index) }
        }.orEmpty()

        val total = maxOf(portCount, rawStatuses.size)
        val resolved = List(total) { index ->
            when {
                !enabled.getOrElse(index) { true } -> "DISABLED"
                chargerStatus == "OFFLINE" -> "OFFLINE"
                else -> rawStatuses.getOrNull(index)?.takeIf { it.isNotBlank() }
                    ?: if (chargerStatus == "ERROR") "ERROR" else "UNKNOWN"
            }
        }

        val location = root.optJSONObject("location")
        Detail(
            id = root.optLong("id", id),
            sn = root.text("sn"),
            name = root.text("name"),
            stationId = root.optLong("stationId", 0L),
            stationName = root.text("stationName"),
            address = location?.text("address").orEmpty(),
            lat = location?.coord("latitude", 90.0),
            lng = location?.coord("longitude", 180.0),
            portCount = total,
            portStatuses = resolved,
            chargerStatus = chargerStatus,
            priceLines = parsePriceLines(root.optJSONObject("priceStrategy")),
            priceSummary = parsePriceSummary(root.optJSONObject("priceStrategy")),
            serviceTel = root.text("serviceTel"),
        )
    }

    private fun parsePriceSummary(strategy: JSONObject?): String {
        if (strategy == null) return ""
        if (strategy.optBoolean("supportPowerPricing", false)) {
            val items = strategy.optJSONArray("powerRangeItems") ?: JSONArray()
            val prices = buildList {
                for (i in 0 until items.length()) {
                    val price = items.optJSONObject(i)?.optInt("price", 0) ?: 0
                    if (price > 0) add(price)
                }
            }
            prices.minOrNull()?.let { return "${yuan(it)} 元/小时起" }
        }
        if (strategy.optBoolean("supportTimePricing", false)) {
            val items = strategy.optJSONArray("timeRangeItems") ?: JSONArray()
            val prices = buildList {
                for (i in 0 until items.length()) {
                    val price = items.optJSONObject(i)?.optInt("price", 0) ?: 0
                    if (price > 0) add(price)
                }
            }
            prices.minOrNull()?.let { return "${yuan(it)} 元起" }
        }
        return ""
    }

    private fun parsePriceLines(strategy: JSONObject?): List<String> {
        if (strategy == null) return emptyList()
        val lines = mutableListOf<String>()
        if (strategy.optBoolean("supportPowerPricing", false)) {
            val items = strategy.optJSONArray("powerRangeItems") ?: JSONArray()
            var previous = 0
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val power = item.optInt("power", 0)
                val price = item.optInt("price", 0)
                if (power <= 0) continue
                lines += "${previous}-${power}W  ${yuan(price)} 元/小时"
                previous = power
            }
        }
        if (strategy.optBoolean("supportTimePricing", false)) {
            val items = strategy.optJSONArray("timeRangeItems") ?: JSONArray()
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val minutes = item.optInt("minutes", 0)
                val price = item.optInt("price", 0)
                if (minutes <= 0) continue
                val hours = if (minutes % 60 == 0) "${minutes / 60}" else String.format(Locale.US, "%.1f", minutes / 60.0)
                lines += "${yuan(price)} 元  ${hours} 小时"
            }
        }
        val energyPrice = strategy.optInt("energyPrice", 0)
        val servicePrice = strategy.optInt("servicePrice", 0)
        if (energyPrice > 0 || servicePrice > 0) {
            val parts = buildList {
                if (energyPrice > 0) add("电费 ${yuan(energyPrice)} 元/度")
                if (servicePrice > 0) add("服务费 ${yuan(servicePrice)} 元/度")
            }
            if (parts.isNotEmpty()) lines += parts.joinToString("  ")
        }
        return lines
    }

    private fun yuan(cents: Int): String {
        val value = cents / 100.0
        return if (cents % 100 == 0) (cents / 100).toString() else String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
    }

    private fun JSONObject.coord(key: String, limit: Double): Double? =
        text(key).toDoubleOrNull()?.takeIf { it in -limit..limit }

    private const val STATUS_CHUNK = 80
    private const val MAX_PORTS = 256
}
