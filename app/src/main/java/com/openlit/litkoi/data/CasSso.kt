package com.openlit.litkoi.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.openlit.litkoi.core.data.jw.AuthLog
import java.net.URL
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

//学校 CAS 校验浏览器指纹，纯 HTTP 换票实测 100% 无效；并发会踩踏 CookieManager，故串行。
internal object CasSso {

    private const val CAS_HOST = "ids.lit.edu.cn"
    private const val WEB_TIMEOUT_MS = 20_000L
    private const val COOKIE_POLL_INTERVAL_MS = 600L
    private const val DEFAULT_CAS_REDIRECT_GRACE_MS = 3_000L
    private val webMutex = Mutex()
    private val cardRenewMutex = Mutex()
    private val powerRenewMutex = Mutex()
    private val xsfwRenewMutex = Mutex()
    private val eduRenewMutex = Mutex()

    suspend fun <T> withWebLock(block: suspend () -> T): T = webMutex.withLock { block() }

    suspend fun <T> withCardRenewLock(block: suspend () -> T): T = cardRenewMutex.withLock { block() }

    suspend fun <T> withPowerRenewLock(block: suspend () -> T): T = powerRenewMutex.withLock { block() }

    suspend fun <T> withXsfwRenewLock(block: suspend () -> T): T = xsfwRenewMutex.withLock { block() }

    suspend fun <T> withEduRenewLock(block: suspend () -> T): T = eduRenewMutex.withLock { block() }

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
        //换票过程中会短暂经过 CAS 页时不要提前判失败（查寝链路会这样）。
        tolerateCasRedirect: Boolean = false,
        casRedirectGraceMs: Long = DEFAULT_CAS_REDIRECT_GRACE_MS,
        urlPredicate: (String?) -> Boolean = { true },
        beforeLoad: (() -> Unit)? = null,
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
            var pendingCasFail: Runnable? = null

            fun settle(cookie: String?, reason: String) {
                if (settled) return
                settled = true
                AuthLog.record(logTag, "settled reason=$reason cookie=${AuthLog.cookieKeys(cookie)}")
                main.removeCallbacks(timeout)
                pendingCookieCheck?.let { main.removeCallbacks(it) }
                pendingCookieCheck = null
                pendingCasFail?.let { main.removeCallbacks(it) }
                pendingCasFail = null
                main.post {
                    view?.stopLoading()
                    view?.destroy()
                    view = null
                }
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
                web.settings.allowFileAccess = false
                web.settings.allowContentAccess = false
                runCatching {
                    CookieManager.getInstance().apply {
                        setAcceptCookie(true)
                        setAcceptThirdPartyCookies(web, true)
                    }
                }
                web.webViewClient = object : WebViewClient() {
                    override fun onReceivedError(
                        v: WebView,
                        request: android.webkit.WebResourceRequest,
                        error: android.webkit.WebResourceError,
                    ) {
                        if (request.isForMainFrame) {
                            AuthLog.record(
                                logTag,
                                "error code=${error.errorCode} desc=${error.description} url=${AuthLog.sanitizeUrl(request.url.toString())}",
                            )
                        }
                    }

                    override fun onReceivedHttpError(
                        v: WebView,
                        request: android.webkit.WebResourceRequest,
                        errorResponse: android.webkit.WebResourceResponse,
                    ) {
                        if (request.isForMainFrame && errorResponse.statusCode >= 400) {
                            AuthLog.record(
                                logTag,
                                "httpError code=${errorResponse.statusCode} url=${AuthLog.sanitizeUrl(request.url.toString())}",
                            )
                        }
                    }

                    override fun onPageFinished(v: WebView, url: String?) {
                        val host = runCatching { URL(url ?: "").host }.getOrNull()
                        val idsKeys = AuthLog.cookieKeys(readIdsCookie())
                        val hostMatched = if (targetHost.startsWith(".")) {
                            host?.endsWith(targetHost, ignoreCase = true) == true ||
                                host.equals(targetHost.removePrefix("."), ignoreCase = true)
                        } else {
                            host.equals(targetHost, ignoreCase = true)
                        }
                        if (hostMatched && urlPredicate(url)) {
                            pendingCasFail?.let { main.removeCallbacks(it) }
                            pendingCasFail = null
                            val cookie = pickMatchingCookie(url)
                            AuthLog.record(
                                logTag,
                                "pageFinished url=${AuthLog.sanitizeUrl(url)} cookie=${AuthLog.cookieKeys(cookie)} ids=$idsKeys",
                            )
                            if (cookie != null) {
                                settle(cookie, "session-ok")
                            } else if (postDelayMs > 0L && pendingCookieCheck == null) {
                                val targetUrl = url
                                val initialDelay = COOKIE_POLL_INTERVAL_MS.coerceAtMost(postDelayMs)
                                val poll = object : Runnable {
                                    override fun run() {
                                        if (settled) return
                                        val delayed = pickMatchingCookie(targetUrl)
                                        if (delayed != null) {
                                            pendingCookieCheck = null
                                            settle(delayed, "session-ok")
                                        } else {
                                            main.postDelayed(this, COOKIE_POLL_INTERVAL_MS)
                                        }
                                    }
                                }
                                pendingCookieCheck = poll
                                main.postDelayed(poll, initialDelay)
                            }
                        } else if (hostMatched) {
                            AuthLog.record(logTag, "pageFinished ignored url=${AuthLog.sanitizeUrl(url)} ids=$idsKeys")
                        } else if (host.equals(CAS_HOST, ignoreCase = true)) {
                            pendingCookieCheck?.let { main.removeCallbacks(it) }
                            pendingCookieCheck = null
                            AuthLog.record(
                                logTag,
                                "pageFinished at CAS url=${AuthLog.sanitizeUrl(url)} ids=$idsKeys",
                            )
                            if (tolerateCasRedirect && casRedirectGraceMs > 0L) {
                                //必须短宽限后立刻结束并释放 webMutex，交给 CasAutoAuth 自动重登，不能死等 20 秒。
                                if (pendingCasFail == null) {
                                    val failTask = Runnable {
                                        pendingCasFail = null
                                        settle(null, "cas-login-page")
                                    }
                                    pendingCasFail = failTask
                                    main.postDelayed(failTask, casRedirectGraceMs)
                                }
                            } else {
                                settle(null, "cas-login-page")
                            }
                        } else {
                            AuthLog.record(logTag, "pageFinished other url=${AuthLog.sanitizeUrl(url)} ids=$idsKeys")
                        }
                    }
                }
                beforeLoad?.invoke()
                web.loadUrl(homeUrl)
            }
            cont.invokeOnCancellation { main.post { settle(null, "cancelled") } }
        }
    }
}
