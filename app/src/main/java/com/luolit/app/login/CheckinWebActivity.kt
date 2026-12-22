package com.luolit.app.login

import android.Manifest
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
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import com.luolit.app.core.data.campus.XsfwService
import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.DeviceLocation
import com.luolit.app.data.Store
import java.net.URI
import java.util.concurrent.Executors

/**
 * 官方智能查寝页面直达 WebView：
 *  - 共享 `CookieManager`（已有 TGC / 查寝会话可直达，过期时复用本地保存的统一身份账号密码自动填表）；
 *  - 对 `xsfw.sec.lit.edu.cn` 自动放行 `onGeolocationPermissionsShowPrompt`，避免「不在签到范围内」因弹窗未点引起；
 *  - 落地 `xsfw.sec.lit.edu.cn` 且拿到 `JSESSIONID + _WEU` 后立即同步落盘到 [SessionStore.xsfwCookie]。
 */
class CheckinWebActivity : ComponentActivity() {

    /** true = 查寝官方页（默认）；false = 复用容器的其它官方页（如澡堂 / 水控）。 */
    private var checkinMode = true
    private val logTag: String get() = if (checkinMode) "CheckinWeb" else "CampusWeb"
    private var web: WebView? = null
    private var updatedCookie = false
    /** 当前主框架是否停在 lit.edu.cn；跨域导航后桥方法不再执行。 */
    @Volatile private var trustedSchoolPage = false
    @Volatile private var ssoCredentials: SecretStore.Credentials? = null
    @Volatile private var pendingSsoCreds: SecretStore.Credentials? = null
    @Volatile private var credentialsLoaded = false
    private var lastInjectedUrl: String? = null
    private val io = Executors.newSingleThreadExecutor()

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        web?.reload()
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        checkinMode = intent.getBooleanExtra(EXTRA_CHECKIN_MODE, true)
        val pageUrl = intent.getStringExtra(EXTRA_URL) ?: XsfwService.CHECKIN_PAGE_URL
        val pageTitle = intent.getStringExtra(EXTRA_TITLE) ?: "智能查寝"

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
                text = pageTitle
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
                text = "刷新"
                isAllCaps = false
                textSize = 14f
                setOnClickListener { web?.reload() }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)),
        )
        bar.addView(
            Button(this).apply {
                text = "完成"
                isAllCaps = false
                textSize = 14f
                setOnClickListener { finishWithResult() }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)),
        )
        root.addView(
            bar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        root.addView(
            TextView(this).apply {
                text = if (checkinMode) {
                    "已自动放行本页定位权限；完成后点右上角「完成」即可回传登录态并刷新查寝状态"
                } else {
                    "已用现有登录态打开官方页；完成后点右上角「完成」返回并刷新"
                }
                textSize = 12f
                setTextColor(hintColor)
                setPadding(dp(18), dp(6), dp(18), dp(6))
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
            // WebSQL 已废弃且这些页面不用它；保留开关只会多一条 lint 警告
            setGeolocationEnabled(true)
            // 用水 / 澡堂这套页面在普通浏览器 UA 下会 404「请使用微信客户端访问」，
            // 这里补上微信标识，让官方页按微信内置浏览器渲染。
            if (!checkinMode) {
                userAgentString = userAgentString + " MicroMessenger/8.0.50.2701(0x2800323F) " +
                    "NetType/WIFI Language/zh_CN"
            }
        }
        webView.addJavascriptInterface(CasBridge(), "LuolitCheckinBridge")
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?,
            ) {
                val host = runCatching { URI.create(origin ?: "").host }.getOrNull()
                val allowed = host.equals(XsfwService.HOST, ignoreCase = true) ||
                    origin?.contains(XsfwService.HOST, ignoreCase = true) == true
                callback?.invoke(origin, allowed, false)
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                trustedSchoolPage = SchoolWebHosts.isSchoolUrl(url)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                trustedSchoolPage = SchoolWebHosts.isSchoolUrl(url)
                val host = runCatching { URI.create(url ?: "").host }.getOrNull()
                AuthLog.record(logTag, "pageFinished url=${AuthLog.sanitizeUrl(url)}")
                if (host.equals(CardApi.CAS_HOST, ignoreCase = true)) {
                    maybeFillCas()
                    return
                }
                flushPendingSsoIfNeeded()
                if (checkinMode && host.equals(XsfwService.HOST, ignoreCase = true)) {
                    val cookie = CookieManager.getInstance().getCookie(XsfwService.SERVICE_URL)
                    if (XsfwService.hasSession(cookie)) {
                        updatedCookie = true
                        io.execute {
                            Store(applicationContext).session.xsfwCookie = cookie!!
                        }
                        AuthLog.record("CheckinWeb", "session captured keys=${AuthLog.cookieKeys(cookie)}")
                    }
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                if (SchoolWebHosts.isSchoolUrl(request.url.toString())) return false
                AuthLog.record(logTag, "blocked navigation host=${request.url.host}")
                return true
            }
        }

        root.addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        applyBarAppearance(night)

        if (checkinMode && !DeviceLocation.hasPermission(this)) {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }

        if (checkinMode) {
            AuthLog.record(logTag, "open xsfw WebView")
        } else {
            AuthLog.record(logTag, "open webview url=${AuthLog.sanitizeUrl(pageUrl)}")
        }
        webView.loadUrl(pageUrl)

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
                    if (view != null && view.canGoBack()) view.goBack() else finishWithResult()
                }
            },
        )
    }

    private fun finishWithResult() {
        // 只有查寝模式才把 xsfw 会话写回；澡堂等页面用的是同一份 ecard 会话，不需要落盘
        if (checkinMode) {
            val cookie = CookieManager.getInstance().getCookie(XsfwService.SERVICE_URL)
            if (XsfwService.hasSession(cookie)) {
                updatedCookie = true
                Store(applicationContext).session.xsfwCookie = cookie!!
            }
        }
        setResult(if (updatedCookie) RESULT_OK else RESULT_CANCELED, Intent())
        finish()
    }

    private fun maybeFillCas() {
        if (!credentialsLoaded) return
        val view = web ?: return
        val url = view.url ?: return
        if (!url.contains(CardApi.CAS_HOST)) return
        if (lastInjectedUrl == url) return
        lastInjectedUrl = url
        view.evaluateJavascript(
            casFillScript(ssoCredentials, "LuolitCheckinBridge.saveSso(u.value, p.value)"),
            null,
        )
    }

    private fun flushPendingSsoIfNeeded() {
        val creds = pendingSsoCreds ?: return
        pendingSsoCreds = null
        io.execute {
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
            AuthLog.record(logTag, "save sso creds ok=$saved")
        }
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

    override fun onResume() {
        super.onResume()
        if (checkinMode) isCheckinActive = true
    }

    override fun onPause() {
        if (checkinMode) isCheckinActive = false
        super.onPause()
    }

    override fun onDestroy() {
        if (checkinMode) isCheckinActive = false
        // 用 shutdown() 而非 shutdownNow()，确保离开 CAS 页触发的加密落盘执行完毕。
        io.shutdown()
        web?.destroy()
        web = null
        super.onDestroy()
    }

    companion object {
        /** 用户当前是否停留在查寝页面，供后台探针避免重复弹补漏通知。 */
        @Volatile var isCheckinActive: Boolean = false

        /** 要打开的官方页地址；不传则打开查寝页。 */
        const val EXTRA_URL = "official_url"

        /** 顶栏标题；不传则显示「智能查寝」。 */
        const val EXTRA_TITLE = "official_title"

        /** true（默认）= 查寝模式：申请定位、把 xsfw 会话落盘；false = 普通官方页。 */
        const val EXTRA_CHECKIN_MODE = "official_checkin_mode"
    }
}
