package com.luolit.app.core.data.card

import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitHttp
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 校园卡账户状态查询（`ecard.lit.edu.cn/losscard/openCardReportLoss` 只读页面）。
 *
 * 页面无密码/验证码/加密，字段均为服务端只读渲染；解析出 `accstatusStr`
 * （「正常」/「挂失」）即可。只读查询，不包含挂失/解挂提交。
 */
object CardStatusService {

    const val PAGE_STATUS = "${CardApi.BASE}/losscard/openCardReportLoss"
    private const val TAG = "CardStatus"
    private const val AUTH_ERROR = "校园卡登录已失效，请重新登录"

    enum class CardAccountState {
        Normal,
        Lost,
        Unknown,
    }

    data class CardStatusPage(
        val idSerial: String,
        val userName: String,
        val statusText: String,
        val openId: String,
    ) {
        val state: CardAccountState
            get() = when {
                statusText.contains("挂失") -> CardAccountState.Lost
                statusText.contains("正常") -> CardAccountState.Normal
                else -> CardAccountState.Unknown
            }
    }

    private val INPUT_TAG = Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATTR_ID = Regex("""\bid\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val ATTR_NAME = Regex("""\bname\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val ATTR_VALUE = Regex("""\bvalue\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val FAIL_REASON = Regex("""失败原因\s*[:：]\s*(?:<[^>]+>\s*)*([^<]{1,80})""")
    private val ERROR_MSG_PARAM = Regex("""[?&]message=([^&#]+)""")

    fun fetchStatus(cookie: String, openId: String): CardStatusPage =
        fetchFormPage(cookie, openId, PAGE_STATUS, menuId = "6")

    fun parseFormPage(html: String): CardStatusPage {
        if (html.isBlank()) throw ApiException(false, "校园卡状态页面为空")
        if (isAuthFailureText(html)) throw ApiException(true, AUTH_ERROR)

        var idSerial = ""
        var userName = ""
        var statusText = ""
        var openId = ""

        for (match in INPUT_TAG.findAll(html)) {
            val tag = match.value
            val id = ATTR_ID.find(tag)?.groupValues?.get(1)?.trim().orEmpty()
            val name = ATTR_NAME.find(tag)?.groupValues?.get(1)?.trim().orEmpty()
            val value = ATTR_VALUE.find(tag)?.groupValues?.get(1)?.trim().orEmpty()
            when {
                id.equals("idserial", ignoreCase = true) || name.equals("idserial", ignoreCase = true) ->
                    if (idSerial.isBlank()) idSerial = value

                id.equals("username", ignoreCase = true) || name.equals("username", ignoreCase = true) ->
                    if (userName.isBlank()) userName = value

                id.equals("accstatusStr", ignoreCase = true) || name.equals("accstatusStr", ignoreCase = true) ->
                    if (statusText.isBlank()) statusText = value

                name.equals("openid", ignoreCase = true) ->
                    if (value.isNotBlank()) openId = value

                id.equals("openid", ignoreCase = true) ->
                    if (openId.isBlank() && value.isNotBlank()) openId = value
            }
        }

        if (statusText.isBlank()) {
            val reason = FAIL_REASON.find(html)?.groupValues?.get(1)?.trim().orEmpty()
            if (reason.isNotBlank()) {
                if (isAuthFailureText(reason)) throw ApiException(true, AUTH_ERROR)
                throw ApiException(false, reason)
            }
            throw ApiException(false, "未能读取到校园卡账户状态")
        }

        return CardStatusPage(
            idSerial = idSerial,
            userName = userName,
            statusText = statusText,
            openId = openId,
        )
    }

    private fun fetchFormPage(
        cookie: String,
        openId: String,
        pageUrl: String,
        menuId: String,
    ): CardStatusPage {
        if (!CardApi.hasSession(cookie) || openId.isBlank()) {
            throw ApiException(true, AUTH_ERROR)
        }
        val t0 = System.currentTimeMillis()
        val request = LitHttp.request(
            url = "$pageUrl?openid=${encode(openId)}&displayflag=1&id=$menuId",
            method = "GET",
            headers = mapOf(
                "User-Agent" to CardApi.UA,
                "Accept" to "text/html,application/xhtml+xml",
                "Referer" to CardApi.HOME,
                "Cookie" to cookie,
            ),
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
                val loc = resp.header("Location").orEmpty()
                AuthLog.record(TAG, "fetch code=$code ms=$ms loc=${AuthLog.sanitizeUrl(loc)}")
                if (loc.contains("/errorPage", ignoreCase = true)) {
                    val decoded = extractQueryMessage(loc)
                    if (isAuthFailureText(decoded)) throw ApiException(true, AUTH_ERROR)
                    throw ApiException(false, decoded.ifBlank { "未能读取校园卡状态" })
                }
                throw ApiException(true, AUTH_ERROR)
            }
            if (code == 401 || code == 403) {
                throw ApiException(true, AUTH_ERROR)
            }
            if (code !in 200..299) {
                throw ApiException(false, "校园卡状态服务返回 HTTP $code")
            }
            val parsed = parseFormPage(resp.body.string())
            AuthLog.record(TAG, "fetch ok menu=$menuId ms=$ms state=${parsed.state}")
            parsed
        }
    }

    private fun isAuthFailureText(text: String): Boolean =
        text.contains(CardApi.CAS_HOST, ignoreCase = true) ||
            text.contains("未认证的用户") ||
            text.contains("资源受限")

    private fun extractQueryMessage(location: String): String {
        val raw = ERROR_MSG_PARAM.find(location)?.groupValues?.get(1) ?: return ""
        return runCatching { URLDecoder.decode(raw, "UTF-8").trim() }.getOrDefault(raw)
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
