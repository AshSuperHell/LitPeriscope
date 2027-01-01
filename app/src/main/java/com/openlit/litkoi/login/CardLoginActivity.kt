package com.openlit.litkoi.login

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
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
import androidx.core.view.WindowCompat
import com.openlit.litkoi.LitApplication
import com.openlit.litkoi.core.data.auth.CampusEndpoints
import com.openlit.litkoi.core.data.auth.CampusHosts
import com.openlit.litkoi.core.data.auth.CampusService
import com.openlit.litkoi.core.data.auth.CampusSession
import com.openlit.litkoi.core.data.auth.SessionCookieFreshness
import com.openlit.litkoi.core.data.auth.mergeCookies
import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.core.data.security.SecretStore
import com.openlit.litkoi.data.CasAutoAuth
import com.openlit.litkoi.data.Store
import com.openlit.litkoi.data.applyCampusSession
import java.net.URI

//可见 WebView 兜底：用户本人在学校统一身份认证页完成滑块/动态码，再依次访问各子系统换取会话。
@SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
class CardLoginActivity : ComponentActivity() {

    private var web: WebView? = null
    private var finished = false
    private var stepIndex = 0
    private var pendingStep = -1
    private var cookiesPrepared = false
    private val baseline = mutableMapOf<String, String>()
    private val main = Handler(Looper.getMainLooper())
    private val steps = listOf(
        CampusService.EDU,
        CampusService.CARD,
        CampusService.POWER,
        CampusService.CHECKIN,
        CampusService.CHAOXING,
    )

    @Volatile private var trustedSchoolPage = false
    @Volatile private var ssoCredentials: SecretStore.Credentials? = null
    @Volatile private var pendingSsoCreds: SecretStore.Credentials? = null
    @Volatile private var credentialsLoaded = false
    private var lastInjectedUrl: String? = null
    private var statusText: TextView? = null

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
                text = "统一认证网页登录"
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

