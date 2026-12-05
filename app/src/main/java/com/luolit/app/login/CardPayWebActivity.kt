package com.luolit.app.login

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.security.NetworkSecurityPolicy
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.jw.AuthLog

class CardPayWebActivity : ComponentActivity() {
    private lateinit var webContainer: FrameLayout
    private val pages = mutableListOf<WebView>()
    private var initialUrl = ""
    private var waitingForExternalReturn = false
    private var pausedForExternal = false
    private var autoLaunchedAbc = false
    private val night: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initialUrl = intent.getStringExtra(EXTRA_PAY_URL).orEmpty()
        if (initialUrl.isBlank()) {
            finish()
            return
        }
        if (!canLoadInWebView(initialUrl.toUri())) {
            waitingForExternalReturn = savedInstanceState?.getBoolean(STATE_EXTERNAL_RETURN) ?: openExternal(this, initialUrl)
            pausedForExternal = savedInstanceState != null && waitingForExternalReturn
            if (!waitingForExternalReturn) finish()
            return
        }

        enableEdgeToEdge()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (night) 0xFF1C1C1E.toInt() else Color.WHITE)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(4), 0)
            addView(TextView(context).apply {
                text = intent.getStringExtra(EXTRA_TITLE) ?: "校园卡充值 · 农行掌银"
                textSize = 16f
                setTextColor(if (night) 0xFFF5F5F7.toInt() else 0xFF1D1D1F.toInt())
                setTypeface(null, Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(toolbarButton("浏览器打开") {
                val url = pages.lastOrNull()?.url?.takeIf { isWebUrl(it) } ?: initialUrl
                openExternal(this@CardPayWebActivity, url)
            })
            addView(toolbarButton("刷新") { pages.lastOrNull()?.reload() })
            addView(toolbarButton("完成") { finishWithResult() })
        }
        root.addView(bar)
        webContainer = FrameLayout(this)
        root.addView(webContainer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        val page = addPage()
        if (savedInstanceState?.getBundle(STATE_WEB)?.let { page.restoreState(it) } == null) {
            page.loadUrl(initialUrl)
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val current = pages.last()
                when {
                    current.canGoBack() -> current.goBack()
                    pages.size > 1 -> closePage(current)
                    else -> finishWithResult()
                }
            }
        })
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun addPage(): WebView {
        val page = WebView(this).apply paymentPage@{
            // 农行等支付 H5 页默认假定浅色底，不主动写 body 背景；深色模式下沿用白底避免黑字黑标看不清
            setBackgroundColor(Color.WHITE)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = true
                userAgentString = CardApi.UA
                allowFileAccess = false
                allowContentAccess = false
            }
            addJavascriptInterface(AbcLaunchBridge(), "LuolitAbcBridge")
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(this@paymentPage, true)
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    super.onPageFinished(view, url)
                    val uri = url.orEmpty().toUri()
                    AuthLog.record("CardPayWeb", "finished host=${uri.host} path=${uri.path}")
                    if (isAbcHost(uri.host)) {
                        injectAbcOpenTagBridge(view)
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (uri.toString() == "about:blank" || canLoadInWebView(uri)) return false
                    val url = uri.toString()
                    if (!request.isForMainFrame && isWebUrl(url)) return false
                    openExternal(this@CardPayWebActivity, url)
                    if (request.isForMainFrame && pages.size > 1 && view.url in listOf(null, "about:blank")) {
                        webContainer.post { closePage(view) }
                    }
                    return true
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                    val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                    transport.webView = addPage()
                    resultMsg.sendToTarget()
                    return true
                }

                override fun onCloseWindow(window: WebView) {
                    webContainer.post { closePage(window) }
                }
            }
        }
        pages.lastOrNull()?.visibility = View.GONE
        pages.add(page)
        webContainer.addView(page, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        return page
    }

    private fun injectAbcOpenTagBridge(view: WebView) {
        val script = """
            (function() {
              if (window.__luolitAbcHooked) return;
              window.__luolitAbcHooked = true;
              var autoSent = false;
              function readExtInfo() {
                var tag = document.querySelector('wx-open-launch-app') || document.getElementById('launch-app-btn');
                if (!tag) return '';
                return (tag.getAttribute('extinfo') || tag.extinfo || '').trim();
              }
              function trigger(auto) {
                var ext = readExtInfo();
                if (!ext) return false;
                if (auto && autoSent) return true;
                if (auto) autoSent = true;
                if (window.LuolitAbcBridge && window.LuolitAbcBridge.onExtInfo) {
                  window.LuolitAbcBridge.onExtInfo(ext, !!auto);
                }
                return true;
              }
              document.addEventListener('click', function(ev) {
                var target = ev.target && ev.target.closest
                  ? ev.target.closest('.btnBox, .openTagBox, .openTag, wx-open-launch-app, #launch-app-btn, .btn')
                  : null;
                if (!target) return;
                if (trigger(false)) {
                  ev.preventDefault();
                }
              }, true);
              var observer = new MutationObserver(function() {
                if (trigger(true)) observer.disconnect();
              });
              observer.observe(document.documentElement || document.body, {
                childList: true,
                subtree: true,
                attributes: true,
                attributeFilter: ['extinfo']
              });
              var tries = 0;
              var timer = setInterval(function() {
                tries += 1;
                if (trigger(true) || tries >= 60) clearInterval(timer);
              }, 250);
              trigger(true);
            })();
        """.trimIndent()
        view.evaluateJavascript(script, null)
    }

    private inner class AbcLaunchBridge {
        @JavascriptInterface
        fun onExtInfo(rawExtInfo: String, auto: Boolean) {
            runOnUiThread {
                val currentHost = pages.lastOrNull()?.url.orEmpty().toUri().host
                if (!isAbcHost(currentHost)) return@runOnUiThread
                val trimmed = rawExtInfo.trim()
                if (trimmed.isBlank()) return@runOnUiThread
                if (auto && autoLaunchedAbc) return@runOnUiThread
                if (auto) autoLaunchedAbc = true

                val targetUrl = normalizeAbcExtInfo(trimmed)
                val uri = targetUrl.toUri()
                AuthLog.record(
                    "CardPayWeb",
                    "abc-extinfo auto=$auto scheme=${uri.scheme ?: "none"} host=${uri.host ?: "none"} len=${trimmed.length}",
                )
                openAbcTarget(this@CardPayWebActivity, targetUrl)
            }
        }
    }

    private fun closePage(page: WebView) {
        if (page == pages.firstOrNull() || !pages.remove(page)) return
        webContainer.removeView(page)
        page.destroy()
        pages.lastOrNull()?.visibility = View.VISIBLE
    }

    private fun toolbarButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        minimumWidth = 0
        minWidth = 0
        setPadding(dp(8), 0, dp(8), 0)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48))
        setOnClickListener { action() }
    }

    private fun dp(value: Int): Int = Math.round(value * resources.displayMetrics.density)

    private fun finishWithResult() {
        setResult(RESULT_OK)
        finish()
    }

    override fun onPause() {
        super.onPause()
        if (waitingForExternalReturn) pausedForExternal = true
    }

    override fun onResume() {
        super.onResume()
        if (waitingForExternalReturn && pausedForExternal) finishWithResult()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pages.lastOrNull()?.let { page -> outState.putBundle(STATE_WEB, Bundle().also { page.saveState(it) }) }
        outState.putBoolean(STATE_EXTERNAL_RETURN, waitingForExternalReturn)
    }

    override fun onDestroy() {
        if (::webContainer.isInitialized) webContainer.removeAllViews()
        pages.forEach { it.destroy() }
        pages.clear()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PAY_URL = "pay_url"
        const val EXTRA_TITLE = "pay_title"
        private const val STATE_WEB = "pay_web_state"
        private const val STATE_EXTERNAL_RETURN = "pay_external_return"
        private const val MISSING_APP = "未检测到农行掌银或对应支付应用，可点右上角浏览器打开"

        private const val ABC_PACKAGE = "com.android.bankabc"

        fun isWebUrl(url: String): Boolean = when (url.toUri().scheme?.lowercase()) {
            "http", "https" -> true
            else -> false
        }

        private fun isAbcHost(host: String?): Boolean {
            val h = host?.lowercase() ?: return false
            return h == "abchina.com" || h.endsWith(".abchina.com") ||
                h == "abchina.com.cn" || h.endsWith(".abchina.com.cn")
        }

        private fun isAbcAppLink(uri: Uri): Boolean {
            val host = uri.host?.lowercase() ?: return false
            if (host != "go.abchina.com" && host != "g.abchina.com.cn") return false
            val path = uri.path.orEmpty()
            return path.startsWith("/k/")
        }

        private fun normalizeAbcExtInfo(raw: String): String {
            val lower = raw.lowercase()
            return when {
                lower.startsWith("bankabc://") ||
                    lower.startsWith("http://") ||
                    lower.startsWith("https://") ||
                    lower.startsWith("intent://") -> raw
                lower.startsWith("go.abchina.com/") || lower.startsWith("g.abchina.com.cn/") -> "https://$raw"
                raw.contains("://") -> raw
                else -> "bankabc://${raw.trimStart('/')}"
            }
        }

        private fun canLoadInWebView(uri: Uri): Boolean {
            if (isAbcAppLink(uri)) return false
            return when (uri.scheme?.lowercase()) {
                "https" -> true
                "http" -> uri.host?.lowercase()?.let {
                    NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted(it)
                } == true
                else -> false
            }
        }

        private fun openAbcTarget(context: Context, url: String): Boolean {
            val uri = url.toUri()
            val isAbcUri = uri.scheme.equals("bankabc", ignoreCase = true) || isAbcAppLink(uri)
            if (isAbcUri) {
                val direct = Intent(Intent.ACTION_VIEW, uri).apply {
                    setPackage(ABC_PACKAGE)
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (runCatching { context.startActivity(direct) }.isSuccess) return true
            }
            return openExternal(context, url)
        }

        fun openExternal(context: Context, url: String): Boolean {
            val uri = url.toUri()
            val deepLink = uri.scheme.equals("intent", ignoreCase = true)
            val intent = runCatching {
                if (deepLink) Intent.parseUri(url, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, uri)
            }.getOrNull()
            val fallback = intent?.getStringExtra("browser_fallback_url")
            if (intent != null) {
                intent.action = Intent.ACTION_VIEW
                intent.component = null
                intent.selector = null
                intent.flags = 0
                intent.addCategory(Intent.CATEGORY_BROWSABLE)
                intent.removeExtra("browser_fallback_url")
                if (runCatching { context.startActivity(intent) }.isSuccess) return true
            }
            if (fallback != null && isWebUrl(fallback) && openExternal(context, fallback)) {
                Toast.makeText(context, "未检测到对应支付应用，已在浏览器打开", Toast.LENGTH_SHORT).show()
                return true
            }
            val message = if (isWebUrl(url)) "无法打开系统浏览器" else MISSING_APP
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            return false
        }
    }
}
