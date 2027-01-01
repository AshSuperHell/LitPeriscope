package com.openlit.litkoi.core.data.card

import com.openlit.litkoi.core.model.User
import java.io.IOException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import org.json.JSONException
import org.json.JSONObject
import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.core.data.net.ApiException
import com.openlit.litkoi.core.data.net.LitHttp

object CardRechargeService {
    const val MIN_AMOUNT = 10
    const val MAX_AMOUNT = 500
    const val PAY_WAY_ABC = "2"
    const val TRADE_TYPE_JSAPI = "JSAPI"
    const val API_ABC_RECHARGE = "${CardApi.BASE}/abcpay/transferFromAbc2Card"

    private const val TAG = "CardRecharge"
    private const val AUTH_ERROR = "校园卡登录已失效，请重新登录"

    data class RechargeResult(val ok: Boolean, val webUrl: String = "", val message: String = "")

    fun validateAmount(amount: Int): String? =
        if (amount in MIN_AMOUNT..MAX_AMOUNT) null else "充值金额须为 $MIN_AMOUNT–$MAX_AMOUNT 元整数"

    fun buildRequestBody(amount: Int, openId: String, cardNo: String): JSONObject = JSONObject()
        .put("txamt", amount.toString())
        .put("payWay", PAY_WAY_ABC)
        .put("openid", openId)
        .put("idserial", cardNo)
        .put("tradetype", TRADE_TYPE_JSAPI)

    fun parseAbcResponse(rawJson: String): RechargeResult {
        if (rawJson.contains(CardApi.CAS_HOST, ignoreCase = true)) throw ApiException(true, AUTH_ERROR)
        val root = try {
            JSONObject(rawJson)
        } catch (_: JSONException) {
            throw ApiException(true, AUTH_ERROR)
        }
        val message = (root.opt("message") as? String).orEmpty().trim()
        if (message.contains("资源受限")) throw ApiException(true, AUTH_ERROR)
        if (!root.optBoolean("success")) {
            return RechargeResult(ok = false, message = message.ifBlank { "校园卡充值下单失败" })
        }

        val rawData = root.opt("resultData")
        val directUrl = (rawData as? String)?.trim()?.takeIf { looksLikeUrl(it) }
        val data = when (rawData) {
            is JSONObject -> rawData
            is String -> runCatching { JSONObject(rawData) }.getOrNull()
            else -> null
        }
        val nested = data?.optJSONObject("data")
        val url = directUrl
            ?: extractUrl(data)
            ?: extractUrl(nested)
            ?: ""
        if (url.isBlank()) {
            val innerMsg = extractMessage(data).ifBlank { extractMessage(nested) }.ifBlank { message }
            val diag = buildDiagnostic(root, rawData, data, nested)
            AuthLog.record(TAG, "missing-url $diag")
            return RechargeResult(
                ok = false,
                message = if (innerMsg.isNotBlank()) "充值下单失败：$innerMsg" else "充值接口未返回支付链接",
            )
        }
        val resolved = runCatching { URI.create("${CardApi.BASE}/").resolve(url).toString() }.getOrNull()
            ?: return RechargeResult(ok = false, message = "充值接口返回的支付链接无效")
        if (!isAllowedPaymentUrl(resolved)) {
            return RechargeResult(ok = false, message = "充值接口返回了未经允许的支付链接")
        }
        return RechargeResult(ok = true, webUrl = resolved)
    }

