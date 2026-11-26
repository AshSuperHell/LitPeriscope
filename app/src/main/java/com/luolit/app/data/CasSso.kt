package com.luolit.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.suspendCancellableCoroutine
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

/**
 * 学校统一身份认证（CAS）的共享静默换票工具。
 *
 * 校园卡（`ecard.lit.edu.cn`）与寝室电费（`zhyd.sec.lit.edu.cn`）都挂在 `ids.lit.edu.cn` 后面：
 * 子站 `JSESSIONID` 过期很快，但 CAS 域下的 `TGC` 通常仍有效。只要 `TGC` 活着，就可以通过
 * 纯 HTTP 重定向（[loginFromSso]）或无界面 WebView（[obtainSessionWeb]）静默换回一张
 * 子站新 `JSESSIONID`，全程**不提交账号密码，也不会触发企业微信动态码**。
 */
internal object CasSso {

    private const val CAS_HOST = "ids.lit.edu.cn"
    private const val WEB_TIMEOUT_MS = 20_000L

    fun loginFromSso(
        homeUrl: String,
        targetHost: String,
        cookieScopeUrl: String,
        idsCookie: String,
        userAgent: String,
        logTag: String,
    ): String? {
        if (idsCookie.isBlank()) {
            AuthLog.record(logTag, "skip: idsCookie blank")
            return null
        }
        AuthLog.record(logTag, "start ids=${AuthLog.cookieKeys(idsCookie)}")
        val jar = CookieJar()
        jar.seed(CAS_HOST, idsCookie)

        var url = homeUrl
        var hop = 0
        while (hop++ < 8) {
            val response = request(url, jar.header(url), userAgent)
            jar.absorb(url, response.setCookies)
            if (response.code in 300..399) {
                val next = response.location
                AuthLog.record(
                    logTag,
                    "hop=$hop code=${response.code} from=${AuthLog.sanitizeUrl(url)} to=${AuthLog.sanitizeUrl(next)}",
                )
                if (next == null) return null
                url = URL(URL(url), next).toString()
                continue
            }
            if (response.code !in 200..299) {
                AuthLog.record(logTag, "abort hop=$hop code=${response.code} url=${AuthLog.sanitizeUrl(url)}")
                return null
            }
            if (URL(url).host.equals(CAS_HOST, ignoreCase = true)) {
                AuthLog.record(logTag, "stopped at CAS hop=$hop (TGC expired)")
                return null
            }
            val session = jar.header(cookieScopeUrl).takeIf { it.contains("JSESSIONID") }
            AuthLog.record(
                logTag,
                "end hop=$hop url=${AuthLog.sanitizeUrl(url)} cookie=${AuthLog.cookieKeys(session)}",
            )
            return session
        }
        AuthLog.record(logTag, "too many hops")
        return null
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun obtainSessionWeb(
        context: Context,
        homeUrl: String,
        targetHost: String,
        fallbackCookieUrl: String,
        logTag: String,
    ): String? = suspendCancellableCoroutine { cont ->
        val main = Handler(Looper.getMainLooper())
        var view: WebView? = null
        var settled = false
        lateinit var timeout: Runnable

        fun settle(cookie: String?, reason: String) {
            if (settled) return
            settled = true
            AuthLog.record(logTag, "settled reason=$reason cookie=${AuthLog.cookieKeys(cookie)}")
            main.removeCallbacks(timeout)
            main.post {
                view?.stopLoading()
                view?.destroy()
                view = null
            }
            if (cont.isActive) cont.resume(cookie)
        }

        AuthLog.record(logTag, "obtain start")
        timeout = Runnable { settle(null, "timeout") }
        main.postDelayed(timeout, WEB_TIMEOUT_MS)
        main.post {
            if (!cont.isActive) return@post
            val web = WebView(context.applicationContext)
            view = web
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(v: WebView, url: String?) {
                    val host = runCatching { URL(url ?: "").host }.getOrNull()
                    val idsKeys = AuthLog.cookieKeys(
                        runCatching {
                            CookieManager.getInstance().getCookie("http://$CAS_HOST/authserver/")
                        }.getOrNull(),
                    )
                    if (host.equals(targetHost, ignoreCase = true)) {
                        val atUrl = CookieManager.getInstance().getCookie(url)
                        val atBase = CookieManager.getInstance().getCookie(fallbackCookieUrl)
                        val cookie = listOfNotNull(atUrl, atBase)
                            .firstOrNull { it.contains("JSESSIONID") }
                        AuthLog.record(
                            logTag,
                            "pageFinished url=${AuthLog.sanitizeUrl(url)} cookie=${AuthLog.cookieKeys(cookie)} ids=$idsKeys",
                        )
                        if (cookie != null) settle(cookie, "session-ok")
                    } else if (host.equals(CAS_HOST, ignoreCase = true)) {
                        AuthLog.record(
                            logTag,
                            "pageFinished at CAS url=${AuthLog.sanitizeUrl(url)} ids=$idsKeys",
                        )
                        settle(null, "cas-login-page")
                    } else {
                        AuthLog.record(logTag, "pageFinished other url=${AuthLog.sanitizeUrl(url)} ids=$idsKeys")
                    }
                }
            }
            web.loadUrl(homeUrl)
        }
        cont.invokeOnCancellation { main.post { settle(null, "cancelled") } }
    }

    private class Response(
        val code: Int,
        val location: String?,
        val setCookies: List<String>,
    )

    private fun request(url: String, cookie: String, userAgent: String): Response {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "text/html,application/xhtml+xml")
                if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            stream?.use { it.readBytes() }
            val cookies = conn.headerFields
                .filterKeys { it?.equals("Set-Cookie", ignoreCase = true) == true }
                .values
                .flatten()
            return Response(code, conn.getHeaderField("Location"), cookies)
        } catch (_: Exception) {
            return Response(0, null, emptyList())
        } finally {
            conn?.disconnect()
        }
    }

    private class CookieJar {
        private val byHost = LinkedHashMap<String, LinkedHashMap<String, String>>()

        fun seed(host: String, raw: String) {
            val map = byHost.getOrPut(host.lowercase()) { LinkedHashMap() }
            for (part in raw.split(';')) {
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                map[part.substring(0, eq).trim()] = part.substring(eq + 1).trim()
            }
        }

        fun absorb(url: String, headers: List<String>) {
            val host = runCatching { URL(url).host.lowercase() }.getOrNull() ?: return
            val map = byHost.getOrPut(host) { LinkedHashMap() }
            for (raw in headers) {
                val pair = raw.substringBefore(';')
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                map[pair.substring(0, eq).trim()] = pair.substring(eq + 1).trim()
            }
        }

        fun header(url: String): String {
            val host = runCatching { URL(url).host.lowercase() }.getOrNull() ?: return ""
            return byHost[host]?.entries?.joinToString("; ") { "${it.key}=${it.value}" }.orEmpty()
        }
    }
}
