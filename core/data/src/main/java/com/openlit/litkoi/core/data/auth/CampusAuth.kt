package com.openlit.litkoi.core.data.auth

import com.openlit.litkoi.core.data.campus.XsfwService
import com.openlit.litkoi.core.data.campus.ZhydService
import com.openlit.litkoi.core.data.card.CardApi
import com.openlit.litkoi.core.data.chaoxing.ChaoxingService
import com.openlit.litkoi.core.data.net.LitApi
import java.net.URI
import java.net.URLEncoder

object CampusService {
    const val EDU = "edu"
    const val CARD = "card"
    const val POWER = "power"
    const val CHECKIN = "checkin"
    const val CHAOXING = "chaoxing"
    const val IDS = "ids"

    val labels = mapOf(
        EDU to "教务",
        CARD to "校园卡",
        POWER to "智慧用电",
        CHECKIN to "查寝",
        CHAOXING to "学习通",
        IDS to "统一认证",
    )

    fun labelOf(service: String): String = labels[service] ?: service
}

class CampusSession(
    private val cookies: Map<String, String> = emptyMap(),
    val account: String = "",
) {
    val edu: String get() = cookieOf(CampusService.EDU)
    val card: String get() = cookieOf(CampusService.CARD)
    val power: String get() = cookieOf(CampusService.POWER)
    val checkin: String get() = cookieOf(CampusService.CHECKIN)
    val chaoxing: String get() = cookieOf(CampusService.CHAOXING)
    val ids: String get() = cookieOf(CampusService.IDS)

    fun cookieOf(service: String): String = cookies[service].orEmpty()
    fun has(service: String): Boolean = cookieOf(service).isNotEmpty()
    val isEmpty: Boolean get() = cookies.values.all { it.isEmpty() }
    val isUsable: Boolean get() = has(CampusService.EDU) && has(CampusService.CARD)

    val availableServices: List<String>
        get() = cookies.entries.filter { it.value.isNotEmpty() }.map { it.key }

    fun withCookie(service: String, cookie: String): CampusSession =
        CampusSession(cookies + (service to cookie), account)

    fun without(service: String): CampusSession =
        if (cookies.containsKey(service)) CampusSession(cookies - service, account) else this

    fun withAccount(value: String): CampusSession =
        if (value == account) this else CampusSession(cookies, value)

    fun mergeWith(newer: CampusSession): CampusSession {
        val sameAccount = account.isBlank() || newer.account.isBlank() || account == newer.account
        if (!sameAccount) return newer
        val merged = LinkedHashMap(cookies)
        for ((service, value) in newer.cookies) {
            if (value.isNotEmpty()) merged[service] = value
        }
        return CampusSession(merged, newer.account.ifBlank { account })
    }

    override fun toString(): String = "CampusSession(${availableServices.joinToString(", ")})"

    companion object {
        val EMPTY = CampusSession()
    }
}

object CampusEndpoints {
    const val CAS_BASE = "https://ids.lit.edu.cn/authserver/"
    const val CAS_HOST = "ids.lit.edu.cn"
    const val CAS_LOGIN = "https://ids.lit.edu.cn/authserver/login"

    const val EDU_HOST = LitApi.HOST
    const val EDU_BASE = LitApi.BASE
    const val EDU_SERVICE = LitApi.SSO_LOGIN
    const val EDU_HOME = "${LitApi.BASE}/new/welcome.page"

    const val CARD_HOST = CardApi.HOST
    const val CARD_SERVICE = CardApi.HOME
    const val CARD_HOME = CardApi.HOME

    const val POWER_HOST = ZhydService.HOST
    const val POWER_SERVICE = ZhydService.HOME

    const val CHECKIN_HOST = XsfwService.HOST
    const val CHECKIN_SERVICE = XsfwService.SERVICE_URL
    const val CHECKIN_PAGE = XsfwService.CHECKIN_PAGE_URL

    const val CHAOXING_SSO = ChaoxingService.SSO_ENTRY

    val services: Map<String, String> = linkedMapOf(
        CampusService.EDU to EDU_SERVICE,
        CampusService.CARD to CARD_SERVICE,
        CampusService.POWER to POWER_SERVICE,
        CampusService.CHECKIN to CHECKIN_SERVICE,
    )

