package com.luolit.app.data

import android.content.Context
import android.webkit.CookieManager
import com.luolit.app.core.data.net.LitApi
import java.net.URI

/**
 * 让无界面 WebView 走教务统一身份入口 `/new/ssoLogin` 静默换一张教务 `JSESSIONID`，
 * 底层复用 [CasSso.obtainSessionWeb]。
 *
 * 换票前只过期 `lljw.lit.edu.cn` 域的旧 `JSESSIONID`，避免把已失效的旧会话当成新会话捡回，
 * 绝不触碰 `ids.lit.edu.cn` 下的 `TGC` 与 `browserFingerprint`。
 */
internal object EduWebSession {

    const val SSO_LOGIN_URL = "${LitApi.BASE}/new/ssoLogin"
    const val HOST = "lljw.lit.edu.cn"

    suspend fun obtain(context: Context): String? {
        expireEduSessionCookie()
        return CasSso.obtainSessionWeb(
            context = context,
            homeUrl = SSO_LOGIN_URL,
            targetHost = HOST,
            fallbackCookieUrl = "${LitApi.BASE}/",
            logTag = "EduWeb",
            requireTgc = true,
            tolerateCasRedirect = true,
            urlPredicate = ::isLoggedInEduUrl,
        )
    }

    internal fun isLoggedInEduUrl(url: String?): Boolean {
        if (url.isNullOrBlank() || !url.startsWith(LitApi.BASE)) return false
        val path = runCatching { URI(url).path }.getOrNull().orEmpty()
        return path.contains("/new/") && !path.contains("login", ignoreCase = true)
    }

    private fun expireEduSessionCookie() {
        runCatching {
            val cm = CookieManager.getInstance()
            for (path in listOf("/", "/new", "/new/")) {
                cm.setCookie(LitApi.BASE, "JSESSIONID=; Max-Age=0; Path=$path")
            }
            cm.flush()
        }
    }
}
