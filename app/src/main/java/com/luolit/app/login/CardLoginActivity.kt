package com.luolit.app.login

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import androidx.core.view.WindowCompat
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.luolit.app.core.data.campus.ZhydService
import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.card.CardService
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.CasSso
import com.luolit.app.data.Store
import java.util.concurrent.Executors

class CardLoginActivity : ComponentActivity() {

    private var web: WebView? = null
    private var finished = false

    private var autoTried = false

    //正在后台验 cookie，避免连点两次「已完成」发两个请求。
    private var verifying = false

    @Volatile private var trustedSchoolPage = false

    @Volatile private var ssoCredentials: SecretStore.Credentials? = null
    @Volatile private var pendingSsoCreds: SecretStore.Credentials? = null
    @Volatile private var credentialsLoaded = false
    private var lastInjectedUrl: String? = null
    private val io = Executors.newSingleThreadExecutor()

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
        }
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }

        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val bgColor = if (night) 0xFF000000.toInt() else 0xFFF5F5F7.toInt()
        val barColor = if (night) 0xFF1C1C1E.toInt() else 0xFFFFFFFF.toInt()
        val textColor = if (night) 0xFFF5F5F7.toInt() else 0xFF1D1D1F.toInt()
        val hintColor = if (night) 0xFF8E8E93.toInt() else 0xFF6E6E73.toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
        }
        root.applyInsets()

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(6), dp(8), dp(6))
            setBackgroundColor(barColor)
        }

        bar.addView(
            TextView(this).apply {
                text = "绑定校园卡"
                textSize = 16f
                setTextColor(textColor)
                setPadding(dp(4), 0, dp(10), 0)
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        bar.addView(
            Button(this).apply {
                text = "取消"
                isAllCaps = false
                textSize = 14f
                setOnClickListener { cancel() }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)),
        )
        bar.addView(
            Button(this).apply {
                text = "已完成"
                isAllCaps = false
                textSize = 14f
                setOnClickListener { grab(manual = true) }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)),
        )
        root.addView(
            bar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        //说清楚「停在哪里算登录成功」，否则用户不知道什么时候可以退出
        root.addView(
            TextView(this).apply {
                text = "用学号登录学校统一身份认证。进到「校园虚拟卡服务平台」看到余额后会自动返回"
                textSize = 12f
                setTextColor(hintColor)
                setPadding(dp(18), dp(8), dp(18), dp(4))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        val webView = WebView(this).apply {
            setBackgroundColor(if (night) Color.BLACK else Color.WHITE)
        }
        web = webView
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            //不套用教务的 UA：一校通是移动端 H5，用系统 WebView 默认 UA 才拿得到移动版
        }
        webView.addJavascriptInterface(CasBridge(), "LuolitCardBridge")
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                trustedSchoolPage = SchoolWebHosts.isSchoolUrl(url)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                trustedSchoolPage = SchoolWebHosts.isSchoolUrl(url)
                val matched = CardApi.isLoggedInUrl(url)
                AuthLog.record("CardLogin", "pageFinished url=${AuthLog.sanitizeUrl(url)} matched=$matched")
                if (!matched) {
                    maybeFillCas()
                    return
                }
                if (finished || autoTried) return
                autoTried = true
                view.postDelayed({ grab(manual = false) }, 500)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                if (SchoolWebHosts.isSchoolUrl(request.url.toString())) return false
                AuthLog.record("CardLogin", "blocked navigation host=${request.url.host}")
                return true
            }
        }

        root.addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        applyBarAppearance(night)
        AuthLog.record("CardLogin", "open login WebView")
        webView.loadUrl(CardApi.HOME)

        io.execute {
            val loaded = runCatching { SecretStore(applicationContext).load(SecretStore.Scope.Sso) }.getOrNull()
            runOnUiThread {
                ssoCredentials = loaded
                credentialsLoaded = true
                maybeFillCas()
            }
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val view = web
                    if (view != null && view.canGoBack()) view.goBack() else cancel()
                }
            },
        )
    }

    //先问 CookieManager，拿不到再退回 document.cookie：JSESSIONID 是 HttpOnly 的，个别 WebView 版本不会把它给 getCookie。
    //拿到之后必须真去请求一次首页：「有 cookie」不等于「cookie 能用」，CAS 刚回跳的那一瞬间可能还没种上、或者种的是半截会话。
    private fun grab(manual: Boolean) {
        if (finished) return
        val view = web ?: return
        if (!manual && !CardApi.isLoggedInUrl(view.url)) return

        val cookie = CookieManager.getInstance().getCookie(CardApi.BASE)
        val idsKeys = AuthLog.cookieKeys(CasSso.readIdsCookie())
        val zhydKeys = AuthLog.cookieKeys(
            runCatching { CookieManager.getInstance().getCookie("http://${ZhydService.HOST}/zhyd/") }.getOrNull(),
        )
        AuthLog.record(
            "CardLogin",
            "grab manual=$manual ecard=${AuthLog.cookieKeys(cookie)} ids=$idsKeys zhyd=$zhydKeys",
        )
        if (CardApi.hasSession(cookie)) {
            verifyThenFinish(cookie!!, manual)
            return
        }
        view.evaluateJavascript("document.cookie") { raw ->
            if (finished) return@evaluateJavascript
            val js = raw?.trim()?.trim('"')?.replace("\\u003d", "=")?.replace("\\u0026", "&")
            if (CardApi.hasSession(js)) {
                verifyThenFinish(js!!, manual)
            } else if (manual) {
                toast(
                    if (CardApi.isLoggedInUrl(view.url)) {
                        "登录成功了，但没取到校园卡的登录态，请再试一次"
                    } else {
                        "还没登录成功，请先完成统一身份认证"
                    },
                )
            }
        }
    }

    private fun verifyThenFinish(cookie: String, manual: Boolean) {
        if (verifying) return
        verifying = true
        Thread {
            val failure = try {
                CardService.fetch(cookie)
                null
            } catch (e: ApiException) {
                if (e.auth) "拿到了登录态但还读不到余额，请稍等两秒再点「已完成」" else e.message
            } catch (e: Exception) {
                e.message ?: "网络请求失败"
            }
            if (failure == null) {
                persistVerifiedSsoCredentials()
            }
            runOnUiThread {
                verifying = false
                when {
                    failure == null -> finishWith(cookie)
                    manual -> toast(failure)
                    else -> autoTried = false
                }
            }
        }.start()
    }

    private fun finishWith(cookie: String) {
        if (finished) return
        finished = true
        AuthLog.record("CardLogin", "finish ok ecard=${AuthLog.cookieKeys(cookie)}")
        setResult(RESULT_OK, Intent().putExtra(RESULT_COOKIE, cookie))
        finish()
    }

    private fun cancel() {
        if (finished) return
        finished = true
        AuthLog.record("CardLogin", "cancelled")
        setResult(RESULT_CANCELED)
        finish()
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private fun maybeFillCas() {
        if (finished || !credentialsLoaded) return
        val view = web ?: return
        val url = view.url ?: return
        if (!url.contains(CardApi.CAS_HOST)) return
        if (lastInjectedUrl == url) return
        lastInjectedUrl = url
        view.evaluateJavascript(
            casFillScript(ssoCredentials, "LuolitCardBridge.saveSso(u.value, p.value)"),
            null,
        )
    }

    private fun persistVerifiedSsoCredentials() {
        val creds = pendingSsoCreds ?: return
        val saved = runCatching {
            SecretStore(applicationContext).remember(SecretStore.Scope.Sso, creds.account, creds.password)
        }.getOrDefault(false)
        if (saved) {
            val pref = Store(applicationContext).preference
            pref.ssoAutoLoginOn = true
            pref.ssoAutoBlockedReason = ""
            pref.ssoAutoLastFailAt = 0L
            pref.ssoAutoLoginCount = 0
        }
        AuthLog.record("CardLogin", "save sso creds ok=$saved")
    }

    private inner class CasBridge {
        @JavascriptInterface
        fun saveSso(account: String, password: String) {
            if (!trustedSchoolPage) return
            val user = account.trim()
            if (user.isEmpty() || password.isEmpty()) return
            val creds = SecretStore.Credentials(user, password)
            ssoCredentials = creds
            pendingSsoCreds = creds
        }
    }

    override fun onDestroy() {
        io.shutdownNow()
        web?.destroy()
        web = null
        super.onDestroy()
    }

    companion object {
        const val RESULT_COOKIE = "cardCookie"
    }
}
