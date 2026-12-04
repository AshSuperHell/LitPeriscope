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
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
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
import org.json.JSONObject

/**
 * 官方智能查寝页面直达 WebView：
 *  - 共享 `CookieManager`（已有 TGC / 查寝会话可直达，过期时复用本地保存的统一身份账号密码自动填表）；
 *  - 对 `xsfw.sec.lit.edu.cn` 自动放行 `onGeolocationPermissionsShowPrompt`，避免「不在签到范围内」因弹窗未点引起；
 *  - 落地 `xsfw.sec.lit.edu.cn` 且拿到 `JSESSIONID + _WEU` 后立即同步落盘到 [SessionStore.xsfwCookie]。
 */
class CheckinWebActivity : ComponentActivity() {

    private var web: WebView? = null
    private var updatedCookie = false
    @Volatile private var ssoCredentials: SecretStore.Credentials? = null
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

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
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
        applyInsets(root)

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(6), dp(8), dp(6))
            setBackgroundColor(barColor)
        }

        bar.addView(
            TextView(this).apply {
                text = "智能查寝"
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
                text = "已自动放行本页定位权限；完成后点右上角「完成」即可回传登录态并刷新查寝状态"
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
            databaseEnabled = true
            setGeolocationEnabled(true)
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
            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                val host = runCatching { URI.create(url ?: "").host }.getOrNull()
                AuthLog.record("CheckinWeb", "pageFinished url=${AuthLog.sanitizeUrl(url)}")
                if (host.equals(CardApi.CAS_HOST, ignoreCase = true)) {
                    maybeFillCas()
                    return
                }
                if (host.equals(XsfwService.HOST, ignoreCase = true)) {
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

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = false
        }

        root.addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        applyBarAppearance(night)

        if (!DeviceLocation.hasPermission(this)) {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }

        AuthLog.record("CheckinWeb", "open xsfw WebView")
        webView.loadUrl(XsfwService.CHECKIN_PAGE_URL)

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
        val cookie = CookieManager.getInstance().getCookie(XsfwService.SERVICE_URL)
        if (XsfwService.hasSession(cookie)) {
            updatedCookie = true
            Store(applicationContext).session.xsfwCookie = cookie!!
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
        val creds = ssoCredentials
        val account = JSONObject.quote(creds?.account ?: "")
        val password = JSONObject.quote(creds?.password ?: "")
        val hasCreds = creds != null
        val script = """
            (function(){
              var acc=document.querySelector('#username');
              var pwd=document.querySelector('#password');
              if(acc&&pwd&&$hasCreds){
                if(!acc.value){
                  acc.value=$account;
                  acc.dispatchEvent(new Event('input',{bubbles:true}));
                }
                if(!pwd.value){
                  pwd.value=$password;
                  pwd.dispatchEvent(new Event('input',{bubbles:true}));
                }
              }
              var f=document.querySelector('#form')||document.querySelector('form');
              if(f&&!f.__luolitSsoBound){
                f.__luolitSsoBound=true;
                var save=function(){
                  var u=document.querySelector('#username'), p=document.querySelector('#password');
                  if(u&&p&&u.value&&p.value) LuolitCheckinBridge.saveSso(u.value, p.value);
                };
                f.addEventListener('submit', save, true);
                f.addEventListener('click', function(ev){
                  var t=ev.target&&ev.target.closest?ev.target.closest('button,input[type=submit],.btn'):null;
                  if(t) save();
                }, true);
              }
            })();
        """.trimIndent()
        view.evaluateJavascript(script, null)
    }

    private inner class CasBridge {
        @JavascriptInterface
        fun saveSso(account: String, password: String) {
            val user = account.trim()
            if (user.isEmpty() || password.isEmpty()) return
            val creds = SecretStore.Credentials(user, password)
            ssoCredentials = creds
            io.execute {
                runCatching { SecretStore(applicationContext).remember(SecretStore.Scope.Sso, user, password) }
            }
        }
    }

    private fun applyBarAppearance(night: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val controller: WindowInsetsController = window.insetsController ?: return
        val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        controller.setSystemBarsAppearance(if (night) 0 else light, light)
    }

    private fun applyInsets(view: View) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        view.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun dp(value: Int): Int = Math.round(value * resources.displayMetrics.density)

    override fun onDestroy() {
        io.shutdownNow()
        web?.destroy()
        web = null
        super.onDestroy()
    }
}
