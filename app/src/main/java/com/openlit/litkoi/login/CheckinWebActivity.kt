package com.openlit.litkoi.login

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
import com.openlit.litkoi.core.data.campus.AttendanceService
import com.openlit.litkoi.core.data.campus.XsfwService
import com.openlit.litkoi.core.data.card.CardApi
import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.core.data.security.SecretStore
import com.openlit.litkoi.data.DeviceLocation
import com.openlit.litkoi.data.Store
import java.net.URI
import java.util.concurrent.Executors

//对 xsfw.sec.lit.edu.cn 自动放行 onGeolocationPermissionsShowPrompt，避免「不在签到范围内」因弹窗未点引起
class CheckinWebActivity : ComponentActivity() {

    private var checkinMode = true
    private var attendanceMode = false
    private val logTag: String
        get() = when {
            attendanceMode -> "AttendanceWeb"
            checkinMode -> "CheckinWeb"
            else -> "CampusWeb"
        }
    private val sessionCookieUrl: String
        get() = if (attendanceMode) AttendanceService.SERVICE_URL else XsfwService.SERVICE_URL
    private var web: WebView? = null
    private var updatedCookie = false
    private var queuedCookie: String? = null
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
        attendanceMode = intent.getBooleanExtra(EXTRA_ATTENDANCE_MODE, false)
        val pageUrl = intent.getStringExtra(EXTRA_URL) ?: if (attendanceMode) {
            AttendanceService.PAGE_URL
        } else {
            XsfwService.CHECKIN_PAGE_URL
        }
        val pageTitle = intent.getStringExtra(EXTRA_TITLE) ?: if (attendanceMode) "官方签到" else "智能查寝"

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
                text = when {
                    attendanceMode -> "已自动放行本页定位权限；完成后点右上角「完成」即可回传登录态并刷新签到状态"
                    checkinMode -> "已自动放行本页定位权限；完成后点右上角「完成」即可回传登录态并刷新查寝状态"
                    else -> "已用现有登录态打开官方页；完成后点右上角「完成」返回并刷新"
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
            allowFileAccess = false
            allowContentAccess = false
            javaScriptEnabled = true
            domStorageEnabled = true
            setGeolocationEnabled(true)
            if (!checkinMode && !attendanceMode) {
                userAgentString = userAgentString + " MicroMessenger/8.0.50.2701(0x2800323F) " +
                    "NetType/WIFI Language/zh_CN"
            }
        }
        webView.addJavascriptInterface(CasBridge(), "LitkoiCheckinBridge")
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?,
            ) {
                val allowed = SchoolWebHosts.isHttpsHost(origin, XsfwService.HOST)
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
                if ((checkinMode || attendanceMode) && host.equals(XsfwService.HOST, ignoreCase = true)) {
                    val cookie = CookieManager.getInstance().getCookie(sessionCookieUrl)
                    if (XsfwService.hasSession(cookie)) {
                        persistSession(cookie!!)
                        AuthLog.record(logTag, "session captured keys=${AuthLog.cookieKeys(cookie)}")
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

        if ((checkinMode || attendanceMode) && !DeviceLocation.hasPermission(this)) {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }

        if (checkinMode || attendanceMode) {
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
        if ((checkinMode || attendanceMode) && SchoolWebHosts.isHttpsHost(web?.url, XsfwService.HOST)) {
            val cookie = CookieManager.getInstance().getCookie(sessionCookieUrl)
            if (cookie != null && XsfwService.hasSession(cookie)) persistSession(cookie)
        }
        io.execute {
            runOnUiThread {
                setResult(if (updatedCookie) RESULT_OK else RESULT_CANCELED, Intent())
                finish()
            }
        }
    }

    private fun maybeFillCas() {
        if (!credentialsLoaded) return
        val view = web ?: return
        val url = view.url ?: return
        if (!SchoolWebHosts.isCasCredentialUrl(url)) return
        if (lastInjectedUrl == url) return
        lastInjectedUrl = url
        view.evaluateJavascript(
            casFillScript(ssoCredentials, "LitkoiCheckinBridge.saveSso(u.value, p.value)"),
            null,
        )
    }

    private fun persistSession(cookie: String) {
        val creds = pendingSsoCreds
        if (cookie == queuedCookie && creds == null) return
        queuedCookie = cookie
        pendingSsoCreds = null
        io.execute {
            val container = (application as com.openlit.litkoi.LitApplication).container
            runCatching {
                if (creds != null) {
                    kotlinx.coroutines.runBlocking { container.sso.saveCredentials(creds) }
                }
                if (attendanceMode) {
                    container.store.session.attendanceCookie = cookie
                } else {
                    container.store.session.xsfwCookie = cookie
                }
            }.onSuccess { runOnUiThread { updatedCookie = true } }
                .onFailure {
                    AuthLog.record(logTag, "保存${if (attendanceMode) "签到" else "查寝"}会话失败：${it.message}")
                }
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
        if (checkinMode && !attendanceMode) isCheckinActive = true
    }

    override fun onPause() {
        if (checkinMode && !attendanceMode) isCheckinActive = false
        super.onPause()
    }

    override fun onDestroy() {
        if (checkinMode && !attendanceMode) isCheckinActive = false
        //让已经排队的会话保存完成。
        io.shutdown()
        web?.destroy()
        web = null
        super.onDestroy()
    }

    companion object {
        @Volatile var isCheckinActive: Boolean = false

        const val EXTRA_URL = "official_url"

        const val EXTRA_TITLE = "official_title"

        const val EXTRA_CHECKIN_MODE = "official_checkin_mode"

        const val EXTRA_ATTENDANCE_MODE = "official_attendance_mode"
    }
}