    fun isAllowedPaymentUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (uri.userInfo != null) return false
        return when (uri.scheme?.lowercase(Locale.ROOT)) {
            "http" -> host == CardApi.HOST && (uri.port == -1 || uri.port == 80)
            "https" -> (host == CardApi.HOST || isBankHost(host)) && (uri.port == -1 || uri.port == 443)
            else -> false
        }
    }

    fun isBankHost(host: String?): Boolean {
        val name = host?.lowercase(Locale.ROOT) ?: return false
        return name == "abchina.com" || name.endsWith(".abchina.com") ||
            name == "abchina.com.cn" || name.endsWith(".abchina.com.cn")
    }

    private fun looksLikeUrl(value: String): Boolean =
        value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true) ||
            value.startsWith("/") ||
            value.contains("://")

    private fun extractUrl(obj: JSONObject?): String? {
        if (obj == null) return null
        val preferredKeys = listOf("webUrl", "weburl", "payUrl", "payurl", "url", "urlcode", "mweb_url", "redirectUrl")
        for (key in preferredKeys) {
            val v = (obj.opt(key) as? String)?.trim()
            if (!v.isNullOrBlank()) return v
        }
        return null
    }

    private fun extractMessage(obj: JSONObject?): String {
        if (obj == null) return ""
        val keys = listOf("message", "msg", "errMsg", "errorMsg", "returnMsg", "ReturnMessage", "ErrorMessage")
        for (key in keys) {
            val v = (obj.opt(key) as? String)?.trim()
            if (!v.isNullOrBlank()) return v
        }
        return ""
    }

    private fun buildDiagnostic(root: JSONObject, rawData: Any?, data: JSONObject?, nested: JSONObject?): String {
        val rootKeys = root.keys().asSequence().toList().joinToString(",")
        val dataType = rawData?.javaClass?.simpleName ?: "null"
        val dataKeys = data?.keys()?.asSequence()?.toList()?.joinToString(",") ?: "none"
        val nestedKeys = nested?.keys()?.asSequence()?.toList()?.joinToString(",") ?: "none"
        val codes = listOfNotNull(
            root.opt("code")?.toString()?.takeIf { it != "null" && it.isNotBlank() }?.let { "code=$it" },
            data?.opt("code")?.toString()?.takeIf { it != "null" && it.isNotBlank() }?.let { "dcode=$it" },
            data?.opt("result")?.toString()?.takeIf { it != "null" && it.isNotBlank() }?.let { "dres=$it" },
            data?.opt("ReturnCode")?.toString()?.takeIf { it != "null" && it.isNotBlank() }?.let { "rc=$it" },
            data?.opt("status")?.toString()?.takeIf { it != "null" && it.isNotBlank() }?.let { "st=$it" },
        ).joinToString(" ")
        val msg = AuthLog.sanitizeMessage(
            extractMessage(data).ifBlank { extractMessage(nested) }.ifBlank { (root.opt("message") as? String).orEmpty() },
        )
        return "rkeys=[$rootKeys] dtype=$dataType dkeys=[$dataKeys] nkeys=[$nestedKeys] $codes msg=$msg"
    }

    fun createAbcOrder(cookie: String, openId: String, cardNo: String, amount: Int): String {
        validateAmount(amount)?.let { throw ApiException(false, it) }
        if (!CardApi.hasSession(cookie)) throw ApiException(true, AUTH_ERROR)
        if (openId.isBlank() || cardNo.isBlank()) throw ApiException(false, "校园卡信息不完整，请刷新余额后重试")

        val startedAt = System.currentTimeMillis()
        val encodedOpenId = URLEncoder.encode(openId, "UTF-8")
        val request = LitHttp.request(
            url = "$API_ABC_RECHARGE?openid=$encodedOpenId",
            method = "POST",
            body = LitHttp.json(buildRequestBody(amount, openId, cardNo).toString()),
            headers = mapOf(
                "User-Agent" to "${CardApi.UA} MicroMessenger/8.0.50",
                "Accept" to "application/json, text/plain, */*",
                "X-Requested-With" to "XMLHttpRequest",
                "Origin" to CardApi.BASE,
                "Referer" to "${CardApi.BASE}/cardpay/openCardPay?openid=$encodedOpenId&displayflag=1&id=10",
                "Cookie" to cookie,
            ),
        )
        val response = try {
            LitHttp.blocking(request)
        } catch (e: ApiException) {
            AuthLog.record(TAG, "post failed auth=${e.auth}")
            throw e
        }
        return response.use { resp ->
            val code = resp.code
            val noAuth = resp.header("Noauthentication").equals("true", ignoreCase = true)
            AuthLog.record(TAG, "post code=$code noauth=$noAuth ms=${System.currentTimeMillis() - startedAt}")
            if (code in 300..399 || code == 401 || code == 403 || noAuth) throw ApiException(true, AUTH_ERROR)
            if (code !in 200..299) throw ApiException(false, "校园卡充值服务返回 HTTP $code")

            val result = parseAbcResponse(resp.body.string())
            if (!result.ok) throw ApiException(false, result.message)
            result.webUrl
        }
    }
}
