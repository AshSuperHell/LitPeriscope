package com.luolit.app.core.data.card

import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitHttp
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 校园卡挂失与解挂服务（`ecard.lit.edu.cn/losscard`）。
 *
 * 协议来自实抓的 `/losscard/openCardReportLoss`、`/losscard/openCardsolutionHang` HTML 表单
 * 与 `/js/card/cardLoss.js`：两个页面均无密码/验证码/加密，字段全部服务端只读渲染，
 * 直接以 `application/x-www-form-urlencoded` 提交表单即可。
 */
object CardLossService {

    const val PAGE_REPORT_LOSS = "${CardApi.BASE}/losscard/openCardReportLoss"
    const val API_REPORT_LOSS = "${CardApi.BASE}/losscard/cardReportLoss"
    const val PAGE_UNHANG = "${CardApi.BASE}/losscard/openCardsolutionHang"
    const val API_UNHANG = "${CardApi.BASE}/losscard/CardsolutionHang"

    private const val TAG = "CardLoss"
    private const val AUTH_ERROR = "校园卡登录已失效，请重新登录"

    enum class CardAccountState {
        Normal,
        Lost,
        Unknown,
    }

    data class CardLossPage(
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

    data class CardLossResult(
        val ok: Boolean,
        val statusText: String = "",
        val message: String = "",
    )

    private val INPUT_TAG = Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATTR_ID = Regex("""\bid\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val ATTR_NAME = Regex("""\bname\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val ATTR_VALUE = Regex("""\bvalue\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val FAIL_REASON = Regex("""失败原因\s*[:：]\s*(?:<[^>]+>\s*)*([^<]{1,80})""")
    private val ERROR_MSG_PARAM = Regex("""[?&]message=([^&#]+)""")
    private val HTML_TAG = Regex("""<[^>]+>""")

    fun fetchStatus(cookie: String, openId: String): CardLossPage =
        fetchFormPage(cookie, openId, PAGE_REPORT_LOSS, menuId = "6")

    fun reportLoss(cookie: String, openId: String): CardLossResult {
        val page = fetchFormPage(cookie, openId, PAGE_REPORT_LOSS, menuId = "6")
        if (page.state == CardAccountState.Lost) {
            return CardLossResult(
                ok = true,
                statusText = page.statusText.ifBlank { "挂失" },
                message = "卡片当前已处于挂失状态",
            )
        }
        return submitForm(
            cookie = cookie,
            fallbackOpenId = openId,
            page = page,
            actionUrl = API_REPORT_LOSS,
            refererUrl = "$PAGE_REPORT_LOSS?openid=${encode(openId)}&displayflag=1&id=6",
            isLoss = true,
        )
    }

    fun cancelLoss(cookie: String, openId: String): CardLossResult {
        val page = fetchFormPage(cookie, openId, PAGE_UNHANG, menuId = "7")
        if (page.state == CardAccountState.Normal) {
            return CardLossResult(
                ok = true,
                statusText = page.statusText.ifBlank { "正常" },
                message = "卡片当前状态正常，无需解挂",
            )
        }
        return submitForm(
            cookie = cookie,
            fallbackOpenId = openId,
            page = page,
            actionUrl = API_UNHANG,
            refererUrl = "$PAGE_UNHANG?openid=${encode(openId)}&displayflag=1&id=7",
            isLoss = false,
        )
    }

    fun parseFormPage(html: String): CardLossPage {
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

        return CardLossPage(
            idSerial = idSerial,
            userName = userName,
            statusText = statusText,
            openId = openId,
        )
    }

    /**
     * 解析挂失 / 解挂表单提交响应。
     * 返回 `Pair(outcome, message)`，其中 `outcome == null` 表示无法仅凭响应体下结论，需要回查状态。
     */
    fun parseSubmitResponse(
        code: Int,
        location: String?,
        body: String,
        isLoss: Boolean,
    ): Pair<Boolean?, String> {
        val label = if (isLoss) "挂失" else "解挂"
        if (code in 300..399) {
            val loc = location.orEmpty()
            if (loc.contains(CardApi.CAS_HOST, ignoreCase = true)) {
                throw ApiException(true, AUTH_ERROR)
            }
            if (loc.contains("/errorPage", ignoreCase = true)) {
                val decoded = extractQueryMessage(loc)
                if (isAuthFailureText(decoded)) throw ApiException(true, AUTH_ERROR)
                return false to decoded.ifBlank { "${label}失败" }
            }
            return null to ""
        }
        if (code == 401 || code == 403) throw ApiException(true, AUTH_ERROR)
        if (code !in 200..299) return false to "${label}服务返回 HTTP $code"

        if (isAuthFailureText(body)) throw ApiException(true, AUTH_ERROR)

        val plain = HTML_TAG.replace(body, " ").replace(Regex("""\s+"""), " ").trim()
        return when {
            plain.contains("${label}成功") || plain.contains("操作成功") -> true to "卡片${label}成功"
            plain.contains("CORE50010") || plain.contains("此卡已挂失") -> false to "此卡已挂失"
            plain.contains("CORE20020") || plain.contains("账户需要先挂失") -> false to "账户需要先挂失才能解挂"
            plain.contains("CORE20004") || plain.contains("账户不存在") -> false to "账户不存在"
            plain.contains("CORE20005") || plain.contains("账户状态异常") -> false to "账户状态异常"
            plain.contains("${label}失败") -> false to "${label}失败"
            plain.contains("失败原因") -> {
                val reason = FAIL_REASON.find(body)?.groupValues?.get(1)?.trim().orEmpty()
                if (isAuthFailureText(reason)) throw ApiException(true, AUTH_ERROR)
                false to reason.ifBlank { "${label}失败" }
            }
            else -> null to ""
        }
    }

    private fun fetchFormPage(
        cookie: String,
        openId: String,
        pageUrl: String,
        menuId: String,
    ): CardLossPage {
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

    private fun submitForm(
        cookie: String,
        fallbackOpenId: String,
        page: CardLossPage,
        actionUrl: String,
        refererUrl: String,
        isLoss: Boolean,
    ): CardLossResult {
        val label = if (isLoss) "挂失" else "解挂"
        val submitOpenId = page.openId.ifBlank { fallbackOpenId }
        val formBody = LitHttp.form(
            mapOf(
                "idserial" to page.idSerial,
                "username" to page.userName,
                "accstatusStr" to page.statusText,
                "openid" to submitOpenId,
            ),
        )
        val t0 = System.currentTimeMillis()
        val request = LitHttp.request(
            url = actionUrl,
            method = "POST",
            body = formBody,
            headers = mapOf(
                "User-Agent" to CardApi.UA,
                "Accept" to "text/html,application/xhtml+xml",
                "Origin" to CardApi.BASE,
                "Referer" to refererUrl,
                "Cookie" to cookie,
            ),
        )
        val response = try {
            LitHttp.blocking(request)
        } catch (e: ApiException) {
            AuthLog.record(TAG, "submit isLoss=$isLoss io-error=${e.message}")
            throw e
        }
        val (outcome, parsedMsg) = response.use { resp ->
            val code = resp.code
            val loc = resp.header("Location")
            val body = if (code in 200..299) resp.body.string() else ""
            AuthLog.record(TAG, "submit isLoss=$isLoss code=$code ms=${System.currentTimeMillis() - t0}")
            parseSubmitResponse(code, loc, body, isLoss)
        }
        if (outcome == false) {
            return CardLossResult(ok = false, statusText = page.statusText, message = parsedMsg)
        }

        // 回查一次权威状态，确认服务端真的已经更新成功
        val latest = runCatching { fetchStatus(cookie, submitOpenId) }.getOrNull()
        val targetState = if (isLoss) CardAccountState.Lost else CardAccountState.Normal
        return when {
            latest != null && latest.state == targetState -> CardLossResult(
                ok = true,
                statusText = latest.statusText,
                message = "卡片${label}成功",
            )
            outcome == true -> CardLossResult(
                ok = true,
                statusText = latest?.statusText ?: if (isLoss) "挂失" else "正常",
                message = parsedMsg.ifBlank { "卡片${label}成功" },
            )
            latest != null -> CardLossResult(
                ok = false,
                statusText = latest.statusText,
                message = "${label}未生效，当前状态：${latest.statusText}",
            )
            else -> CardLossResult(
                ok = false,
                statusText = page.statusText,
                message = "未确认${label}结果，请刷新卡状态查看",
            )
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
