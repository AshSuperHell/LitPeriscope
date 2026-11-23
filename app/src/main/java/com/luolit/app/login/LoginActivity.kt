package com.luolit.app.login

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.Log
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
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.luolit.app.data.CaptchaOcr
import com.luolit.app.data.LitApi
import com.luolit.app.data.SecretStore
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 内置登录页。
 *
 * 这里刻意留着原生 WebView + 手写布局，没有搬进 Compose：
 * 教务登录页是一整套第三方表单加验证码，系统 WebView 兼容性最好，
 * 也方便直接读到 HttpOnly 的 JSESSIONID。
 */
class LoginActivity : ComponentActivity() {

    private var web: WebView? = null
    private var finished = false

    /** 设置页存下的统一身份认证凭证；教务与校园卡共用这一对。 */
    @Volatile private var credentials: SecretStore.Credentials? = null
    @Volatile private var credentialsLoaded = false
    private var lastInjectedUrl: String? = null

    private var submits = 0
    private var refetches = 0
    @Volatile private var autoDone = false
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

        val title = TextView(this).apply {
            text = "登录教务系统"
            textSize = 16f
            setTextColor(textColor)
            setPadding(dp(4), 0, 0, 0)
            setTypeface(null, Typeface.BOLD)
        }
        bar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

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
                setOnClickListener { checkLogin(manual = true) }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)),
        )
        root.addView(
            bar,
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
            userAgentString = LitApi.UA
        }
        webView.addJavascriptInterface(Bridge(), "LuolitBridge")
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                // 新页面重新允许注入一次自动填表
                lastInjectedUrl = null
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                // 进到系统里就自动取一次，用户不用手动点「已完成」
                checkLogin(manual = false)
                maybeAutoFill()
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = false
        }

        root.addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        applyBarAppearance(night)
        webView.loadUrl(LitApi.BASE + "/")

        // 解密凭证可能比页面加载慢，谁先到都等另一个，见 maybeAutoFill
        io.execute {
            val loaded = runCatching {
                SecretStore(applicationContext).load(SecretStore.Scope.Edu)
            }.getOrNull()
            runOnUiThread {
                credentials = loaded
                credentialsLoaded = true
                maybeAutoFill()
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

    /*
     * ------------------------- 自动登录 -------------------------
     *
     * 流程：
     *   onPageFinished → 注入填表脚本（轮询 #L_account/#L_pass，必要时点「密码登录」页签）
     *   → 脚本回调 requestCaptcha → 原生 GET /yzm?d=... → ONNX 识别
     *   → 长度必须是 4，否则换图（最多 3 张）
     *   → 原生注入 XHR POST /new/login（密码 AES-ECB：key = 验证码 ×4，输出 hex）
     *   → 回调 onLoginResult：code >= 0 就等 Cookie 落盘后 checkLogin；验证码错最多再提 1 次
     *
     * 任何一步失败都只是把日志写进 Logcat（TAG=JwAutoLogin），页面仍可手动登录；
     * 没存过凭证时整段不启动。
     */

    private fun maybeAutoFill() {
        if (finished || autoDone || !credentialsLoaded) return
        val creds = credentials ?: return
        val view = web ?: return
        val url = view.url ?: return
        // 只在内置登录页注入；已经进 /new/ 就不要再打扰
        if (!url.startsWith(LitApi.BASE)) return
        if (url.contains("/new/") && !url.contains("login")) return
        if (lastInjectedUrl == url) return
        lastInjectedUrl = url
        Log.i(TAG, "注入自动填表脚本：$url")
        view.evaluateJavascript(fillScript(creds), null)
    }

    private fun fillScript(creds: SecretStore.Credentials): String {
        val account = JSONObject.quote(creds.account)
        val password = JSONObject.quote(creds.password)
        return """
            (function(){
              LuolitBridge.log('脚本开始执行');
              var tries=0;
              function tick(){
                var acc=document.querySelector('#L_account'), pwd=document.querySelector('#L_pass');
                if(acc&&pwd){
                  acc.value=$account;
                  pwd.value=$password;
                  acc.dispatchEvent(new Event('input',{bubbles:true}));
                  pwd.dispatchEvent(new Event('input',{bubbles:true}));
                  LuolitBridge.onFilled();
                  LuolitBridge.requestCaptcha();
                  return;
                }
                var tab=document.querySelector('.tab[for="login-mm"]');
                if(tab&&!tab.classList.contains('tab-selected')){ try{ tab.click(); }catch(e){} }
                if(++tries>25){ LuolitBridge.onUnavailable('找不到登录框'); return; }
                setTimeout(tick,200);
              }
              tick();
            })();
        """.trimIndent()
    }

    /** 取图 + 识别 + 提交。整段跑在 [io] 上，不碰主线程。 */
    private fun fetchAndTry() {
        if (autoDone || finished) return
        val creds = credentials ?: return

        var code: String? = null
        while (code == null || code.length != 4) {
            if (refetches >= MAX_REFETCH) {
                giveUp("验证码识别失败（已换 $refetches 张）")
                return
            }
            refetches++
            code = fetchCaptcha()
        }

        if (submits >= MAX_SUBMITS) {
            giveUp("提交次数用尽")
            return
        }
        submits++
        Log.i(TAG, "识别结果 '$code'，提交第 $submits 次")

        val encrypted = encryptJw(creds.password, code)
        val body = "account=" + URLEncoder.encode(creds.account, "UTF-8") +
            "&pwd=" + encrypted +
            "&verifycode=" + URLEncoder.encode(code, "UTF-8")
        runOnUiThread {
            if (!finished && !autoDone) {
                web?.evaluateJavascript(submitScript(body), null)
            }
        }
    }

    private fun fetchCaptcha(): String? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(LitApi.BASE + "/yzm?d=" + System.currentTimeMillis())
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", LitApi.UA)
                setRequestProperty("Referer", LitApi.BASE + "/")
                CookieManager.getInstance().getCookie(LitApi.BASE)?.let {
                    setRequestProperty("Cookie", it)
                }
            }
            if (conn.responseCode !in 200..299) return null
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size < 100) return null
            CaptchaOcr.recognize(applicationContext, bytes)?.trim()
        } catch (e: Exception) {
            Log.w(TAG, "取验证码失败：${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun submitScript(body: String): String = """
        (function(){
          var xhr=new XMLHttpRequest();
          xhr.open('POST','/new/login',true);
          xhr.setRequestHeader('Content-Type','application/x-www-form-urlencoded; charset=UTF-8');
          xhr.setRequestHeader('X-Requested-With','XMLHttpRequest');
          xhr.onload=function(){LuolitBridge.onLoginResult(xhr.responseText);};
          xhr.onerror=function(){LuolitBridge.onUnavailable('提交失败');};
          xhr.send(${JSONObject.quote(body)});
        })();
    """.trimIndent()

    private fun handleLoginResult(response: String) {
        if (autoDone || finished) return
        val result = runCatching { JSONObject(response) }.getOrNull()
        if (result == null) {
            giveUp("返回不是 JSON：${response.take(80)}")
            return
        }
        val code = result.optInt("code", -1)
        val message = result.optString("message")
        Log.i(TAG, "登录结果 code=$code message=$message")

        when {
            code >= 0 -> {
                // Cookie 可能晚一拍才写进 CookieManager，等两拍再判断
                val view = web
                view?.postDelayed({
                    checkLogin(manual = false)
                    if (!finished) {
                        view.postDelayed({ checkLogin(manual = false) }, 600)
                    }
                }, 300)
            }
            message.contains("验证码") && submits < MAX_SUBMITS -> io.execute { fetchAndTry() }
            code == -302 -> giveUp("需要手机扫码，请手动完成")
            else -> giveUp(message.ifBlank { "code=$code" })
        }
    }

    private fun giveUp(reason: String) {
        if (autoDone) return
        autoDone = true
        Log.w(TAG, "自动登录放弃：$reason")
        // 页面保持原样、学号密码已经填好：识别失败时提示一句，用户补验证码就能继续
        runOnUiThread { toast("自动登录未完成：$reason") }
    }

    /** 教务登录页的密码加密：key = 验证码 ×4，AES/ECB/PKCS5，输出小写 hex。 */
    private fun encryptJw(password: String, code: String): String {
        val key = (code + code + code + code).toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val bytes = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        return buildString(bytes.size * 2) {
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                append("0123456789abcdef"[v shr 4])
                append("0123456789abcdef"[v and 0x0F])
            }
        }
    }

    private inner class Bridge {
        @JavascriptInterface
        fun log(message: String) {
            Log.i(TAG, message)
        }

        @JavascriptInterface
        fun onFilled() {
            Log.i(TAG, "表单已填好，开始识别验证码")
        }

        @JavascriptInterface
        fun requestCaptcha() {
            io.execute { fetchAndTry() }
        }

        @JavascriptInterface
        fun onLoginResult(response: String) {
            runOnUiThread { handleLoginResult(response) }
        }

        @JavascriptInterface
        fun onUnavailable(message: String) {
            giveUp(message)
        }
    }

    private fun checkLogin(manual: Boolean) {
        if (finished) return
        val view = web ?: return
        val url = view.url ?: return
        if (!url.contains("/new/") || url.contains("login")) {
            if (manual) toast("还没登录成功，请先完成登录")
            return
        }
        val cookie = CookieManager.getInstance().getCookie(LitApi.BASE)
        if (cookie != null && cookie.contains("JSESSIONID")) {
            finishWith(cookie)
            return
        }
        // HttpOnly 的 Cookie 有时不在 getCookie 里，退回读 document.cookie
        view.evaluateJavascript("document.cookie") { value ->
            val js = value?.trim()?.trim('"')
            if (js != null && js.contains("JSESSIONID")) {
                finishWith(js)
            } else if (manual) {
                toast("没有取到登录态，请确认已经登录成功")
            }
        }
    }

    private fun finishWith(cookie: String) {
        if (finished) return
        finished = true
        setResult(RESULT_OK, Intent().putExtra(RESULT_COOKIE, cookie))
        finish()
    }

    private fun cancel() {
        if (finished) return
        finished = true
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

    override fun onDestroy() {
        io.shutdownNow()
        web?.destroy()
        web = null
        super.onDestroy()
    }

    private fun dp(value: Int): Int = Math.round(value * resources.displayMetrics.density)

    companion object {
        const val RESULT_COOKIE = "cookie"

        private const val TAG = "JwAutoLogin"
        /** 验证码错了最多再提一次，别把账号刷锁。 */
        private const val MAX_SUBMITS = 2
        /** 识别不出来就换图，最多看 3 张。 */
        private const val MAX_REFETCH = 3
    }
}
