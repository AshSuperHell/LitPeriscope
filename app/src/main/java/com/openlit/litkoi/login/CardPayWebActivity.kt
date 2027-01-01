package com.openlit.litkoi.login

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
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
import com.openlit.litkoi.core.data.card.CardApi
import com.openlit.litkoi.core.data.card.CardRechargeService
import com.openlit.litkoi.core.data.jw.AuthLog
import java.io.ByteArrayInputStream

class CardPayWebActivity : ComponentActivity() {
    private lateinit var webContainer: FrameLayout
    private val pages = mutableListOf<WebView>()
    private var initialUrl = ""
    private val night: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initialUrl = intent.getStringExtra(EXTRA_PAY_URL).orEmpty()
        if (!CardRechargeService.isAllowedPaymentUrl(initialUrl)) {
            Toast.makeText(this, "支付链接不在允许范围内", Toast.LENGTH_SHORT).show()
            finish()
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
                val url = pages.lastOrNull()?.url?.takeIf(CardRechargeService::isAllowedPaymentUrl) ?: initialUrl
                openBrowser(url)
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
            //农行等支付 H5 页默认假定浅色底，不主动写 body 背景；深色模式下沿用白底避免黑字黑标看不清
            setBackgroundColor(Color.WHITE)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = false
                userAgentString = CardApi.UA
                allowFileAccess = false
                allowContentAccess = false
            }
            addJavascriptInterface(AbcLaunchBridge(), "LitkoiAbcBridge")
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(this@paymentPage, true)
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    super.onPageFinished(view, url)
                    val uri = url.orEmpty().toUri()
                    AuthLog.record("CardPayWeb", "finished host=${uri.host} path=${uri.path}")
                    if (isTrustedBankPage(url)) {
                        injectAbcOpenTagBridge(view)
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    val url = uri.toString()
                    if (url == "about:blank") return false
                    val allowedWeb = CardRechargeService.isAllowedPaymentUrl(url)
                    if (request.isForMainFrame && request.hasGesture() && isTrustedBankPage(view.url) &&
                        (uri.scheme.equals("bankabc", ignoreCase = true) || (allowedWeb && isAbcAppLink(uri)))
                    ) {
                        openBankApp(uri)
                        return true
                    }
                    return !allowedWeb
                }

                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    if (url != "about:blank" && !CardRechargeService.isAllowedPaymentUrl(url)) {
                        view.stopLoading()
                    }
                }

                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): WebResourceResponse? {
                    val url = request.url.toString()
                    if (request.isForMainFrame && url != "about:blank" && !CardRechargeService.isAllowedPaymentUrl(url)) {
                        return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    return null
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                    if (!isUserGesture) return false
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
              if (window.__litkoiAbcHooked) return;
              window.__litkoiAbcHooked = true;
              function readExtInfo() {
                var tag = document.querySelector('wx-open-launch-app') || document.getElementById('launch-app-btn');
                if (!tag) return '';
                return (tag.getAttribute('extinfo') || tag.extinfo || '').trim();
              }
              document.addEventListener('click', function(ev) {
                if (!ev.isTrusted) return;
                var target = ev.target && ev.target.closest
                  ? ev.target.closest('.btnBox, .openTagBox, .openTag, wx-open-launch-app, #launch-app-btn, .btn')
                  : null;
                if (!target) return;
                var ext = readExtInfo();
                if (ext && window.LitkoiAbcBridge && window.LitkoiAbcBridge.onExtInfo) {
                  window.LitkoiAbcBridge.onExtInfo(ext);
                  ev.preventDefault();
                }
              }, true);
            })();
        """.trimIndent()
        view.evaluateJavascript(script, null)
    }

    private inner class AbcLaunchBridge {
        @JavascriptInterface
        fun onExtInfo(rawExtInfo: String) {
            runOnUiThread {
                if (!isTrustedBankPage(pages.lastOrNull()?.url) || rawExtInfo.isBlank()) return@runOnUiThread
                val url = normalizeAbcExtInfo(rawExtInfo.trim())
                val uri = url.toUri()
                if (!uri.scheme.equals("bankabc", ignoreCase = true) &&
                    !(CardRechargeService.isAllowedPaymentUrl(url) && isAbcAppLink(uri))
                ) return@runOnUiThread
                android.app.AlertDialog.Builder(this@CardPayWebActivity)
                    .setMessage("打开农行掌银继续支付？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("打开") { _, _ -> openBankApp(uri) }
                    .show()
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

    private fun finishWithResult() {
        setResult(RESULT_OK)
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pages.lastOrNull()?.let { page -> outState.putBundle(STATE_WEB, Bundle().also { page.saveState(it) }) }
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
        private const val MISSING_APP = "未检测到农行掌银或对应支付应用，可点右上角浏览器打开"

        private const val ABC_PACKAGE = "com.android.bankabc"

        private fun isTrustedBankPage(url: String?): Boolean = url != null &&
            CardRechargeService.isAllowedPaymentUrl(url) && CardRechargeService.isBankHost(url.toUri().host)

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

    }

    private fun openBankApp(uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(ABC_PACKAGE)
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        if (runCatching { startActivity(intent) }.isFailure) {
            Toast.makeText(this, MISSING_APP, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openBrowser(url: String) {
        if (!CardRechargeService.isAllowedPaymentUrl(url)) return
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        if (runCatching { startActivity(intent) }.isFailure) {
            Toast.makeText(this, "无法打开系统浏览器", Toast.LENGTH_SHORT).show()
        }
    }
}
