package com.openlit.litkoi.login

import com.openlit.litkoi.core.data.card.CardApi
import java.net.URI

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
