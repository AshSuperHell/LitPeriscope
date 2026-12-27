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
 * CAS 静默换票。子站会话约 30 分钟闲置超时，TGC 约 8 小时绝对有效期，故用无界面 WebView 换票。
 * 学校 CAS 校验浏览器指纹，纯 HTTP 换票实测 100% 无效；并发会踩踏 CookieManager，故串行。
 */
internal object CasSso {

    private const val CAS_HOST = "ids.lit.edu.cn"
    private const val WEB_TIMEOUT_MS = 20_000L
    private const val COOKIE_POLL_INTERVAL_MS = 600L
    /** 容忍 CAS 跳转时的短宽限：TGC 有效通常 1 秒内会跳回子站，超时仍停在 CAS 说明 TGC 已失效。 */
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
        /** 换票过程中会短暂经过 CAS 页时不要提前判失败（查寝链路会这样）。 */
        tolerateCasRedirect: Boolean = false,
        casRedirectGraceMs: Long = DEFAULT_CAS_REDIRECT_GRACE_MS,
        /** 额外 URL 校验（例如教务落地必须在 `/new/` 内页且不含 `login`）。 */
        urlPredicate: (String?) -> Boolean = { true },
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
                        if (hostMatched) {
                            if (!urlPredicate(url)) {
                                AuthLog.record(
                                    logTag,
                                    "pageFinished wait-target url=${AuthLog.sanitizeUrl(url)} ids=$idsKeys",
                                )
                                return
                            }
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
                                // SPA 路由在 onPageFinished 之后可能还需要数秒完成 XHR 并种下 _WEU，
                                // 单次检查容易错过并白等 20s 超时；改为有限间隔轮询直到命中或总超时。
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
                        } else if (host.equals(CAS_HOST, ignoreCase = true)) {
                            pendingCookieCheck?.let { main.removeCallbacks(it) }
                            pendingCookieCheck = null
                            AuthLog.record(
                                logTag,
                                "pageFinished at CAS url=${AuthLog.sanitizeUrl(url)} ids=$idsKeys",
                            )
                            if (tolerateCasRedirect && casRedirectGraceMs > 0L) {
                                // CAS 若只是短暂一跳，几秒内会跳回子站；若 TGC 已失效就会一直停在登录页，
                                // 必须短宽限后立刻结束并释放 webMutex，交给 CasAutoAuth 自动重登，不能死等 20 秒。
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
                web.loadUrl(homeUrl)
            }
            cont.invokeOnCancellation { main.post { settle(null, "cancelled") } }
        }
    }
}
