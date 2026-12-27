package com.luolit.app.core.data.card

import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitHttp
import com.luolit.app.core.model.CardTrade
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.LocalDate
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 校园卡个人消费/充值流水接口（`http://ecard.lit.edu.cn/selftrade/queryCardSelfTradeList`）。
 *
 * 与余额、澡堂复用同一套一校通会话（`cardCookie` 中的 `JSESSIONID` + 首页提取的 `openid`）。
 * 全程只读查询，不修改任何校园卡数据。
 */
object CardTradeService {

    const val API_LIST = "${CardApi.BASE}/selftrade/queryCardSelfTradeList"
    const val REFERER_BASE = "${CardApi.BASE}/selftrade/openQueryCardSelfTrade"
    const val DEFAULT_PAGE_SIZE = 500
    const val TRADE_TYPE_ALL = "-1"
    const val NETWORK_GATE_ERROR = "查询失败，请关闭校园网使用移动数据"

    private const val TAG = "CardTrade"
    private const val AUTH_ERROR = "校园卡登录已失效，请重新登录"
    private val ERROR_MSG_PARAM = Regex("""[?&]message=([^&#]+)""")
    private val JSON_MEDIA = "application/json; charset=UTF-8".toMediaType()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * 判断响应内容是否命中校园网出口的「请使用微信客户端访问」门禁。
     * 该限制与会话 cookie / openid 无关，不能归类为鉴权失效。
     */
    fun isNetworkGate(body: String): Boolean = body.contains("请使用微信客户端访问")

    /** 判断 3xx 重定向 Location 是否携带校园网门禁提示（含 URL 编码）。 */
    fun isNetworkGateLocation(location: String?): Boolean {
        if (location.isNullOrBlank()) return false
        if (isNetworkGate(location)) return true
        val decoded = runCatching { URLDecoder.decode(location, "UTF-8") }.getOrDefault("")
        if (isNetworkGate(decoded)) return true
        val rawMsg = ERROR_MSG_PARAM.find(location)?.groupValues?.get(1) ?: return false
        val decodedMsg = runCatching { URLDecoder.decode(rawMsg, "UTF-8") }.getOrDefault(rawMsg)
        return isNetworkGate(decodedMsg)
    }

    fun buildRequestBody(
        openId: String,
        beginDate: LocalDate,
        endDate: LocalDate,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        tradeType: String = TRADE_TYPE_ALL,
    ): JsonObject = buildJsonObject {
        put("beginDate", beginDate.toString())
        put("endDate", endDate.toString())
        put("openid", openId)
        put("pageSize", pageSize.toString())
        put("tradeType", tradeType)
    }

    /**
     * 拉取指定日期区间的校园卡流水。
     *
     * 会话过期（3xx 跳转 CAS / 响应含 CAS 主机 / 非 JSON / 资源受限）时抛出 `ApiException(auth = true)`，
     * 供上层 [com.luolit.app.data.campus.CardController] 走静默续签并自动重试。
     */
    fun fetch(
        cookie: String,
        openId: String,
        beginDate: LocalDate,
        endDate: LocalDate,
        pageSize: Int = DEFAULT_PAGE_SIZE,
    ): List<CardTrade> {
        if (!CardApi.hasSession(cookie) || openId.isBlank()) {
            throw ApiException(true, AUTH_ERROR)
        }
        val t0 = System.currentTimeMillis()
        val encodedOpenId = URLEncoder.encode(openId, "UTF-8")
        val url = "$API_LIST?openid=$encodedOpenId"
        val bodyText = buildRequestBody(openId, beginDate, endDate, pageSize).toString()
        val request = LitHttp.request(
            url = url,
            method = "POST",
            headers = mapOf(
                // 一校通部分接口在校园网下会拦截非微信 UA 并提示「请使用微信客户端访问」。
                "User-Agent" to CardApi.UA_WECHAT,
                "Cookie" to cookie,
                "Accept" to "application/json, text/javascript, */*; q=0.01",
                "X-Requested-With" to "XMLHttpRequest",
                "Origin" to CardApi.BASE,
                "Referer" to "$REFERER_BASE?openid=$encodedOpenId&displayflag=1&id=19",
            ),
            body = bodyText.toRequestBody(JSON_MEDIA),
        )
        val response = try {
            LitHttp.blocking(request)
        } catch (e: ApiException) {
            AuthLog.record(TAG, "fetch io-error=${e.message}")
            throw e
        }
        return response.use { resp ->
            val code = resp.code
            val ms = System.currentTimeMillis() - t0
            if (code in 300..399) {
                val rawLoc = resp.header("Location").orEmpty()
                val loc = AuthLog.sanitizeUrl(rawLoc)
                AuthLog.record(TAG, "fetch code=$code ms=$ms loc=$loc")
                if (isNetworkGateLocation(rawLoc)) {
                    throw ApiException(false, NETWORK_GATE_ERROR)
                }
                throw ApiException(true, AUTH_ERROR)
            }
            val raw = resp.body.string()
            if (isNetworkGate(raw)) {
                AuthLog.record(TAG, "fetch network-gate code=$code ms=$ms")
                throw ApiException(false, NETWORK_GATE_ERROR)
            }
            if (code >= 400) {
                AuthLog.record(TAG, "fetch code=$code ms=$ms")
                throw ApiException(false, "流水查询服务返回 HTTP $code")
            }
            val list = parse(raw)
            AuthLog.record(TAG, "fetch ok code=$code ms=$ms count=${list.size} range=$beginDate..$endDate")
            list
        }
    }

    /** 解析流水响应 JSON；按交易时间倒序返回。 */
    fun parse(rawJson: String): List<CardTrade> {
        if (rawJson.isBlank()) throw ApiException(false, "流水接口返回空内容")
        if (isNetworkGate(rawJson)) {
            throw ApiException(false, NETWORK_GATE_ERROR)
        }
        if (rawJson.contains(CardApi.CAS_HOST, ignoreCase = true)) {
            throw ApiException(true, AUTH_ERROR)
        }
        val root = runCatching { json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull()
            // 会话过期时一校通有时直接吐出 HTML 登录页
            ?: throw ApiException(true, AUTH_ERROR)
        val message = root.stringField("message")
        if (isNetworkGate(message)) {
            throw ApiException(false, NETWORK_GATE_ERROR)
        }
        if (message.contains("资源受限") || message.contains("登录")) {
            throw ApiException(true, AUTH_ERROR)
        }
        val successEl = root["success"] as? JsonPrimitive
        if (successEl != null && successEl.booleanOrNull == false) {
            throw ApiException(false, message.ifBlank { "获取消费流水失败" })
        }
        val arr = root["resultData"] as? JsonArray ?: return emptyList()
        val out = ArrayList<CardTrade>(arr.size)
        for (element in arr) {
            val item = element as? JsonObject ?: continue
            val rawAmt = item.stringField("txamt")
            val amount = rawAmt.toDoubleOrNull()?.takeIf { it in -1_000_000.0..1_000_000.0 } ?: continue
            val merchant = item.stringField("mername").ifBlank { "校园卡交易" }
            val time = item.stringField("txdate")
            out += CardTrade(
                merchant = merchant,
                amount = amount,
                amountText = formatAmount(amount),
                time = time,
            )
        }
        return out.sortedByDescending { it.time }
    }

    private fun JsonObject.stringField(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun formatAmount(amount: Double): String = when {
        amount > 0.0 -> String.format(Locale.US, "+%.2f", amount)
        amount < 0.0 -> String.format(Locale.US, "%.2f", amount)
        else -> "0.00"
    }
}
