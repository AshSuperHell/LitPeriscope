package com.luolit.app.login

import com.luolit.app.core.data.card.CardApi
import java.net.URI

/**
 * 学校域名白名单。
 *
 * 登录/绑卡/查寝这几个 WebView 都挂了 `@JavascriptInterface` 桥，而
 * `addJavascriptInterface` 是**按页面而不是按域名**生效的 —— 页面一旦跳到站外，
 * 桥仍然能被新页面调用。所以主框架导航只允许留在 `lit.edu.cn` 及其子域，
 * 桥方法再用当前页面是否可信做二次判断。
 *
 * 支付页由校园卡与农行的独立白名单约束。
 */
internal object SchoolWebHosts {
    fun isCasCredentialUrl(url: String?): Boolean = isHttpsHost(url, CardApi.CAS_HOST)

    fun secureCasRedirect(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (!uri.scheme.equals("http", ignoreCase = true) || !uri.host.equals(CardApi.CAS_HOST, ignoreCase = true) ||
            uri.userInfo != null || (uri.port != -1 && uri.port != 80)
        ) return null
        return buildString {
            append("https://${CardApi.CAS_HOST}")
            append(uri.rawPath.orEmpty())
            uri.rawQuery?.let { append('?').append(it) }
            uri.rawFragment?.let { append('#').append(it) }
        }
    }

    fun isHttpsHost(url: String?, host: String): Boolean {
        val uri = url?.let { runCatching { URI(it) }.getOrNull() } ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals(host, ignoreCase = true) && uri.userInfo == null && (uri.port == -1 || uri.port == 443)
    }

    fun isSchoolUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false
        return host == "lit.edu.cn" || host.endsWith(".lit.edu.cn")
    }
}
