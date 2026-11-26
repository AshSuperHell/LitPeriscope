package com.luolit.app.login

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
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.luolit.app.data.ApiException
import com.luolit.app.data.AuthLog
import com.luolit.app.data.CardApi
import com.luolit.app.data.CardService
import com.luolit.app.data.SecretStore
import com.luolit.app.data.ZhydService
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * 校园卡绑定页：只做一件事 —— 让用户登录一次，然后把 cookie 交回去。
 *
 * 为什么还是 WebView，而不是像课表那样直接发请求：
 * 一校通走学校统一身份认证（[CardApi.CAS_HOST]），登录页带**验证码和设备指纹**，
 * 没有纯接口的登录办法。
 *
 * 但余额不在这里读。实测只要拿到 `ecard` 域的 JSESSIONID，直接 GET 首页就是带余额的
 * 完整 HTML，所以解析交给 [com.luolit.app.data.CardService]——刷新不用再开这个页面，
 * 解析规则也能单测。这里只负责「登录」这一件难事。
 *
 * 和 [LoginActivity] 的差别只有 URL 白名单和域名；取消/已完成、返回键、
 * HttpOnly cookie 兜底一律照抄，免得两套登录行为不一致。
 */
class CardLoginActivity : ComponentActivity() {

    private var web: WebView? = null
    private var finished = false

    /** 自动取 cookie 只试一次；失败后不打扰，用户可点「已完成」再来一次。 */
    private var autoTried = false

    /** 正在后台验 cookie，避免连点两次「已完成」发两个请求。 */
    private var verifying = false

    @Volatile private var ssoCredentials: SecretStore.Credentials? = null
    @Volatile private var credentialsLoaded = false
    @Volatile private var rememberEnabled = true
    private var lastInjectedUrl: String? = null
    private val io = Executors.newSingleThreadExecutor()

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

        // 说清楚「停在哪里算登录成功」，否则用户不知道什么时候可以退出
        root.addView(
            TextView(this).apply {
                text = "用学号登录学校统一身份认证。进到「校园虚拟卡服务平台」看到余额后会自动返回"
                textSize = 12f
                setTextColor(hintColor)
                setPadding(dp(18), dp(8), dp(18), dp(4))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        val saveBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(14), dp(6))
            setBackgroundColor(bgColor)
        }
        saveBar.addView(
            CheckBox(this).apply {
                text = "记住账号密码（仅加密存本机，不上传）"
                textSize = 12f
                isChecked = true
                setTextColor(hintColor)
                setOnCheckedChangeListener { _, checked ->
                    rememberEnabled = checked
                    if (!checked) {
                        ssoCredentials = null
                        io.execute { runCatching { SecretStore(applicationContext).forget(SecretStore.Scope.Sso) } }
                    }
                }
            },
        )
        root.addView(
            saveBar,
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
            // 不套用教务的 UA：一校通是移动端 H5，用系统 WebView 默认 UA 才拿得到移动版
        }
        webView.addJavascriptInterface(CasBridge(), "LuolitCardBridge")
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                val matched = CardApi.isLoggedInUrl(url)
                AuthLog.record("CardLogin", "pageFinished url=${AuthLog.sanitizeUrl(url)} matched=$matched")
                if (!matched) {
                    maybeFillCas()
                    return
                }
                if (finished || autoTried) return
                autoTried = true
                // 落地后页面还会跑一段前端脚本，稍等一下再取，免得拿到登录跳转中途的 cookie
                view.postDelayed({ grab(manual = false) }, 500)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = false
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

    /**
     * 取 `ecard` 域的 cookie，并**当场验证一次**。
     *
     * 先问 [CookieManager]，拿不到再退回 `document.cookie`：JSESSIONID 是 HttpOnly 的，
     * 个别 WebView 版本不会把它给 `getCookie`。
     *
     * 拿到之后必须真去请求一次首页：「有 cookie」不等于「cookie 能用」——CAS 刚回跳的那一瞬间
     * 可能还没种上、或者种的是半截会话。不验证就返回，用户会在概览上看到一个永远读不出数的
     * 卡片，还不知道该怪谁。验证失败就留在这个页面，让他重试或取消。
     */
    private fun grab(manual: Boolean) {
        if (finished) return
        val view = web ?: return
        if (!manual && !CardApi.isLoggedInUrl(view.url)) return

        val cookie = CookieManager.getInstance().getCookie(CardApi.BASE)
        val idsKeys = AuthLog.cookieKeys(
            runCatching { CookieManager.getInstance().getCookie("http://${CardApi.CAS_HOST}/authserver/") }.getOrNull(),
        )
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

    /** 拿 cookie 去要一次余额；能读到才算绑定成功。 */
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
            runOnUiThread {
                verifying = false
                when {
                    failure == null -> finishWith(cookie)
                    // 自动那一次失败不打扰用户（可能只是慢）；手动点的要明确说一声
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

    private fun maybeFillCas() {
        if (finished || !credentialsLoaded) return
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
                  if(u&&p&&u.value&&p.value) LuolitCardBridge.saveSso(u.value, p.value);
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
            if (!rememberEnabled || user.isEmpty() || password.isEmpty()) return
            val creds = SecretStore.Credentials(user, password)
            ssoCredentials = creds
            io.execute {
                runCatching { SecretStore(applicationContext).remember(SecretStore.Scope.Sso, user, password) }
            }
        }
    }

    override fun onDestroy() {
        io.shutdownNow()
        web?.destroy()
        web = null
        super.onDestroy()
    }

    private fun dp(value: Int): Int = Math.round(value * resources.displayMetrics.density)

    companion object {
        const val RESULT_COOKIE = "cardCookie"
    }
}
