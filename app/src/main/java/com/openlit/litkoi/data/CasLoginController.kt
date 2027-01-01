package com.openlit.litkoi.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.openlit.litkoi.core.data.auth.CampusEndpoints
import com.openlit.litkoi.core.data.auth.CampusHosts
import com.openlit.litkoi.core.data.auth.CampusService
import com.openlit.litkoi.core.data.auth.CampusSession
import com.openlit.litkoi.core.data.auth.LoginFailureKind
import com.openlit.litkoi.core.data.auth.SessionCookieFreshness
import com.openlit.litkoi.core.data.auth.mergeCookies
import com.openlit.litkoi.core.data.jw.AuthLog
import java.util.UUID
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

sealed interface CasLoginState {
    data object Idle : CasLoginState
    data class Loading(val message: String = "正在打开学校统一身份认证…") : CasLoginState
    data class Submitting(val message: String = "正在提交登录…") : CasLoginState
    data object VerifyingSlider : CasLoginState
    data class DynamicCodeRequired(val message: String = "需要企业微信动态验证码") : CasLoginState
    data class Failed(
        val message: String,
        val sessionExpired: Boolean = false,
        val kind: LoginFailureKind = LoginFailureKind.UNKNOWN,
    ) : CasLoginState
    data class Success(val session: CampusSession = CampusSession.EMPTY) : CasLoginState
}

