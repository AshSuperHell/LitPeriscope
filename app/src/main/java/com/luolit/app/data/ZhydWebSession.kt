package com.luolit.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.suspendCancellableCoroutine
import java.net.URL
import kotlin.coroutines.resume

/**
 * 让 WebView 去换一张电费会话。
 *
 * 为什么不直接在 Kotlin 里带 cookie 跑 302 链：CAS 会认「是不是同一个客户端」。
 * 实测把 WebView 里那枚 TGC 原样带出来请求 `/authserver/login`，CAS 仍然吐回登录页
 * —— 登录态和设备指纹 / UA 绑在一起，换个客户端就不认。
 *
 * 所以这里开一个不挂到界面上的 WebView，让它自己走
 * `/zhyd/ → CAS → /zhyd/?ticket=…`：CAS 认自己种下的会话，电费站把 JSESSIONID
 * 种进共享的 CookieManager，我们再把这段 cookie 交回去给 [ZhydService.fetch] 用。
 */
object ZhydWebSession {

    private const val TIMEOUT_MS = 20_000L

    /** 打开电费首页，等它落回电费域；拿不到 JSESSIONID 就返回 null。 */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun obtain(context: Context): String? = suspendCancellableCoroutine { cont ->
        val main = Handler(Looper.getMainLooper())
        var view: WebView? = null
        var settled = false
        lateinit var timeout: Runnable

        fun settle(cookie: String?, reason: String) {
            if (settled) return
            settled = true
            AuthLog.record("ZhydWeb", "settled reason=$reason zhyd=${AuthLog.cookieKeys(cookie)}")
            main.removeCallbacks(timeout)
            main.post {
                view?.stopLoading()
                view?.destroy()
                view = null
            }
            if (cont.isActive) cont.resume(cookie)
        }

        AuthLog.record("ZhydWeb", "obtain start")
        timeout = Runnable { settle(null, "timeout") }
        main.postDelayed(timeout, TIMEOUT_MS)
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
                        runCatching { CookieManager.getInstance().getCookie("http://${ZhydService.CAS_HOST}/authserver/") }.getOrNull(),
                    )
                    if (host.equals(ZhydService.HOST, ignoreCase = true)) {
                        // 必须用**落地的这个 URL**去问：电费的 JSESSIONID 作用路径是 /zhyd，
                        // 问根路径（BASE）的话 CookieManager 会按路径把它过滤掉。
                        val cookie = CookieManager.getInstance().getCookie(url)
                        AuthLog.record(
                            "ZhydWeb",
                            "pageFinished url=${AuthLog.sanitizeUrl(url)} zhyd=${AuthLog.cookieKeys(cookie)} ids=$idsKeys",
                        )
                        // 落到电费域但还没有会话：多半是页面还没跑完，等超时兜底
                        if (cookie != null && cookie.contains("JSESSIONID")) settle(cookie, "zhyd-session-ok")
                    } else if (host.equals(ZhydService.CAS_HOST, ignoreCase = true)) {
                        AuthLog.record(
                            "ZhydWeb",
                            "pageFinished at CAS url=${AuthLog.sanitizeUrl(url)} ids=$idsKeys",
                        )
                        // 停在统一身份认证登录页 = WebView 里也没有可复用的会话了
                        settle(null, "cas-login-page")
                    } else {
                        AuthLog.record("ZhydWeb", "pageFinished other url=${AuthLog.sanitizeUrl(url)} ids=$idsKeys")
                    }
                }
            }
            web.loadUrl(ZhydService.HOME)
        }
        cont.invokeOnCancellation { main.post { settle(null, "cancelled") } }
    }
}