    val cookieUrls: Map<String, List<String>> = linkedMapOf(
        CampusService.IDS to listOf(CAS_BASE, "https://ids.lit.edu.cn/"),
        CampusService.EDU to listOf(
            "${LitApi.BASE}/new/desktop/getCalendar",
            EDU_HOME,
            "${LitApi.BASE}/new/",
            "${LitApi.BASE}/app/",
            "${LitApi.BASE}/",
        ),
        CampusService.CARD to listOf(
            CardApi.HOME,
            "${CardApi.BASE}/",
        ),
        CampusService.POWER to listOf(
            ZhydService.SYDL,
            ZhydService.HOME,
        ),
        CampusService.CHECKIN to listOf(
            XsfwService.SERVICE_URL,
            "${XsfwService.BASE}/",
        ),
        CampusService.CHAOXING to listOf(
            "https://mooc1-api.chaoxing.com/",
            "https://lit1.fanya.chaoxing.com/",
            "http://lit.fysso.chaoxing.com/",
            "https://passport2.chaoxing.com/",
        ),
    )

    fun casLoginFor(service: String): String = "$CAS_LOGIN?service=${UriEncode.encode(service)}"

    fun ticketOf(url: String): String? = try {
        val uri = URI(url)
        queryParam(uri.rawQuery, "ticket")?.takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    fun isEduLoggedInUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (!uri.host.equals(EDU_HOST, ignoreCase = true)) return false
        if (uri.userInfo != null || (uri.port != -1 && uri.port != 443)) return false
        val path = uri.path.orEmpty()
        return path.contains("/new/") && !path.contains("login", ignoreCase = true)
    }

    private fun queryParam(query: String?, name: String): String? {
        if (query == null) return null
        for (part in query.split("&")) {
            val idx = part.indexOf('=')
            if (idx > 0 && part.substring(0, idx) == name) return part.substring(idx + 1)
        }
        return null
    }
}

object UriEncode {
    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
        .replace("+", "%20")
        .replace("%2A", "*")
        .replace("%3A", ":")
        .replace("%2F", "/")
}

object CampusHosts {
    private val allowedSuffixes = listOf("lit.edu.cn", "chaoxing.com")

    fun isAllowed(url: String): Boolean {
        val scheme = runCatching { URI(url).scheme }.getOrNull()?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = hostOf(url) ?: return false
        return allowedSuffixes.any { host == it || host.endsWith(".$it") }
    }

    fun isHostWithin(host: String?, suffix: String): Boolean {
        val h = host?.trim()?.trimStart('.')?.lowercase() ?: return false
        val s = suffix.lowercase()
        return h == s || h.endsWith(".$s")
    }

    fun isChaoxingHost(host: String?): Boolean = isHostWithin(host, "chaoxing.com")

    fun isChaoxingUrl(url: String): Boolean {
        if (!isAllowed(url)) return false
        return isChaoxingHost(hostOf(url))
    }

    fun isCas(url: String): Boolean = hostOf(url) == CampusEndpoints.CAS_HOST.lowercase()

    fun isCasLoginUrl(url: String): Boolean {
        if (url.isBlank() || !isAllowed(url)) return false
        return isCas(url)
    }

    fun isLoginHtml(html: String): Boolean {
        val lower = html.lowercase()
        return lower.contains("authserver/login") ||
            lower.contains("casloginform") ||
            lower.contains("id=\"loginform\"") ||
            lower.contains("id='loginform'")
    }

    fun hostOf(url: String): String? = try {
        URI(url.trim()).host?.lowercase()
    } catch (_: Exception) {
        null
    }
}

fun mergeCookies(rawCookies: Iterable<String>): String {
    val pairs = LinkedHashMap<String, String>()
    for (raw in rawCookies) {
        if (raw.isBlank()) continue
        for (part in raw.split(";")) {
            val index = part.indexOf('=')
            if (index <= 0) continue
            val name = part.substring(0, index).trim()
            val value = part.substring(index + 1).trim()
            if (name.isEmpty() || value.isEmpty()) continue
            if (!pairs.containsKey(name)) pairs[name] = value
        }
    }
    return pairs.entries.joinToString("; ") { "${it.key}=${it.value}" }
}

fun mergeCookiesFirst(vararg headers: String?): String =
    mergeCookies(headers.filterNotNull())

fun mergeCookiesLast(vararg headers: String?): String {
    val pairs = LinkedHashMap<String, String>()
    for (header in headers) {
        if (header.isNullOrBlank()) continue
        for (part in header.split(";")) {
            val index = part.indexOf('=')
            if (index <= 0) continue
            val name = part.substring(0, index).trim()
            val value = part.substring(index + 1).trim()
            if (name.isEmpty() || value.isEmpty()) continue
            pairs[name] = value
        }
    }
    return pairs.entries.joinToString("; ") { "${it.key}=${it.value}" }
}

fun cookieHas(cookie: String, name: String): Boolean {
    if (cookie.isEmpty()) return false
    val lower = name.lowercase()
    for (part in cookie.split(";")) {
        val index = part.indexOf('=')
        if (index <= 0) continue
        if (part.substring(0, index).trim().lowercase() == lower &&
            part.substring(index + 1).trim().isNotEmpty()
        ) {
            return true
        }
    }
    return false
}
