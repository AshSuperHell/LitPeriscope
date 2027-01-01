package com.openlit.litkoi.core.data.card

import com.openlit.litkoi.core.model.User
import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.core.data.net.ApiException
import com.openlit.litkoi.core.data.net.LitHttp
import com.openlit.litkoi.core.data.net.nonNullText
import com.openlit.litkoi.core.data.net.LitApi

object CardApi {

    const val HOST = "ecard.lit.edu.cn"
    const val BASE = "http://$HOST"

    const val HOME = "$BASE/homesso/openHomePage"

    const val CAS_HOST = "ids.lit.edu.cn"

    //不用系统 WebView 的 UA 是为了避免机型差异导致模板飘。
    const val UA = "Mozilla/5.0 (Linux; Android 14; 23127PN0CC) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"

    const val UA_WECHAT = "$UA MicroMessenger/8.0.50"

    data class CardInfo(
        val balance: String,
        val name: String = "",
        val cardNo: String = "",
        val department: String = "",
        val validUntil: String = "",
        val waterOpenId: String = "",
    )

    private val CARDBAL_TAG = Regex("""<input[^>]*id\s*=\s*["']cardbal["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val VALUE_ATTR = Regex("""value\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)

    private val BALANCE_TEXT = Regex("""余额\s*[:：]\s*[¥￥]?\s*(\d+(?:\.\d{1,2})?)""")

    private val NAME = Regex("""姓名\s*[:：]\s*([^<\s]{1,24})""")
    private val CARD_NO = Regex("""卡号\s*[:：]\s*([^<\s]{1,24})""")
    private val DEPT = Regex("""部门\s*[:：]\s*([^<\s]{1,24})""")
    private val VALID = Regex("""有效期\s*[:：]\s*(\d{4}-\d{1,2}-\d{1,2})""")
    private fun openIdParam(path: String) = Regex(
        """$path\?(?:[^"'<>\s#]*?(?:&amp;|&))?openid=([0-9A-Za-z]+)""",
        RegexOption.IGNORE_CASE,
    )

    private val OPENID_LINKS = listOf(
        openIdParam("/waterpage/waterHomePage"),
        openIdParam("/selftrade/openQueryCardSelfTrade"),
        openIdParam("/cardpay/openCardPay"),
        openIdParam("/home/openHomePage"),
    )
    private val OPENID_INPUT = Regex("""<input\b[^>]*\s+id\s*=\s*["']openid["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val OPENID_VALUE = Regex("""\s+value\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)

    fun extractWaterOpenId(html: String): String =
        OPENID_LINKS.firstNotNullOfOrNull { it.find(html)?.groupValues?.get(1) }
            ?: OPENID_INPUT.findAll(html).firstNotNullOfOrNull { tag ->
                OPENID_VALUE.find(tag.value)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
            }.orEmpty()

    fun parse(html: String): CardInfo? {
        val balance = balanceOf(html) ?: return null
        return CardInfo(
            balance = balance,
            name = field(NAME, html),
            cardNo = field(CARD_NO, html),
            department = field(DEPT, html),
            validUntil = field(VALID, html),
            waterOpenId = extractWaterOpenId(html),
        )
    }

    private fun balanceOf(html: String): String? {
        val tag = CARDBAL_TAG.find(html)?.value
        val raw = tag?.let { VALUE_ATTR.find(it)?.groupValues?.get(1) }
            ?: BALANCE_TEXT.find(html)?.groupValues?.get(1)
            ?: return null
        val value = raw.trim().toDoubleOrNull()?.takeIf { it in -1_000_000.0..1_000_000.0 } ?: return null
        return String.format(java.util.Locale.US, "%.2f", value)
    }

    private fun field(regex: Regex, html: String): String =
        regex.find(html)?.groupValues?.get(1).nonNullText()

    //不能用「URL 里有 homesso」单独判：CAS 的 service 参数里就带着这个串，停在登录页时 URL 同样含有它，必须先把 CAS 主机排掉。
    fun isLoggedInUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        if (url.contains(CAS_HOST)) return false
        return url.contains("/homesso/")
    }

    fun hasSession(cookie: String?): Boolean = cookie?.contains("JSESSIONID") == true
}

object CardService {

    fun fetch(cookie: String): CardApi.CardInfo {
        val t0 = System.currentTimeMillis()
        val request = LitHttp.request(
            url = CardApi.HOME,
            method = "GET",
            headers = mapOf(
                "User-Agent" to CardApi.UA,
                "Cookie" to cookie,
                "Accept" to "text/html,application/xhtml+xml",
            ),
        )
        val response = try {
            LitHttp.blocking(request)
        } catch (e: ApiException) {
            AuthLog.record("CardService", "fetch io-error=${e.message}")
            throw e
        }
        return response.use { resp ->
            val code = resp.code
            val ms = System.currentTimeMillis() - t0
            if (code in 300..399) {
                val loc = AuthLog.sanitizeUrl(resp.header("Location"))
                AuthLog.record("CardService", "fetch code=$code ms=$ms loc=$loc keys=${AuthLog.cookieKeys(cookie)}")
                throw ApiException(true, "校园卡登录已失效，请重新绑定")
            }
            if (code >= 400) {
                AuthLog.record("CardService", "fetch code=$code ms=$ms")
                throw ApiException(false, "校园卡服务返回 HTTP $code")
            }
            val html = resp.body.string()
            if (html.isBlank()) {
                AuthLog.record("CardService", "fetch empty body code=$code ms=$ms")
                throw ApiException(false, "校园卡服务返回空页面")
            }
            if (html.contains(CardApi.CAS_HOST)) {
                AuthLog.record("CardService", "fetch cas-in-body code=$code ms=$ms keys=${AuthLog.cookieKeys(cookie)}")
                throw ApiException(true, "校园卡登录已失效，请重新绑定")
            }
            val parsed = CardApi.parse(html)
            if (parsed == null) {
                AuthLog.record("CardService", "fetch parse-failed code=$code ms=$ms len=${html.length}")
                throw ApiException(false, "没从这个页面读到余额")
            }
            AuthLog.record("CardService", "fetch ok code=$code ms=$ms")
            parsed
        }
    }
}
