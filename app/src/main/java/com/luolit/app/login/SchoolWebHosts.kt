package com.luolit.app.login

/**
 * 学校域名白名单。
 *
 * 登录/绑卡/查寝这几个 WebView 都挂了 `@JavascriptInterface` 桥，而
 * `addJavascriptInterface` 是**按页面而不是按域名**生效的 —— 页面一旦跳到站外，
 * 桥仍然能被新页面调用。所以主框架导航只允许留在 `lit.edu.cn` 及其子域，
 * 桥方法再用当前页面是否可信做二次判断。
 *
 * 支付页不在这里：农行 H5 会往返多个外部域，那边走 `CardPayWebActivity.isAbcHost`，
 * 而且桥方法自己校验了 host。
 */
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
