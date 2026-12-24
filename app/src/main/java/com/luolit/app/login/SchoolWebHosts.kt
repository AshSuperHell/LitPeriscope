package com.luolit.app.login

internal object SchoolWebHosts {

    fun isSchoolUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false
        return host == "lit.edu.cn" || host.endsWith(".lit.edu.cn")
    }
}
