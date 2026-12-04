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
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.jw.JwAuth
import com.luolit.app.core.data.net.LitApi
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.core.model.User
import com.luolit.app.data.CaptchaOcr
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import org.json.JSONObject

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
    @Volatile private var verifying = false

    /** 设置页或登录页存下的本地凭证；教务与统一身份各存各的，绝不上传。 */
    @Volatile private var credentials: SecretStore.Credentials? = null
    @Volatile private var ssoCredentials: SecretStore.Credentials? = null
    @Volatile private var credentialsLoaded = false
    @Volatile private var rememberEnabled = true
    private var rememberCheck: CheckBox? = null
    private var lastInjectedUrl: String? = null
    private var lastVerifiedTryUrl: String? = null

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

        val saveBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(2), dp(14), dp(6))
            setBackgroundColor(barColor)
        }
        val check = CheckBox(this).apply {
            text = "记住账号密码（仅加密存本机，不上传）"
            textSize = 12f
            isChecked = true
            setTextColor(if (night) 0xFFB0B0B6.toInt() else 0xFF55555C.toInt())
            setOnCheckedChangeListener { _, checked ->
                rememberEnabled = checked
                if (!checked) {
                    credentials = null
                    io.execute { runCatching { SecretStore(applicationContext).forget(SecretStore.Scope.Edu) } }
                }
            }
        }
        rememberCheck = check
        saveBar.addView(check)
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
                if (!finished && isEduLoggedInUrl(url)) {
                    view.postDelayed({ if (!finished && !verifying) checkLogin(manual = false) }, 750)
                }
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
            val store = SecretStore(applicationContext)
            val loadedEdu = runCatching { store.load(SecretStore.Scope.Edu) }.getOrNull()
            val loadedSso = runCatching { store.load(SecretStore.Scope.Sso) }.getOrNull()
            runOnUiThread {
                credentials = loadedEdu
                ssoCredentials = loadedSso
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
        if (finished || !credentialsLoaded) return
        val view = web ?: return
        val url = view.url ?: return
        if (isEduLoggedInUrl(url)) return
        if (lastInjectedUrl == url) return
        lastInjectedUrl = url

        if (url.contains("ids.lit.edu.cn/authserver")) {
            view.evaluateJavascript(casFillScript(ssoCredentials), null)
            return
        }
        if (!url.startsWith(LitApi.BASE)) return
        val creds = credentials
        val canAutoSubmit = creds != null && !autoDone
        Log.i(TAG, "注入教务填表/记忆脚本：$url hasCreds=${creds != null}")
        view.evaluateJavascript(fillScript(creds, canAutoSubmit), null)
    }

    private fun casFillScript(creds: SecretStore.Credentials?): String {
        val account = JSONObject.quote(creds?.account ?: "")
        val password = JSONObject.quote(creds?.password ?: "")
        val hasCreds = creds != null
        return """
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
              if(f&&!f.__luolitBound){
                f.__luolitBound=true;
                var save=function(){
                  var u=document.querySelector('#username'), p=document.querySelector('#password');
                  if(u&&p&&u.value&&p.value) LuolitBridge.saveFormCredentials('sso', u.value, p.value);
                };
                f.addEventListener('submit', save, true);
                f.addEventListener('click', function(ev){
                  var t=ev.target&&ev.target.closest?ev.target.closest('button,input[type=submit],.btn'):null;
                  if(t) save();
                }, true);
              }
            })();
        """.trimIndent()
    }

    private fun fillScript(creds: SecretStore.Credentials?, autoSubmit: Boolean): String {
        val account = JSONObject.quote(creds?.account ?: "")
        val password = JSONObject.quote(creds?.password ?: "")
        val shouldFill = creds != null
        return """
            (function(){
              if(!window.__luolitSaveBound){
                window.__luolitSaveBound=true;
                var capture=function(){
                  var u=document.querySelector('#L_account'), p=document.querySelector('#L_pass');
                  if(u&&p&&u.value&&p.value) LuolitBridge.saveFormCredentials('edu', u.value, p.value);
                };
                document.addEventListener('submit', capture, true);
                document.addEventListener('click', function(ev){
                  var btn=ev.target&&ev.target.closest?ev.target.closest('button[lay-filter="login"],.layui-btn'):null;
                  if(btn) capture();
                }, true);
              }
              if(!$shouldFill) return;
              LuolitBridge.log('脚本开始执行');
              var tries=0;
              function tick(){
                var acc=document.querySelector('#L_account'), pwd=document.querySelector('#L_pass');
                if(acc&&pwd){
                  if(!acc.value){
                    acc.value=$account;
                    acc.dispatchEvent(new Event('input',{bubbles:true}));
                  }
                  if(!pwd.value){
                    pwd.value=$password;
                    pwd.dispatchEvent(new Event('input',{bubbles:true}));
                  }
                  LuolitBridge.onFilled();
                  if($autoSubmit) LuolitBridge.requestCaptcha();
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

        val encrypted = JwAuth.encryptPassword(creds.password, code)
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
                // Cookie 可能晚一拍才写进 CookieManager，先跳进系统内页再验证 Cookie
                val view = web
                view?.postDelayed({
                    if (finished) return@postDelayed
                    if (!isEduLoggedInUrl(view.url)) {
                        view.loadUrl(LitApi.BASE + "/new/welcome.page")
                    } else {
                        checkLogin(manual = false)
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

        @JavascriptInterface
        fun saveFormCredentials(scopeName: String, account: String, password: String) {
            val user = account.trim()
            if (!rememberEnabled || user.isEmpty() || password.isEmpty()) return
            val scope = if (scopeName == "sso") SecretStore.Scope.Sso else SecretStore.Scope.Edu
            val creds = SecretStore.Credentials(user, password)
            if (scope == SecretStore.Scope.Edu) credentials = creds else ssoCredentials = creds
            io.execute {
                runCatching { SecretStore(applicationContext).remember(scope, user, password) }
            }
        }

        @JavascriptInterface
        fun onWebProbe(status: Int, preview: String, docCookie: String) {
            handleWebProbe(status, preview)
        }
    }

    private fun checkLogin(manual: Boolean) {
        if (finished) return
        val view = web ?: return
        val url = view.url ?: return
        if (!isEduLoggedInUrl(url)) {
            if (manual) toast("还没登录成功，请先完成登录")
            return
        }
        val cm = CookieManager.getInstance()
        runCatching { cm.flush() }
        val candidates = collectCookieCandidates(
            cm.getCookie(url),
            cm.getCookie(LitApi.BASE + "/new/desktop/getCalendar"),
            cm.getCookie(LitApi.BASE + "/new/welcome.page"),
            cm.getCookie(LitApi.BASE + "/new/"),
            cm.getCookie(LitApi.BASE),
            cm.getCookie("http://lljw.lit.edu.cn/"),
        )
        if (candidates.isNotEmpty()) {
            verifyThenFinish(candidates, url, manual)
            return
        }
        // HttpOnly 之外的补充 Cookie 读 document.cookie 兜底
        view.evaluateJavascript("document.cookie") { value ->
            val js = value?.trim()?.trim('"')?.replace("\\u003d", "=")?.replace("\\u0026", "&")
            val combined = collectCookieCandidates(js)
            if (combined.isNotEmpty()) {
                verifyThenFinish(combined, url, manual)
            } else if (manual) {
                toast("没有取到登录态，请确认已经登录成功")
            }
        }
    }

    private fun collectCookieCandidates(vararg rawStrings: String?): List<String> {
        val out = linkedSetOf<String>()
        for (raw in rawStrings) {
            val s = raw?.trim().orEmpty()
            if (s.contains("JSESSIONID")) out += s
        }
        val firstWins = mergeCookiesFirst(*rawStrings)
        if (firstWins.contains("JSESSIONID")) out += firstWins
        val lastWins = mergeCookies(*rawStrings)
        if (lastWins.contains("JSESSIONID")) out += lastWins
        for (raw in rawStrings) {
            if (raw.isNullOrBlank()) continue
            for (part in raw.split(";")) {
                val trimmed = part.trim()
                if (trimmed.startsWith("JSESSIONID=") && trimmed.length > "JSESSIONID=".length) {
                    out += trimmed
                }
            }
        }
        return out.toList()
    }

    /** 必须先通过 `/new/desktop/getCalendar` 验证，多候选 Cookie 逐一试探，必要时探查 WebView 自身请求。 */
    private fun verifyThenFinish(candidates: List<String>, pageUrl: String, manual: Boolean) {
        if (finished || verifying) return
        verifying = true
        io.execute {
            val today = java.time.LocalDate.now()
            val tomorrow = today.plusDays(1)
            var okCookie: String? = null
            var lastErr = "登录态验证未通过"
            for (candidate in candidates) {
                try {
                    kotlinx.coroutines.runBlocking { LitApi(candidate).calendar(today, tomorrow) }
                    okCookie = candidate
                    break
                } catch (e: Exception) {
                    lastErr = e.message ?: "网络请求失败"
                }
            }
            runOnUiThread {
                verifying = false
                if (finished) return@runOnUiThread
                AuthLog.record(
                    "JwLogin",
                    "verify ok=${okCookie != null} tried=${candidates.size} url=${AuthLog.sanitizeUrl(pageUrl)} res=${if (okCookie != null) "ok" else lastErr} manual=$manual",
                )
                if (okCookie != null) {
                    finishWith(okCookie)
                    return@runOnUiThread
                }
                probeWebViewCalendar(pageUrl, manual, lastErr)
            }
        }
    }

    private fun probeWebViewCalendar(pageUrl: String, manual: Boolean, apiErr: String) {
        val view = web ?: return
        val today = java.time.LocalDate.now()
        val body = "d1=${today}%2000%3A00%3A00&d2=${today.plusDays(1)}%2023%3A59%3A59"
        val script = """
            (function(){
              try {
                var x = new XMLHttpRequest();
                x.open('POST', '/new/desktop/getCalendar', true);
                x.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded; charset=UTF-8');
                x.setRequestHeader('X-Requested-With', 'XMLHttpRequest');
                x.onload = function(){
                  LuolitBridge.onWebProbe(x.status, (x.responseText||'').slice(0, 140), document.cookie||'');
                };
                x.onerror = function(){
                  LuolitBridge.onWebProbe(-1, 'xhr-error', document.cookie||'');
                };
                x.send('$body');
              } catch(e) {
                LuolitBridge.onWebProbe(-2, String(e), '');
              }
            })();
        """.trimIndent()
        pendingProbeManual = manual
        pendingProbeApiErr = apiErr
        pendingProbeUrl = pageUrl
        view.evaluateJavascript(script, null)
    }

    @Volatile private var pendingProbeManual = false
    @Volatile private var pendingProbeApiErr = ""
    @Volatile private var pendingProbeUrl = ""

    private fun handleWebProbe(status: Int, preview: String) {
        val cleanPreview = preview.replace("\n", " ").replace("\r", " ")
        val isJsonArr = cleanPreview.trimStart().startsWith("[")
        AuthLog.record("JwLogin", "webProbe status=$status jsonArr=$isJsonArr url=${AuthLog.sanitizeUrl(pendingProbeUrl)} preview=${cleanPreview.take(80)}")
        runOnUiThread {
            if (finished) return@runOnUiThread
            if (isJsonArr && lastVerifiedTryUrl != pendingProbeUrl) {
                lastVerifiedTryUrl = pendingProbeUrl
                // WebView 自身已拿到课表数据，说明 CookieManager 刚刚落盘或有路径差异，稍等后再收一次
                runCatching { CookieManager.getInstance().flush() }
                web?.postDelayed({ checkLogin(manual = pendingProbeManual) }, 450)
                return@runOnUiThread
            }
            if (pendingProbeManual) {
                toast("登录态还没生效：$pendingProbeApiErr")
            }
            autoDone = false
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

        /** 只放行已离开 `login` / `ssoLogin` 页的教务 `/new/` 系统内页。 */
        internal fun isEduLoggedInUrl(url: String?): Boolean {
            if (url.isNullOrBlank() || !url.startsWith(LitApi.BASE)) return false
            val path = runCatching { java.net.URI(url).path }.getOrNull().orEmpty()
            return path.contains("/new/") && !path.contains("login", ignoreCase = true)
        }

        /** 按顺序合并多路径 Cookie，同键值保留首次（更具体路径）的取值。 */
        internal fun mergeCookiesFirst(vararg headers: String?): String {
            val map = linkedMapOf<String, String>()
            for (header in headers) {
                if (header.isNullOrBlank()) continue
                for (part in header.split(";")) {
                    val trimmed = part.trim()
                    val eq = trimmed.indexOf('=')
                    if (eq <= 0) continue
                    val name = trimmed.substring(0, eq).trim()
                    val value = trimmed.substring(eq + 1).trim()
                    if (name.isNotEmpty() && !map.containsKey(name)) map[name] = value
                }
            }
            return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }

        /** 按顺序合并多路径 Cookie，同键值由后传入项覆盖。 */
        internal fun mergeCookies(vararg headers: String?): String {
            val map = linkedMapOf<String, String>()
            for (header in headers) {
                if (header.isNullOrBlank()) continue
                for (part in header.split(";")) {
                    val trimmed = part.trim()
                    val eq = trimmed.indexOf('=')
                    if (eq <= 0) continue
                    val name = trimmed.substring(0, eq).trim()
                    val value = trimmed.substring(eq + 1).trim()
                    if (name.isNotEmpty()) map[name] = value
                }
            }
            return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }
    }
}
