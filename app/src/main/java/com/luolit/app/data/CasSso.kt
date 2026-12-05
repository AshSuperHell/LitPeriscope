package com.luolit.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.luolit.app.core.data.jw.AuthLog
import java.net.URL
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 学校统一身份认证（CAS）的共享静默换票工具。
 *
 * 校园卡（`ecard.lit.edu.cn`）、寝室电费（`zhyd.sec.lit.edu.cn`）与智能查寝（`xsfw.sec.lit.edu.cn`）
 * 都挂在 `ids.lit.edu.cn` 后面：子站 `JSESSIONID` 过期很快（实测 30 分钟闲置超时），
 * 但 CAS 域下的 `TGC` 约有 2 小时闲置 / 8 小时绝对上限。
 * 只要 `TGC` 活着，就可以通过无界面 WebView（[obtainSessionWeb]）串行静默换回一张
 * 子站新会话，全程**不提交账号密码，也不会触发企业微信动态码**。
 *
 * 说明：学校 CAS 校验浏览器环境与指纹，纯 HTTP `HttpURLConnection` 重定向换票实测 100%
 * 被判无效，因此统一走 WebView 静默换票，并用 [webMutex] 串行化避免并发踩踏 `CookieManager`。
 */
internal object CasSso {

    private const val CAS_HOST = "ids.lit.edu.cn"
    private const val WEB_TIMEOUT_MS = 20_000L
    private val webMutex = Mutex()
    private val cardRenewMutex = Mutex()
    private val powerRenewMutex = Mutex()
    private val xsfwRenewMutex = Mutex()

    suspend fun <T> withWebLock(block: suspend () -> T): T = webMutex.withLock { block() }

    suspend fun <T> withCardRenewLock(block: suspend () -> T): T = cardRenewMutex.withLock { block() }

    suspend fun <T> withPowerRenewLock(block: suspend () -> T): T = powerRenewMutex.withLock { block() }

    suspend fun <T> withXsfwRenewLock(block: suspend () -> T): T = xsfwRenewMutex.withLock { block() }

    /** 读取 WebView 中 `ids.lit.edu.cn/authserver/` 的 CAS Cookie。 */
    fun readIdsCookie(): String = runCatching {
        val cm = CookieManager.getInstance()
        val httpsCookie = cm.getCookie("https://$CAS_HOST/authserver/").orEmpty()
        if (hasTgc(httpsCookie)) return@runCatching httpsCookie
        val httpCookie = cm.getCookie("http://$CAS_HOST/authserver/").orEmpty()
        when {
            hasTgc(httpCookie) -> httpCookie
            httpsCookie.isNotBlank() -> httpsCookie
            else -> httpCookie
        }
    }.getOrDefault("")

    /** 判断 CAS Cookie 字符串中是否包含非空的 `TGC` / `SOURCEID_TGC` 凭据。 */
    fun hasTgc(idsCookie: String?): Boolean {
        if (idsCookie.isNullOrBlank()) return false
        return idsCookie.split(';').any { part ->
            val eq = part.indexOf('=')
            val name = (if (eq >= 0) part.substring(0, eq) else part).trim()
            val value = if (eq >= 0) part.substring(eq + 1).trim() else ""
            (name == "TGC" || name == "SOURCEID_TGC") && value.isNotEmpty()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun obtainSessionWeb(
        context: Context,
        homeUrl: String,
        targetHost: String,
        fallbackCookieUrl: String,
        logTag: String,
        requireTgc: Boolean = true,
        cookiePredicate: (String) -> Boolean = { it.contains("JSESSIONID") },
        postDelayMs: Long = 0L,
    ): String? = webMutex.withLock {
        if (requireTgc && !hasTgc(readIdsCookie())) {
            AuthLog.record(logTag, "obtain skip: no TGC after lock")
            return@withLock null
        }
        suspendCancellableCoroutine { cont ->
            val main = Handler(Looper.getMainLooper())
            var view: WebView? = null
            var settled = false
            lateinit var timeout: Runnable
            var pendingCookieCheck: Runnable? = null

            fun settle(cookie: String?, reason: String) {
                if (settled) return
                settled = true
                AuthLog.record(logTag, "settled reason=$reason cookie=${AuthLog.cookieKeys(cookie)}")
                main.removeCallbacks(timeout)
                pendingCookieCheck?.let { main.removeCallbacks(it) }
                pendingCookieCheck = null
                main.post {
                    view?.stopLoading()
                    view?.destroy()
                    view = null
                }
                // 隐藏 WebView 换到的 TGC / 服务端会话也要落一次盘：手动登录与电费注入
                // 都显式 flush 过，这里不补的话，进程被杀后 cookie 可能只剩在内存里。
                if (cookie != null) runCatching { CookieManager.getInstance().flush() }
                if (cont.isActive) cont.resume(cookie)
            }

            fun pickMatchingCookie(url: String?): String? {
                val atUrl = CookieManager.getInstance().getCookie(url)
                val atBase = CookieManager.getInstance().getCookie(fallbackCookieUrl)
                return listOfNotNull(atUrl, atBase).firstOrNull { cookiePredicate(it) }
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
                        val idsKeys = AuthLog.cookieKeys(readIdsCookie())
                        if (host.equals(targetHost, ignoreCase = true)) {
                            val cookie = pickMatchingCookie(url)
                            AuthLog.record(
                                logTag,
                                "pageFinished url=${AuthLog.sanitizeUrl(url)} cookie=${AuthLog.cookieKeys(cookie)} ids=$idsKeys",
                            )
                            if (cookie != null) {
                                settle(cookie, "session-ok")
                            } else if (postDelayMs > 0L && pendingCookieCheck == null) {
                                val check = Runnable {
                                    if (settled) return@Runnable
                                    pendingCookieCheck = null
                                    val delayed = pickMatchingCookie(url)
                                    if (delayed != null) {
                                        settle(delayed, "session-ok")
                                    }
                                }
                                pendingCookieCheck = check
                                main.postDelayed(check, postDelayMs)
                            }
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
    }
}
