package com.luolit.app.core.data.card

import com.luolit.app.core.model.User
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitApi

/**
 * 校园卡（一校通）余额接口。
 *
 * 链路是这样的：
 *
 * ```
 * http://ecard.lit.edu.cn/homesso/openHomePage
 *   → 302 http://ids.lit.edu.cn/authserver/login?service=...   （未登录）
 *   → 登录成功回到 homesso，页面里直接渲染余额
 * ```
 *
 * **登录只能用 WebView**：CAS 登录页带验证码和设备指纹，没有纯接口的走法。
 * 但「登录之后」完全用不着 WebView —— 实测只要带上 `ecard` 域下的 JSESSIONID
 * 直接 GET 首页，返回的就是带余额的完整 HTML（服务端渲染，不是前端画的）：
 *
 * ```html
 * <input id="cardbal" type="hidden" value="10.62">
 * <span name="showbalanceid">余额：10.62  元</span>
 * ```
 *
 * 所以分工是：[com.luolit.app.login.CardLoginActivity] 只负责拿 cookie，余额在这里解析。
 * 好处是刷新不用再开网页，解析规则也能单测。
 */
object CardApi {

    const val BASE = "http://ecard.lit.edu.cn"

    /** 登录后落到的余额页。未登录时访问它会自己 302 到 CAS。 */
    const val HOME = "$BASE/homesso/openHomePage"

    /** CAS 主机名，用来判断「还停在登录页」而不是「已经进来了」。 */
    const val CAS_HOST = "ids.lit.edu.cn"

    /**
     * 移动版 UA。
     *
     * 这套一校通 H5 会按 UA 出不同模板；用桌面 UA 拿到的是另一份页面。
     * 不用系统 WebView 的 UA 是为了避免机型差异导致模板飘。
     */
    const val UA = "Mozilla/5.0 (Linux; Android 14; 23127PN0CC) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"

    /** 一张卡的实时信息。金额保留字符串：显示要原样带两位小数，不该过 Double 的格式化。 */
    data class CardInfo(
        val balance: String,
        val name: String = "",
        val cardNo: String = "",
        val department: String = "",
        val validUntil: String = "",
        val waterOpenId: String = "",
    )

    /**
     * 余额的**主**取值点：隐藏域 `#cardbal`。
     *
     * 比抓可见文字稳得多 —— 可见文字是「余额：10.62  元」，中间还夹着全角冒号和两个空格，
     * 学校改一次排版就废；`id="cardbal"` 是页面 JS 自己用来刷新的钩子，改它等于改功能。
     */
    private val CARDBAL_TAG = Regex("""<input[^>]*id\s*=\s*["']cardbal["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val VALUE_ATTR = Regex("""value\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)

    /** 兜底：隐藏域没了就抓可见文字。 */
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

    /**
     * 从首页 HTML 里抠出余额与卡信息，抠不到返回 null。
     *
     * 到处 `\s*` 是因为模板里的冒号有全角有半角、冒号后面还有不确定的空格；
     * `[^<\s]` 收字段是为了让「姓名：李小明</span>」这种直接把值截到标签前，
     * 不用去猜值里有没有空格。
     */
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
        // 统一成两位小数：服务端有时给「10.6」，界面上要和「10.62」对齐
        val value = raw.trim().toDoubleOrNull() ?: return null
        return String.format(java.util.Locale.US, "%.2f", value)
    }

    private fun field(regex: Regex, html: String): String =
        regex.find(html)?.groupValues?.get(1)?.trim().orEmpty()

    /**
     * 判断 WebView 当前地址是否已经离开登录流程。
     *
     * 不能用「URL 里有 homesso」单独判：CAS 的 service 参数里就带着这个串，
     * 停在登录页时 URL 同样含有它，必须先把 CAS 主机排掉。
     */
    fun isLoggedInUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        if (url.contains(CAS_HOST)) return false
        return url.contains("/homesso/")
    }

    /** Cookie 里有没有可用会话。 */
    fun hasSession(cookie: String?): Boolean = cookie?.contains("JSESSIONID") == true
}

/**
 * 带 cookie 去要一次余额。
 *
 * 和 [LitApi] 一样用 [HttpURLConnection]：就一个 GET，不值得为它引入一套 HTTP 客户端。
 * 未登录时服务端给的是 302 到 CAS，所以**关掉自动跟随**，看到 3xx 直接判失效 ——
 * 跟随过去会拿到登录页 HTML，再想分辨「过期」和「页面改版」就难了。
 */
object CardService {

    fun fetch(cookie: String): CardApi.CardInfo {
        val t0 = System.currentTimeMillis()
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(CardApi.HOME).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", CardApi.UA)
                setRequestProperty("Cookie", cookie)
                setRequestProperty("Accept", "text/html,application/xhtml+xml")
            }
            val code = conn.responseCode
            val ms = System.currentTimeMillis() - t0
            if (code in 300..399) {
                val loc = AuthLog.sanitizeUrl(conn.getHeaderField("Location"))
                AuthLog.record("CardService", "fetch code=$code ms=$ms loc=$loc keys=${AuthLog.cookieKeys(cookie)}")
                throw ApiException(true, "校园卡登录已失效，请重新绑定")
            }
            if (code >= 400) {
                AuthLog.record("CardService", "fetch code=$code ms=$ms")
                throw ApiException(false, "校园卡服务返回 HTTP $code")
            }
            val html = conn.inputStream?.readBytes()?.toString(Charsets.UTF_8).orEmpty()
            if (html.isBlank()) {
                AuthLog.record("CardService", "fetch empty body code=$code ms=$ms")
                throw ApiException(false, "校园卡服务返回空页面")
            }
            // 万一服务端这次没给 302、而是把登录页直接吐出来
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
            return parsed
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            AuthLog.record("CardService", "fetch io-error=${e.javaClass.simpleName}:${e.message}")
            throw ApiException(false, "网络请求失败：${e.message ?: "连接中断"}")
        } catch (e: Exception) {
            AuthLog.record("CardService", "fetch error=${e.javaClass.simpleName}:${e.message}")
            throw ApiException(false, "网络请求失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }
}