        statusText = TextView(this).apply {
            text = "正在打开学校统一身份认证…"
            textSize = 12f
            setTextColor(hintColor)
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }
        root.addView(
            statusText,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        val webView = WebView(this).apply {
            setBackgroundColor(if (night) Color.BLACK else Color.WHITE)
        }
        web = webView
        webView.settings.apply {
            allowFileAccess = false
            allowContentAccess = false
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        webView.addJavascriptInterface(CasBridge(), "LitkoiCardBridge")
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, false)
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                trustedSchoolPage = SchoolWebHosts.isSchoolUrl(url)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                trustedSchoolPage = SchoolWebHosts.isSchoolUrl(url)
                if (finished || !cookiesPrepared) return
                val current = url ?: return
                val host = runCatching { URI(current).host }.getOrNull()?.lowercase() ?: return
                if (host == CampusEndpoints.CAS_HOST.lowercase()) {
                    statusText?.text = if (stepIndex == 0) {
                        "请完成学校统一身份认证登录"
                    } else {
                        "正在获取${CampusService.labelOf(steps.getOrNull(stepIndex) ?: "")}会话…"
                    }
                    maybeFillCas()
                    return
                }
                if (stepIndex !in steps.indices) return
                val expectedHost = expectedHost(steps[stepIndex]).lowercase()
                val hostMatched = host == expectedHost || host.endsWith(".$expectedHost")
                if (!hostMatched) return
                if (stepIndex == 0 && !CampusEndpoints.isEduLoggedInUrl(current)) return
                if (pendingStep == stepIndex) return
                pendingStep = stepIndex
                waitForCookieAndAdvance(view, stepIndex, 0)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url?.toString() ?: return false
                if (!request.isForMainFrame) return false
                if (CampusHosts.isAllowed(url)) return false
                AuthLog.record("CardLogin", "blocked navigation host=${request.url?.host}")
                return true
            }
        }

        root.addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        applyBarAppearance(night)

        ioLoadCredentials()
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val view = web
                    if (view != null && view.canGoBack()) view.goBack() else cancel()
                }
            },
        )

        AuthLog.record("CardLogin", "open unified web login")
        CookieManager.getInstance().removeAllCookies {
            CookieManager.getInstance().flush()
            main.post {
                if (finished) return@post
                snapshotBaseline()
                cookiesPrepared = true
                webView.loadUrl(CampusEndpoints.casLoginFor(CampusEndpoints.EDU_SERVICE))
            }
        }
    }

    private fun ioLoadCredentials() {
        Thread {
            val loaded = runCatching { SecretStore(applicationContext).load(SecretStore.Scope.Sso) }.getOrNull()
            main.post {
                ssoCredentials = loaded
                credentialsLoaded = true
                maybeFillCas()
            }
        }.start()
    }

    private fun snapshotBaseline() {
        baseline.clear()
        for (service in CampusEndpoints.cookieUrls.keys) {
            val merged = cookieFor(service)
            if (merged.isNotEmpty()) baseline[service] = merged
        }
    }

    private fun cookieFor(service: String): String {
        val urls = CampusEndpoints.cookieUrls[service] ?: return ""
        val cm = CookieManager.getInstance()
        return mergeCookies(urls.mapNotNull { runCatching { cm.getCookie(it) }.getOrNull().orEmpty() })
    }

    private fun serviceReady(service: String): Boolean {
        val merged = cookieFor(service)
        return SessionCookieFreshness.isReady(service, merged) &&
            SessionCookieFreshness.isFresh(service, baseline[service].orEmpty(), merged)
    }

    private fun collectSession(): CampusSession {
        val map = LinkedHashMap<String, String>()
        for (service in CampusEndpoints.cookieUrls.keys) {
            val merged = cookieFor(service)
            if (merged.isEmpty()) continue
            if (!SessionCookieFreshness.isFresh(service, baseline[service].orEmpty(), merged)) continue
            map[service] = merged
        }
        return CampusSession(map)
    }

    private fun advance(view: WebView, landed: Int) {
        if (finished) return
        pendingStep = -1
        stepIndex = landed
        if (landed >= steps.lastIndex) {
            finishWithSession(collectSession())
            return
        }
        val next = steps[landed + 1]
        stepIndex = landed + 1
        statusText?.text = "正在获取${CampusService.labelOf(next)}会话…"
        val url = when (next) {
            CampusService.CHAOXING -> CampusEndpoints.CHAOXING_SSO
            CampusService.CHECKIN -> CampusEndpoints.CHECKIN_PAGE
            else -> CampusEndpoints.casLoginFor(CampusEndpoints.services.getValue(next))
        }
        view.loadUrl(url)
    }

    private fun waitForCookieAndAdvance(view: WebView, landedStep: Int, attempt: Int) {
        if (finished || web !== view || stepIndex != landedStep) return
        if (serviceReady(steps[landedStep])) {
            CookieManager.getInstance().flush()
            advance(view, landedStep)
            return
        }
        if (attempt >= 24) {
            pendingStep = -1
            statusText?.text = "未取得${CampusService.labelOf(steps[landedStep])}会话"
            if (landedStep == 0 || landedStep == 1) {
                toast("未取得${CampusService.labelOf(steps[landedStep])}会话，请重试或改用应用内登录")
            } else {
                advance(view, landedStep)
            }
            return
        }
        main.postDelayed({ waitForCookieAndAdvance(view, landedStep, attempt + 1) }, 250L)
    }

    private fun grab(manual: Boolean) {
        if (finished) return
        val view = web ?: return
        val session = collectSession()
        if (session.isUsable &&
            SessionCookieFreshness.isReady(CampusService.EDU, session.edu) &&
            SessionCookieFreshness.isReady(CampusService.CARD, session.card)
        ) {
            finishWithSession(session)
            return
        }
        if (!manual) return
        val currentUrl = view.url
        if (campusHost(currentUrl) == CampusEndpoints.CAS_HOST.lowercase()) {
            toast("请先完成学校统一身份认证")
            return
        }
        if (stepIndex in steps.indices &&
            expectedHost(steps[stepIndex]).equals(campusHost(currentUrl), ignoreCase = true) &&
            serviceReady(steps[stepIndex])
        ) {
            advance(view, stepIndex)
            return
        }
        toast("还没取得完整登录态，请稍候再试")
    }

    private fun finishWithSession(session: CampusSession) {
        if (finished) return
        if (!session.isUsable ||
            !SessionCookieFreshness.isReady(CampusService.EDU, session.edu) ||
            !SessionCookieFreshness.isReady(CampusService.CARD, session.card)
        ) {
            statusText?.text = "未取得完整的校园服务会话"
            return
        }
        val store = (application as? LitApplication)?.container?.store ?: Store(applicationContext)
        runCatching {
            store.applyCampusSession(session, manual = true)
            CasAutoAuth.clearAutoBlockState(store, clearOkGap = true)
            pendingSsoCreds?.let { creds ->
                store.session.secrets.remember(SecretStore.Scope.Sso, creds.account, creds.password)
            }
        }.onFailure { e ->
            statusText?.text = e.message ?: "保存登录状态失败"
            return
        }
        finished = true
        AuthLog.record("CardLogin", "finish ok services=${session.availableServices}")
        setResult(RESULT_OK, Intent().putExtra(RESULT_COOKIE, session.card))
        finish()
    }

    private fun cancel() {
        if (finished) return
        finished = true
        AuthLog.record("CardLogin", "cancelled")
        setResult(RESULT_CANCELED)
        finish()
    }

    private fun maybeFillCas() {
        if (finished || !credentialsLoaded) return
        val view = web ?: return
        val url = view.url ?: return
        if (!SchoolWebHosts.isCasCredentialUrl(url)) return
        if (lastInjectedUrl == url) return
        lastInjectedUrl = url
        view.evaluateJavascript(
            casFillScript(ssoCredentials, "LitkoiCardBridge.saveSso(u.value, p.value)"),
            null,
        )
    }

    private fun campusHost(url: String?): String? =
        url?.let { runCatching { URI(it).host }.getOrNull()?.lowercase() }

    private fun expectedHost(service: String): String = when (service) {
        CampusService.EDU -> CampusEndpoints.EDU_HOST
        CampusService.CARD -> CampusEndpoints.CARD_HOST
        CampusService.POWER -> CampusEndpoints.POWER_HOST
        CampusService.CHECKIN -> CampusEndpoints.CHECKIN_HOST
        CampusService.CHAOXING -> "chaoxing.com"
        else -> CampusEndpoints.CAS_HOST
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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun applyBarAppearance(night: Boolean) {
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        insets.isAppearanceLightStatusBars = !night
        insets.isAppearanceLightNavigationBars = !night
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        web?.destroy()
        web = null
        super.onDestroy()
    }

    companion object {
        const val RESULT_COOKIE = "cardCookie"
    }
}