//统一认证登录：界面只收集账号密码与动态码，离屏 WebView 负责滑块、CAS 登录与依次换取各子系统会话。
@SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
class CasLoginController(
    context: Context,
    private val onSession: (CampusSession) -> Boolean = { true },
) {
    private val appContext: Context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val solverScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default,
    )
    private val solverGate = AtomicBoolean(false)

    private val _state = kotlinx.coroutines.flow.MutableStateFlow<CasLoginState>(CasLoginState.Idle)
    val state: kotlinx.coroutines.flow.StateFlow<CasLoginState> = _state

    private val steps = listOf(
        CampusService.EDU,
        CampusService.CARD,
        CampusService.POWER,
        CampusService.CHECKIN,
        CampusService.CHAOXING,
    )

    @Volatile
    private var destroyed = false
    private var view: WebView? = null
    private var watchdog: Runnable? = null
    private var cookieCheck: Runnable? = null
    private var account = ""
    private var password = ""
    private var submitted = false
    private var awaitingDynamicCode = false
    private var dynamicSubmitting = false
    private var injectAllowed = false
    private var stepIndex = 0
    private var pendingLandedIndex = -1
    private var renewMode = false
    private var baselineCookies: Map<String, String> = emptyMap()
    private val landedServices = mutableSetOf<String>()
    private var renewTargets: Set<String> = emptySet()
    @Volatile
    private var bridgeToken: String = UUID.randomUUID().toString()
    private var logWindowStart = 0L
    private var logCount = 0

    private val settled: Boolean
        get() = _state.value.let { it is CasLoginState.Success || it is CasLoginState.Failed }

    fun submitCredentials(account: String, password: String) {
        if (destroyed) return
        when (_state.value) {
            is CasLoginState.Loading,
            is CasLoginState.Submitting,
            CasLoginState.VerifyingSlider -> return
            else -> Unit
        }
        val acc = account.trim()
        _state.value = CasLoginState.Loading()
        main.post {
            if (destroyed) return@post
            disarmWatchdog()
            cancelCookieCheck()
            releaseWebView()
            this.account = acc
            this.password = password
            submitted = false
            awaitingDynamicCode = false
            dynamicSubmitting = false
            injectAllowed = true
            renewMode = false
            renewTargets = emptySet()
            baselineCookies = emptyMap()
            landedServices.clear()
            bridgeToken = UUID.randomUUID().toString()
            logWindowStart = 0L
            logCount = 0
            stepIndex = 0
            armWatchdog()
            val cm = CookieManager.getInstance()
            cm.removeAllCookies {
                cm.flush()
                main.post {
                    if (destroyed || settled) return@post
                    baselineCookies = snapshotCookies()
                    val web = ensureWebView() ?: return@post
                    armWatchdog()
                    web.loadUrl(CampusEndpoints.casLoginFor(CampusEndpoints.EDU_SERVICE))
                }
            }
        }
    }

    fun renewSilently(targetServices: Set<String> = emptySet()) {
        if (destroyed) return
        when (_state.value) {
            is CasLoginState.Loading,
            is CasLoginState.Submitting,
            CasLoginState.VerifyingSlider -> return
            else -> Unit
        }
        _state.value = CasLoginState.Loading("正在续签校园服务会话…")
        main.post {
            if (destroyed) return@post
            disarmWatchdog()
            cancelCookieCheck()
            releaseWebView()
            account = ""
            password = ""
            submitted = true
            awaitingDynamicCode = false
            dynamicSubmitting = false
            injectAllowed = false
            renewMode = true
            renewTargets = targetServices.ifEmpty { steps.toSet() }.intersect(steps.toSet())
            baselineCookies = snapshotCookies()
            landedServices.clear()
            bridgeToken = UUID.randomUUID().toString()
            logWindowStart = 0L
            logCount = 0
            stepIndex = 0
            if (ensureWebView() == null) return@post
            loadService(0)
        }
    }

    fun submitDynamicCode(code: String) {
        if (destroyed) return
        val value = code.trim()
        if (value.isEmpty()) return
        main.post {
            if (destroyed || settled) return@post
            if (_state.value !is CasLoginState.DynamicCodeRequired || dynamicSubmitting) return@post
            val web = view
            if (web == null) {
                fail(HINT_WEB_FALLBACK, kind = LoginFailureKind.DYNAMIC_CODE_FALLBACK)
                return@post
            }
            dynamicSubmitting = true
            setState(CasLoginState.Submitting("正在提交动态验证码…"))
            armWatchdog()
            web.evaluateJavascript(CasLoginScripts.buildDynamicCodeScript(value, bridgeToken), null)
        }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        password = ""
        disarmWatchdog()
        cancelCookieCheck()
        solverScope.cancel()
        main.post { releaseWebView() }
    }

    private fun ensureWebView(): WebView? {
        view?.let { return it }
        if (destroyed) return null
        val web = WebView(appContext)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        val viewport = viewportPx()
        val wSpec = View.MeasureSpec.makeMeasureSpec(viewport.first, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(viewport.second, View.MeasureSpec.EXACTLY)
        web.measure(wSpec, hSpec)
        web.layout(0, 0, viewport.first, viewport.second)
        web.onResume()
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, false)
        }
        web.addJavascriptInterface(Bridge(web), BRIDGE_NAME)
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                val url = request.url?.toString() ?: return false
                if (!request.isForMainFrame) return false
                return !CampusHosts.isAllowed(url)
            }

            override fun onPageFinished(v: WebView, url: String?) {
                if (destroyed || settled || v !== view) return
                val current = url ?: return
                val host = Uri.parse(current).host ?: return
                if (host.equals(CampusEndpoints.CAS_HOST, ignoreCase = true)) {
                    if (CampusEndpoints.ticketOf(current) == null) onCasPageFinished(v)
                    return
                }
                val landedIndex = steps.indexOfFirst { matchesHost(host, expectedHost(it)) }
                if (landedIndex < 0 || landedIndex < stepIndex) return
                if (landedIndex == 0) {
                    val path = Uri.parse(current).path.orEmpty()
                    if (!path.contains("/new/") || path.contains("login", ignoreCase = true)) return
                    injectAllowed = false
                    awaitingDynamicCode = false
                }
                landedServices += steps[landedIndex]
                onServiceLanded(landedIndex)
            }

            override fun onReceivedError(
                v: WebView,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                if (destroyed || settled || v !== view) return
                if (request?.isForMainFrame != true) return
                if (error?.errorCode == ERR_ABORTED) return
                val desc = error?.description?.toString().orEmpty()
                fail("统一身份认证页面加载失败：${desc.ifEmpty { "网络异常" }}", kind = LoginFailureKind.NETWORK)
            }

            override fun onReceivedHttpError(
                v: WebView,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?,
            ) {
                if (destroyed || settled || v !== view) return
                if (request?.isForMainFrame != true) return
                val code = errorResponse?.statusCode ?: 0
                if (code >= 400) AuthLog.record(TAG, "http $code host=${request.url?.host.orEmpty()}")
            }
        }
        view = web
        return web
    }

    private fun viewportPx(): Pair<Int, Int> {
        val density = appContext.resources.displayMetrics.density.let { if (it > 0f) it else 1f }
        val width = (VIEWPORT_CSS_W * density).toInt().coerceAtLeast(VIEWPORT_MIN_W)
        val height = (VIEWPORT_CSS_H * density).toInt().coerceAtLeast(VIEWPORT_MIN_H)
        return width to height
    }

    private fun releaseWebView() {
        val web = view ?: return
        view = null
        solverGate.set(false)
        runCatching {
            web.onPause()
            web.stopLoading()
            web.webViewClient = WebViewClient()
            web.removeJavascriptInterface(BRIDGE_NAME)
            web.destroy()
        }
    }

    private fun isTrustedBridgePage(owner: WebView? = view): Boolean {
        if (owner == null || owner !== view) return false
        val url = owner.url ?: return false
        val host = Uri.parse(url).host ?: return false
        if (!host.equals(CampusEndpoints.CAS_HOST, ignoreCase = true)) return false
        return when (_state.value) {
            is CasLoginState.Loading,
            is CasLoginState.Submitting,
            CasLoginState.VerifyingSlider,
            is CasLoginState.DynamicCodeRequired -> true
            else -> false
        }
    }

    private fun onCasPageFinished(web: WebView) {
        if (!injectAllowed) {
            if (renewMode) fail("统一认证会话已过期，请重新登录", sessionExpired = true)
            return
        }
        if (awaitingDynamicCode) {
            web.evaluateJavascript(CasLoginScripts.buildDynamicCodeProbeScript(bridgeToken), null)
            return
        }
        if (account.isEmpty() || password.isEmpty()) return
        armWatchdog()
        web.evaluateJavascript(
            CasLoginScripts.buildCasScript(account, password, submitted, bridgeToken),
            null,
        )
    }

    private fun loadService(index: Int) {
        val service = steps.getOrNull(index) ?: return
        val web = view ?: return
        stepIndex = index
        pendingLandedIndex = -1
        setState(CasLoginState.Loading("正在获取${CampusService.labelOf(service)}会话…"))
        armWatchdog()
        val url = when (service) {
            CampusService.CHAOXING -> CampusEndpoints.CHAOXING_SSO
            CampusService.CHECKIN -> CampusEndpoints.CHECKIN_PAGE
            else -> CampusEndpoints.casLoginFor(CampusEndpoints.services.getValue(service))
        }
        if (service == CampusService.EDU) expireEduSessionCookie()
        web.loadUrl(url)
    }

    private fun expireEduSessionCookie() {
        runCatching {
            val cm = CookieManager.getInstance()
            val base = "https://${CampusEndpoints.EDU_HOST}"
            for (path in listOf("/", "/new", "/new/")) {
                cm.setCookie(base, "JSESSIONID=; Max-Age=0; Path=$path")
                cm.setCookie("$base/new/", "JSESSIONID=; Max-Age=0; Path=$path")
            }
            cm.flush()
        }
    }

    private fun scheduleHarvestCheck() {
        disarmWatchdog()
        cancelCookieCheck()
        val check = Runnable {
            if (destroyed || settled) return@Runnable
            harvestSession()
        }
        cookieCheck = check
        main.postDelayed(check, COOKIE_SETTLE_MS)
    }

    private fun onServiceLanded(landedIndex: Int) {
        flushCookies()
        if (serviceSessionReady(steps[landedIndex])) {
            advanceFromService(landedIndex)
        } else {
            AuthLog.record(TAG, "landed ${CampusService.labelOf(steps[landedIndex])} cookie not ready; wait")
            scheduleLandedRecheck(landedIndex)
        }
    }

    private fun advanceFromService(landedIndex: Int) {
        pendingLandedIndex = -1
        cancelCookieCheck()
        stepIndex = landedIndex
        if (landedIndex == steps.lastIndex) {
            scheduleHarvestCheck()
        } else {
            loadService(landedIndex + 1)
        }
    }

    private fun scheduleLandedRecheck(landedIndex: Int) {
        pendingLandedIndex = landedIndex
        cancelCookieCheck()
        val check = Runnable {
            if (destroyed || settled || pendingLandedIndex != landedIndex) return@Runnable
            flushCookies()
            if (serviceSessionReady(steps[landedIndex])) {
                advanceFromService(landedIndex)
            } else {
                scheduleLandedRecheck(landedIndex)
            }
        }
        cookieCheck = check
        main.postDelayed(check, COOKIE_SETTLE_MS)
    }

    private fun cookieFor(service: String): String {
        val urls = CampusEndpoints.cookieUrls[service] ?: return ""
        val cm = CookieManager.getInstance()
        return mergeCookies(urls.mapNotNull { runCatching { cm.getCookie(it) }.getOrNull().orEmpty() })
    }

    private fun snapshotCookies(): Map<String, String> =
        CampusEndpoints.cookieUrls.keys
            .associateWith { cookieFor(it) }
            .filterValues { it.isNotEmpty() }

    private fun isFreshCookie(service: String, current: String): Boolean =
        SessionCookieFreshness.isFresh(
            service = service,
            before = baselineCookies[service].orEmpty(),
            after = current,
            confirmedByLanding = renewMode && service in landedServices,
        )

    private fun serviceSessionReady(service: String): Boolean {
        val merged = cookieFor(service)
        if (!SessionCookieFreshness.isReady(service, merged)) return false
        val requireFresh = !renewMode || service in renewTargets
        return !requireFresh || isFreshCookie(service, merged)
    }

    private fun harvestSession() {
        disarmWatchdog()
        cancelCookieCheck()
        val session = collectSession()
        val targetsFresh = !renewMode || renewTargets.all { isFreshCookie(it, cookieFor(it)) }
        val usable = session.isUsable &&
            SessionCookieFreshness.isReady(CampusService.EDU, session.edu) &&
            SessionCookieFreshness.isReady(CampusService.CARD, session.card) &&
            targetsFresh
        if (!usable) {
            fail("未取得完整的校园服务会话，请重试或确认该账号可正常登录统一认证")
            return
        }
        val accepted = runCatching { onSession(session) }.getOrDefault(false)
        if (!accepted) {
            fail("登录状态已变化，请重新登录")
            return
        }
        password = ""
        _state.value = CasLoginState.Success(session)
        main.post { releaseWebView() }
    }

    private fun collectSession(): CampusSession {
        flushCookies()
        val map = LinkedHashMap<String, String>()
        for (service in CampusEndpoints.cookieUrls.keys) {
            val merged = cookieFor(service)
            if (merged.isEmpty()) continue
            if (!isFreshCookie(service, merged)) continue
            map[service] = merged
        }
        return CampusSession(map)
    }

    private fun setState(next: CasLoginState) {
        if (destroyed || settled) return
        _state.value = next
    }

    private fun fail(
        message: String,
        sessionExpired: Boolean = false,
        kind: LoginFailureKind = LoginFailureKind.UNKNOWN,
    ) {
        if (destroyed || settled) return
        password = ""
        dynamicSubmitting = false
        disarmWatchdog()
        cancelCookieCheck()
        val resolvedKind = if (sessionExpired) LoginFailureKind.SESSION_EXPIRED else kind
        _state.value = CasLoginState.Failed(message, sessionExpired = sessionExpired, kind = resolvedKind)
        main.post { releaseWebView() }
    }

    private fun armWatchdog() {
        disarmWatchdog()
        if (destroyed || settled) return
        val runnable = Runnable {
            if (destroyed || settled) return@Runnable
            fail("统一认证登录超时，请检查网络后重试", kind = LoginFailureKind.TIMEOUT)
        }
        watchdog = runnable
        main.postDelayed(runnable, TIMEOUT_MS)
    }

    private fun disarmWatchdog() {
        watchdog?.let { main.removeCallbacks(it) }
        watchdog = null
    }

    private fun cancelCookieCheck() {
        cookieCheck?.let { main.removeCallbacks(it) }
        cookieCheck = null
    }

    private fun flushCookies() {
        runCatching { CookieManager.getInstance().flush() }
    }

    private fun expectedHost(service: String): String = when (service) {
        CampusService.EDU -> CampusEndpoints.EDU_HOST
        CampusService.CARD -> CampusEndpoints.CARD_HOST
        CampusService.POWER -> CampusEndpoints.POWER_HOST
        CampusService.CHECKIN -> CampusEndpoints.CHECKIN_HOST
        CampusService.CHAOXING -> "chaoxing.com"
        else -> CampusEndpoints.CAS_HOST
    }

    private fun matchesHost(host: String, expected: String): Boolean =
        host.equals(expected, ignoreCase = true) || host.endsWith(".$expected", ignoreCase = true)

    private fun allowBridgeLog(): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - logWindowStart > 5_000L) {
            logWindowStart = now
            logCount = 0
        }
        if (logCount >= 20) return false
        logCount += 1
        return true
    }

    private inner class Bridge(private val owner: WebView) {

        @JavascriptInterface
        fun solveSlider(
            token: String,
            bgDataUrl: String,
            tplDataUrl: String,
            displayBgWidth: Int,
            meta: String,
        ) {
            if (destroyed || token != bridgeToken) return
            if (bgDataUrl.length > MAX_CAPTCHA_DATA_URL_CHARS ||
                tplDataUrl.length > MAX_CAPTCHA_DATA_URL_CHARS ||
                displayBgWidth !in 1..MAX_CAPTCHA_DISPLAY_WIDTH
            ) return
            if (!solverGate.compareAndSet(false, true)) return
            main.post {
                if (token != bridgeToken || destroyed || settled || renewMode || !injectAllowed ||
                    !isTrustedBridgePage(owner)
                ) {
                    solverGate.set(false)
                    return@post
                }
                solverScope.launch {
                    val diag = try {
                        CasSliderSolver.solveDiagnosticFromBase64(
                            bgDataUrl,
                            tplDataUrl,
                            displayBgWidth,
                        )
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        null
                    }
                    val solved = diag?.result
                    val detail = diag?.detail ?: "solver-error"
                    main.post {
                        solverGate.set(false)
                        if (token != bridgeToken || destroyed || settled || !isTrustedBridgePage(owner)) return@post
                        if (solved == null) {
                            AuthLog.record(TAG, "slider solve failed: $detail ${meta.take(160)}")
                            val reason = JSONObject.quote("滑块识别失败（$detail）")
                            view?.evaluateJavascript(
                                "window.__litkoiRetryOrFail && window.__litkoiRetryOrFail($reason);",
                                null,
                            )
                        } else {
                            AuthLog.record(
                                TAG,
                                "slider solved dx=${solved.naturalDx} moveX=${solved.moveX} ${meta.take(160)}",
                            )
                            setState(CasLoginState.VerifyingSlider)
                            view?.evaluateJavascript(
                                "window.__litkoiDragSlider && window.__litkoiDragSlider(${solved.moveX});",
                                null,
                            )
                        }
                    }
                }
            }
        }

        @JavascriptInterface
        fun onSubmitted(token: String) {
            main.post {
                if (token != bridgeToken || destroyed || settled || renewMode || !injectAllowed) return@post
                if (!isTrustedBridgePage(owner)) return@post
                submitted = true
                setState(CasLoginState.Submitting())
                armWatchdog()
            }
        }

        @JavascriptInterface
        fun onBlocked(token: String, kind: String, message: String) {
            main.post {
                if (token != bridgeToken || destroyed || settled || renewMode || !injectAllowed) return@post
                if (!isTrustedBridgePage(owner)) return@post
                handleBlocked(kind, message.take(200))
            }
        }

        @JavascriptInterface
        fun onLog(token: String, msg: String) {
            if (destroyed || token != bridgeToken) return
            main.post {
                if (destroyed || token != bridgeToken) return@post
                if (!isTrustedBridgePage(owner)) return@post
                if (!allowBridgeLog()) return@post
                AuthLog.record(TAG, "js ${msg.take(160)}")
            }
        }
    }

    private fun handleBlocked(kind: String, message: String) {
        val text = message.trim()
        when (kind) {
            KIND_DYNAMIC_CODE -> {
                awaitingDynamicCode = true
                dynamicSubmitting = false
                disarmWatchdog()
                setState(CasLoginState.DynamicCodeRequired(text.ifEmpty { "需要企业微信动态验证码" }))
            }
            KIND_BAD_CREDENTIALS -> fail(
                text.ifEmpty { "统一认证账号或密码有误，请重新输入" },
                kind = LoginFailureKind.BAD_CREDENTIALS,
            )
            KIND_UNEXPECTED_DOM -> AuthLog.record(TAG, "ignore dom: $text")
            KIND_CAS_ERROR, KIND_CAS_RELOAD -> {
                if (awaitingDynamicCode) {
                    dynamicSubmitting = false
                    disarmWatchdog()
                    setState(CasLoginState.DynamicCodeRequired(text.ifEmpty { "动态验证码未通过，请重新输入" }))
                } else {
                    fail(text.ifEmpty { "统一认证登录未通过" }, kind = LoginFailureKind.CAS_ERROR)
                }
            }
            KIND_NO_DYNAMIC_INPUT, KIND_NO_DYNAMIC_SUBMIT -> fail(
                HINT_WEB_FALLBACK,
                kind = LoginFailureKind.DYNAMIC_CODE_FALLBACK,
            )
            else -> fail(
                text.ifEmpty { "统一认证登录失败" },
                kind = LoginFailureKind.fromBridge(kind),
            )
        }
    }

    private companion object {
        const val TAG = "CasLogin"
        const val BRIDGE_NAME = "LitkoiCasBridge"
        const val VIEWPORT_CSS_W = 393
        const val VIEWPORT_CSS_H = 850
        const val VIEWPORT_MIN_W = 480
        const val VIEWPORT_MIN_H = 900
        const val TIMEOUT_MS = 30_000L
        const val COOKIE_SETTLE_MS = 300L
        const val MAX_CAPTCHA_DATA_URL_CHARS = 4_000_000
        const val MAX_CAPTCHA_DISPLAY_WIDTH = 2_000
        const val ERR_ABORTED = -3
        const val KIND_DYNAMIC_CODE = "dynamic_code"
        const val KIND_BAD_CREDENTIALS = "bad_credentials"
        const val KIND_UNEXPECTED_DOM = "unexpected_dom"
        const val KIND_CAS_ERROR = "cas_error"
        const val KIND_CAS_RELOAD = "cas_reload"
        const val KIND_NO_DYNAMIC_INPUT = "no_dynamic_input"
        const val KIND_NO_DYNAMIC_SUBMIT = "no_dynamic_submit"
        const val HINT_WEB_FALLBACK = "请在网页登录中完成动态验证码"
    }
}

internal fun CasLoginController.destroyQuietly() {
    try {
        destroy()
    } catch (_: Exception) {
    }
}
