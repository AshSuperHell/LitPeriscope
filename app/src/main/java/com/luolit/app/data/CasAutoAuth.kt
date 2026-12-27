package com.luolit.app.data

import android.annotation.SuppressLint
import android.content.Context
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
import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.notify.KeepAliveScheduler
import com.luolit.app.login.SchoolWebHosts
import java.time.LocalDate
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * 统一身份认证（CAS）掉线自动过滑块重登。
 *
 * 设计边界：
 *  - 触发条件是**本机存有 [SecretStore.Scope.Sso] 凭证**。没有开关 ——
 *    存密码这个动作本身就是同意（见 [canAttempt]）；
 *  - 用无界面 WebView 填入账号密码并解算 TianAiCaptcha 滑块；
 *  - 一旦检测到页面进入企业微信动态验证码或账号密码错误，立即停手并写入
 *    [Store.ssoAutoBlockedReason]，后续探活和刷新不再反复提交请求去轰炸风控。
 *
 * ## 为什么还要节流
 *
 * 熔断只管「明确的坏消息」（动态码、密码错）。但还有一种更隐蔽的消耗：
 * **登录成功、会话却没粘住** —— 学校那边刚发完票就把它踢了，于是每 15 分钟的探针
 * 各登一次，一天 96 次，每次都真解一遍滑块。这条路上没有任何「坏消息」可以触发熔断，
 * 所以靠 [MIN_OK_GAP_MS]（两次成功之间至少隔 20 分钟）和 [MAX_FAILED_LOGINS_PER_DAY]
 * （每天最多 8 次）兜底。两者都**不写 blockedReason** —— 那是「等用户处理」，
 * 这两个只是「先别试了」，第二天自己恢复。
 *
 * ## 动态码为什么不弹窗让人填
 *
 * 这个对象**大量从后台被调用**：`KeepAliveProbeJob`（每 15 分钟）、
 * `CheckinReminderReceiver`（晚间）、`PowerController` 的定时刷新 —— 全都跑在没有
 * Activity 的上下文里。Android 12+ 禁止后台启动 Activity（`BAL` 限制），所以那条路
 * 上根本没有「弹窗」这个能力；就算能，动态码来自企业微信、两分钟失效，半夜弹出的框
 * 到用户早上看见时码早废了。
 *
 * 所以这里只做两件事：**能自己过就过，要人就在前台之前停手并记下原因**。
 * 「让用户填码」是前台的活，由界面在用户正看着屏幕时提供。
 */
internal object CasAutoAuth {

    const val BLOCKED_DYNAMIC_CODE = "dynamic_code"
    const val BLOCKED_BAD_CREDENTIALS = "bad_credentials"
    private const val CAS_HOST = "ids.lit.edu.cn"
    private const val DEFAULT_TIMEOUT_MS = 18_000L
    internal const val FAIL_COOLDOWN_MS = 5 * 60_000L
    private const val BURST_DEDUP_MS = 12_000L

    /**
     * 两次**成功**自动重登之间的最小间隔。
     *
     * 冷却（[FAIL_COOLDOWN_MS]）只管失败，而「登录成功但会话没粘住」是另一回事：
     * 学校那边可能刚发完票就把它踢了，于是每 15 分钟的探针各登一次，一天 96 次，
     * 每次都真解一遍滑块 —— 这才是最可能撞风控的形状。20 分钟足够让正常场景
     * （TGC 能活几小时）一次都不受影响。
     */
    internal const val MIN_OK_GAP_MS = 20 * 60_000L

    /**
     * 每天**失败**的自动重登次数上限。成功不占额度：
     * 「登录成功但会话没粘住」会反复重登，按次计数几小时就烧光，之后一整天判失效。
     */
    internal const val MAX_FAILED_LOGINS_PER_DAY = 8

    /** 距上次成功不足 [MIN_OK_GAP_MS] 就算太近。时钟回拨（差值为负）不算。 */
    internal fun withinOkGap(now: Long, lastOkAt: Long): Boolean =
        lastOkAt > 0L && now - lastOkAt in 0 until MIN_OK_GAP_MS

    /** 今天的失败额度用完了没有。换天（[countDay] != [today]）自然恢复。 */
    internal fun dailyCapReached(countDay: String, count: Int, today: String): Boolean =
        countDay == today && count >= MAX_FAILED_LOGINS_PER_DAY

    private const val WEB_VIEWPORT_W = 1080
    private const val WEB_VIEWPORT_H = 1920
    private val autoMutex = Mutex()

    internal suspend fun <T> betweenLogins(action: suspend () -> T): T =
        autoMutex.withLock { CasSso.withWebLock(action) }

    sealed interface Result {
        data class Success(val ecardCookie: String) : Result
        data class DynamicCodeRequired(val message: String) : Result
        data class BadCredentials(val message: String) : Result
        data class Failed(val message: String) : Result
        data class Skipped(val reason: String, val transient: Boolean = false) : Result
    }

    /**
     * 现在能不能试着自动重登。
     *
     * **判据是「本机有凭证」且「没被熔断 / 没在冷却期」。**
     * 登录成功即自动落盘凭证，退出或解绑会清除凭证；不再受旧的前端开关位阻挡。
     */
    fun canAttempt(
        store: Store,
        now: Long = System.currentTimeMillis(),
        bypassCooldown: Boolean = false,
    ): Boolean {
        if (!store.session.secrets.has(SecretStore.Scope.Sso)) return false
        if (store.preference.ssoAutoBlockedReason.isNotBlank()) return false
        val lastFail = store.preference.ssoAutoLastFailAt
        if (!bypassCooldown && lastFail > 0L && now - lastFail < FAIL_COOLDOWN_MS) return false
        if (bypassCooldown && shouldSkipBurst(now, lastFail)) return false
        return true
    }

    internal fun shouldSkipBurst(now: Long, lastFailAt: Long): Boolean =
        lastFailAt > 0L && now - lastFailAt in 0 until BURST_DEDUP_MS

    /**
     * 拿到 [autoMutex] 后，只有「等锁期间确实有别的协程完成了重新登录或换出了新会话」
     * 才允许复用现有会话。绝不能因为 WebView 里还残留着服务端已失效的旧 TGC 和旧
     * JSESSIONID 就直接返回旧 cookie，否则会跳过滑块自动重登并陷入 302 死循环。
     */
    internal fun shouldReuseSessionAfterLock(
        okAtBeforeLock: Long,
        currentOkAt: Long,
        cardCookieBeforeLock: String,
        currentCardCookie: String,
    ): Boolean {
        if (currentOkAt > okAtBeforeLock && currentOkAt > 0L) return true
        return CardApi.hasSession(currentCardCookie) && currentCardCookie != cardCookieBeforeLock
    }

    /**
     * 用户手动重登、重存密码、主动点重试或解绑后，清除熔断、冷却与当日失败计数。
     * 不清 `ssoAutoLoginCount` 会导致撞满 8 次上限后，改完密码或手动登录当天仍被锁死。
     */
    fun clearAutoBlockState(store: Store, clearOkGap: Boolean = false) {
        store.preference.ssoAutoBlockedReason = ""
        store.preference.ssoAutoLastFailAt = 0L
        store.preference.ssoAutoLoginCount = 0
        if (clearOkGap) store.preference.ssoAutoLastOkAt = 0L
    }

    /**
     * `CasAutoAuth.login()` 落地到 `CardApi.HOME` 时是否算一次真正的登录成功：
     *  - 若确实提交过 CAS 表单（`submitted == true`），视为通过认证；
     *  - 若未提交表单就落地，必须至少持有 `TGC`（有效 SSO 跳转），绝不能把残留的旧 ecard
     *    JSESSIONID 直接 200 返回当成成功，否则会跳过 CAS、刷不出新 TGC 且锁死 20 分钟间隔。
     */
    internal fun isVerifiedAutoLoginLanding(submitted: Boolean, hasTgc: Boolean): Boolean =
        submitted || hasTgc

    private fun expireEcardSessionCookie() {
        runCatching {
            val cm = CookieManager.getInstance()
            // 只过期 ecard 域的 JSESSIONID，绝不动 ids.lit.edu.cn 的 browserFingerprint，
            // 既保住免动态码指纹，又确保进 login() 必定经过 CAS 刷新 TGC。
            for (path in listOf("/", "/homesso", "/homesso/")) {
                cm.setCookie(CardApi.BASE, "JSESSIONID=; Max-Age=0; Path=$path")
                cm.setCookie(CardApi.HOME, "JSESSIONID=; Max-Age=0; Path=$path")
            }
            cm.flush()
        }
    }

    fun blockedMessage(reason: String): String = when (reason) {
        BLOCKED_DYNAMIC_CODE -> "统一身份触发企业微信动态验证码，请手动登录"
        BLOCKED_BAD_CREDENTIALS -> "统一身份账号或密码有误，请重新保存或手动登录"
        else -> "统一身份登录已失效，请重新绑定"
    }

    suspend fun tryAutoLoginIfEnabled(
        context: Context,
        store: Store,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        bypassCooldown: Boolean = false,
        force: Boolean = false,
    ): Result {
        if (!force && !store.session.secrets.has(SecretStore.Scope.Sso)) return Result.Skipped("no-creds")
        val okAtBeforeLock = store.preference.ssoAutoLastOkAt
        val cardCookieBeforeLock = store.session.cardCookie
        return autoMutex.withLock {
            if (!force && store.preference.ssoAutoBlockedReason.isNotBlank()) {
                val reason = store.preference.ssoAutoBlockedReason
                AuthLog.record("CasAuto", "skip blocked=$reason")
                return@withLock when (reason) {
                    BLOCKED_DYNAMIC_CODE -> Result.DynamicCodeRequired(blockedMessage(reason))
                    BLOCKED_BAD_CREDENTIALS -> Result.BadCredentials(blockedMessage(reason))
                    else -> Result.Skipped(reason)
                }
            }
            if (
                !force &&
                CasSso.hasTgc(CasSso.readIdsCookie()) &&
                shouldReuseSessionAfterLock(
                    okAtBeforeLock = okAtBeforeLock,
                    currentOkAt = store.preference.ssoAutoLastOkAt,
                    cardCookieBeforeLock = cardCookieBeforeLock,
                    currentCardCookie = store.session.cardCookie,
                )
            ) {
                val existingCard = store.session.cardCookie
                if (CardApi.hasSession(existingCard)) {
                    AuthLog.record("CasAuto", "reuse active session after lock")
                    return@withLock Result.Success(existingCard)
                }
                val silent = CasSso.obtainSessionWeb(
                    context = context.applicationContext,
                    homeUrl = CardApi.HOME,
                    targetHost = "ecard.lit.edu.cn",
                    fallbackCookieUrl = CardApi.BASE,
                    logTag = "CardWeb",
                )
                if (!silent.isNullOrBlank()) {
                    store.session.cardCookie = silent
                    store.session.cardEverBound = true
                    AuthLog.record("CasAuto", "reuse tgc silent ok")
                    return@withLock Result.Success(silent)
                }
            }
            val now = System.currentTimeMillis()
            if (!force) {
                val lastFail = store.preference.ssoAutoLastFailAt
                if (!bypassCooldown && lastFail > 0L && now - lastFail < FAIL_COOLDOWN_MS) {
                    AuthLog.record("CasAuto", "skip cooldown")
                    return@withLock Result.Skipped("cooldown", transient = true)
                }
                if (bypassCooldown && shouldSkipBurst(now, lastFail)) {
                    AuthLog.record("CasAuto", "skip burst-dedup")
                    return@withLock Result.Skipped("burst-dedup", transient = true)
                }
            }

            /*
             * 失败额度对所有人（包括「立即重试」）生效，那是对学校风控的承诺；
             * 「距上次成功太近」只挡自动路径，用户明确要求重试时放行。
             */
            val today = LocalDate.now().toString()
            if (dailyCapReached(store.preference.ssoAutoLoginDay, store.preference.ssoAutoLoginCount, today)) {
                AuthLog.record(
                    "CasAuto",
                    "skip daily-cap failures=${store.preference.ssoAutoLoginCount} force=$force",
                )
                return@withLock Result.Skipped(
                    "今天自动重登失败已达上限（$MAX_FAILED_LOGINS_PER_DAY 次），请手动登录",
                    transient = true,
                )
            }
            if (!force && withinOkGap(now, store.preference.ssoAutoLastOkAt)) {
                val gapMin = (now - store.preference.ssoAutoLastOkAt) / 60_000
                AuthLog.record("CasAuto", "skip recent-ok gapMin=$gapMin")
                return@withLock Result.Skipped("recent-ok", transient = true)
            }

            val creds = store.session.secrets.load(SecretStore.Scope.Sso) ?: return@withLock Result.Skipped("no-creds")
            // 额度只统计失败：成功却「会话没粘住」时会在几小时内烧光，之后整天判失效。
            AuthLog.record(
                "CasAuto",
                "start timeoutMs=$timeoutMs force=$force failuresToday=${currentFailures(store, today)}",
            )
            store.preference.ssoAutoTotalAttempts += 1
            val res = login(context.applicationContext, creds.account, creds.password, timeoutMs)
            when (res) {
                is Result.Success -> {
                    store.preference.ssoAutoSuccessCount = store.preference.ssoAutoSuccessCount + 1
                    store.preference.ssoAutoBlockedReason = ""
                    store.preference.ssoAutoLastFailAt = 0L
                    store.preference.ssoAutoLastOkAt = System.currentTimeMillis()
                    store.preference.ssoAutoLoginDay = today
                    store.preference.ssoAutoLoginCount = 0
                    store.session.cardCookie = res.ecardCookie
                    store.session.cardEverBound = true
                    AuthLog.record(
                        "CasAuto",
                        "ok cookie=${AuthLog.cookieKeys(res.ecardCookie)} tgc=${CasSso.hasTgc(CasSso.readIdsCookie())}",
                    )
                    runCatching { KeepAliveScheduler.sync(context.applicationContext, store) }
                }
                is Result.DynamicCodeRequired -> {
                    recordFailure(store, today)
                    store.preference.ssoAutoBlockedReason = BLOCKED_DYNAMIC_CODE
                    AuthLog.record("CasAuto", "stopped reason=dynamic_code")
                }
                is Result.BadCredentials -> {
                    recordFailure(store, today)
                    store.preference.ssoAutoBlockedReason = BLOCKED_BAD_CREDENTIALS
                    AuthLog.record("CasAuto", "stopped reason=bad_credentials msg=${res.message}")
                }
                is Result.Failed -> {
                    recordFailure(store, today)
                    store.preference.ssoAutoLastFailAt = System.currentTimeMillis()
                    AuthLog.record("CasAuto", "failed msg=${res.message}")
                }
                is Result.Skipped -> Unit
            }
            res
        }
    }

    private fun currentFailures(store: Store, today: String): Int =
        if (store.preference.ssoAutoLoginDay == today) store.preference.ssoAutoLoginCount else 0

    private fun recordFailure(store: Store, today: String) {
        store.preference.ssoAutoLoginCount = currentFailures(store, today) + 1
        store.preference.ssoAutoLoginDay = today
        store.preference.ssoAutoFailCount = store.preference.ssoAutoFailCount + 1
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    suspend fun login(
        context: Context,
        account: String,
        password: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Result = CasSso.withWebLock {
        suspendCancellableCoroutine { cont ->
            val main = Handler(Looper.getMainLooper())
            var view: WebView? = null
            var settled = false
            var submitted = false
            var sliderTries = 0
            lateinit var timeout: Runnable
            var cookieCheck: Runnable? = null

            fun settle(result: Result, reason: String) {
                if (settled) return
                settled = true
                AuthLog.record("CasAuto", "settled reason=$reason")
                main.removeCallbacks(timeout)
                cookieCheck?.let { main.removeCallbacks(it) }
                cookieCheck = null
                main.post {
                    view?.onPause()
                    view?.stopLoading()
                    view?.destroy()
                    view = null
                }
                // 自动登录拿到的 TGC / ecard 会话同样要落盘，理由见 CasSso.obtainSessionWeb
                if (result is Result.Success) runCatching { CookieManager.getInstance().flush() }
                if (cont.isActive) cont.resume(result)
            }

            timeout = Runnable { settle(Result.Failed("统一身份自动重登超时"), "timeout") }
            main.postDelayed(timeout, timeoutMs)

            main.post {
                if (!cont.isActive) return@post
                val web = WebView(context.applicationContext)
                view = web
                web.settings.javaScriptEnabled = true
                web.settings.domStorageEnabled = true
                web.settings.allowFileAccess = false
                web.settings.allowContentAccess = false
                // 离屏 WebView 必须赋予有效尺寸并 layout，否则 CSS 百分比宽度、getBoundingClientRect 和滑块轨道宽度会塌陷
                val wSpec = View.MeasureSpec.makeMeasureSpec(WEB_VIEWPORT_W, View.MeasureSpec.EXACTLY)
                val hSpec = View.MeasureSpec.makeMeasureSpec(WEB_VIEWPORT_H, View.MeasureSpec.EXACTLY)
                web.measure(wSpec, hSpec)
                web.layout(0, 0, WEB_VIEWPORT_W, WEB_VIEWPORT_H)
                web.onResume()
                CookieManager.getInstance().apply {
                    setAcceptCookie(true)
                    setAcceptThirdPartyCookies(web, true)
                }

                val bridge = object {
                    @JavascriptInterface
                    fun solveSlider(bgDataUrl: String, tplDataUrl: String, displayBgWidth: Int, meta: String) {
                        if (settled) return
                        sliderTries++
                        CoroutineScope(Dispatchers.Default).launch {
                            val diag = CasSliderSolver.solveDiagnosticFromBase64(bgDataUrl, tplDataUrl, displayBgWidth)
                            if (settled) return@launch
                            val solved = diag.result
                            if (solved == null) {
                                AuthLog.record("CasAuto", "slider solve null try=$sliderTries reason=${diag.detail} $meta")
                                val errText = JSONObject.quote("滑块识别失败（${diag.detail}）")
                                main.post {
                                    view?.evaluateJavascript("window.__luolitRetryOrFail && window.__luolitRetryOrFail($errText);", null)
                                }
                                return@launch
                            }
                            AuthLog.record(
                                "CasAuto",
                                "slider solved try=$sliderTries dx=${solved.naturalDx} moveX=${solved.moveX} score=${"%.3f".format(solved.score)} $meta",
                            )
                            main.post {
                                if (!settled) {
                                    view?.evaluateJavascript("window.__luolitDragSlider && window.__luolitDragSlider(${solved.moveX});", null)
                                }
                            }
                        }
                    }

                    @JavascriptInterface
                    fun onSubmitted() {
                        submitted = true
                        AuthLog.record("CasAuto", "form submitted")
                    }

                    @JavascriptInterface
                    fun onBlocked(kind: String, message: String) {
                        when (kind) {
                            BLOCKED_DYNAMIC_CODE -> settle(
                                Result.DynamicCodeRequired(blockedMessage(BLOCKED_DYNAMIC_CODE)),
                                "dynamic-code",
                            )
                            BLOCKED_BAD_CREDENTIALS -> settle(
                                Result.BadCredentials(message.ifBlank { blockedMessage(BLOCKED_BAD_CREDENTIALS) }),
                                "bad-credentials",
                            )
                            else -> settle(Result.Failed(message.ifBlank { "滑块验证失败" }), kind)
                        }
                    }

                    @JavascriptInterface
                    fun onLog(msg: String) {
                        AuthLog.record("CasAuto", "js $msg")
                    }
                }
                web.addJavascriptInterface(bridge, "LuolitCasAutoBridge")

                web.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                        if (!request.isForMainFrame) return false
                        val url = request.url.toString()
                        val secure = SchoolWebHosts.secureCasRedirect(url)
                        if (secure != null) {
                            v.loadUrl(secure)
                            return true
                        }
                        return !SchoolWebHosts.isSchoolUrl(url)
                    }

                    override fun onPageFinished(v: WebView, url: String?) {
                        if (settled) return
                        if (CardApi.isLoggedInUrl(url)) {
                            AuthLog.record("CasAuto", "pageFinished ecard url=${AuthLog.sanitizeUrl(url)}")
                            // 离屏 WebView 未挂载到 Window，View.postDelayed 会滞留不执行，必须走主线程 Handler
                            cookieCheck?.let { main.removeCallbacks(it) }
                            val check = Runnable {
                                if (settled) return@Runnable
                                val cookie = CookieManager.getInstance().getCookie(CardApi.BASE)
                                val hasTgc = CasSso.hasTgc(CasSso.readIdsCookie())
                                if (!isVerifiedAutoLoginLanding(submitted = submitted, hasTgc = hasTgc)) {
                                    settle(Result.Failed("未经过统一身份登录页，未能刷新凭据"), "skipped-cas-without-tgc")
                                } else if (CardApi.hasSession(cookie)) {
                                    settle(Result.Success(cookie!!), "login-ok")
                                } else {
                                    settle(Result.Failed("已回到校园卡页面但未取到会话"), "no-ecard-cookie")
                                }
                            }
                            cookieCheck = check
                            main.postDelayed(check, 300)
                            return
                        }
                        AuthLog.record("CasAuto", "pageFinished url=${AuthLog.sanitizeUrl(url)} submitted=$submitted")
                        if (SchoolWebHosts.isCasCredentialUrl(url) && SchoolWebHosts.isCasCredentialUrl(v.url)) {
                            val js = buildCasScript(account, password, alreadySubmitted = submitted)
                            v.evaluateJavascript(js, null)
                        }
                    }

                    override fun onReceivedError(
                        v: WebView,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        if (settled || request?.isForMainFrame != true) return
                        val desc = error?.description?.toString().orEmpty()
                        AuthLog.record("CasAuto", "pageError code=${error?.errorCode} desc=$desc")
                        settle(Result.Failed("统一身份页面加载失败：$desc"), "page-error")
                    }

                    override fun onReceivedHttpError(
                        v: WebView,
                        request: WebResourceRequest?,
                        errorResponse: WebResourceResponse?,
                    ) {
                        if (settled || request?.isForMainFrame != true) return
                        val code = errorResponse?.statusCode ?: 0
                        if (code >= 400) {
                            AuthLog.record("CasAuto", "httpError code=$code url=${AuthLog.sanitizeUrl(request.url?.toString())}")
                        }
                    }
                }

                expireEcardSessionCookie()
                web.loadUrl(CardApi.HOME)
            }

            cont.invokeOnCancellation { main.post { settle(Result.Failed("已取消"), "cancelled") } }
        }
    }

    private fun buildCasScript(account: String, password: String, alreadySubmitted: Boolean): String {
        val accJson = JSONObject.quote(account)
        val pwdJson = JSONObject.quote(password)
        return """
            (function(){
              if(location.protocol!=='https:' || location.hostname!=='$CAS_HOST' || location.port) return;
              try {
              if (window.__luolitAutoBusy) return;
              var u = document.querySelector('#username');
              var p = document.querySelector('#password');
              var errEl = document.querySelector('#error');
              var errText = errEl ? (errEl.innerText || errEl.textContent || '').trim() : '';
              var bodyText = document.body ? (document.body.innerText || '') : '';
              var codeInput = document.querySelector('#codeInput, input[name="dynamicCode"], input[name="code"]');

              if (!u && !p) {
                if (codeInput || bodyText.indexOf('动态') >= 0 || bodyText.indexOf('验证码验证') >= 0 || document.title.indexOf('验证') >= 0) {
                  LuolitCasAutoBridge.onBlocked('dynamic_code', '需要企业微信动态验证码');
                } else {
                  LuolitCasAutoBridge.onBlocked('unexpected_dom', '页面未出现账号输入框：' + (document.title || '未知页面'));
                }
                return;
              }

              if (errText) {
                if (errText.indexOf('密码') >= 0 || errText.indexOf('用户名') >= 0 || errText.indexOf('不存在') >= 0 || errText.indexOf('锁定') >= 0 || errText.indexOf('冻结') >= 0) {
                  LuolitCasAutoBridge.onBlocked('bad_credentials', errText);
                  return;
                }
                if ($alreadySubmitted) {
                  LuolitCasAutoBridge.onBlocked('cas_error', errText);
                  return;
                }
              } else if ($alreadySubmitted) {
                if (codeInput || bodyText.indexOf('动态') >= 0) {
                  LuolitCasAutoBridge.onBlocked('dynamic_code', '需要企业微信动态验证码');
                } else {
                  LuolitCasAutoBridge.onBlocked('cas_reload', '提交后仍停留在登录页');
                }
                return;
              }

              window.__luolitAutoBusy = true;
              window.__luolitSliderAttempt = 0;
              window.__luolitDragMode = '';
              window.__luolitFormSent = false;
              window.__luolitLastBgSrc = '';
              window.__luolitNeedNewImg = false;
              window.__luolitRefreshClicked = false;

              function startFlow() {
                // 页面默认停在「微信登录」二维码，账号表单和滑块都在隐藏容器里；先切到「账号登录」。
                var tabs = document.querySelectorAll('.category ul li');
                var accountTab = null;
                for (var i = 0; i < tabs.length; i++) {
                  var tabText = tabs[i].textContent || '';
                  if (tabText.indexOf('账号') >= 0 || tabText.indexOf('密码') >= 0) { accountTab = tabs[i]; break; }
                }
                if (!accountTab && tabs.length > 1) accountTab = tabs[1];
                if (accountTab && accountTab.className.indexOf('active') < 0) {
                  accountTab.click();
                  LuolitCasAutoBridge.onLog('switch account tab');
                }
                u.value = $accJson;
                u.dispatchEvent(new Event('input', {bubbles: true}));
                p.value = $pwdJson;
                p.dispatchEvent(new Event('input', {bubbles: true}));

                var form = document.querySelector('#form') || document.querySelector('form');
                if (form && !form.__luolitSubmitHooked) {
                  form.__luolitSubmitHooked = true;
                  var markSub = function() {
                    if (window.__luolitFormSent) return;
                    window.__luolitFormSent = true;
                    LuolitCasAutoBridge.onSubmitted();
                  };
                  form.addEventListener('submit', markSub, true);
                  if (typeof form.submit === 'function') {
                    var origSubmit = form.submit.bind(form);
                    form.submit = function() {
                      markSub();
                      return origSubmit();
                    };
                  }
                }

                var loginBtn = document.querySelector('#login');
                if (!loginBtn) {
                  LuolitCasAutoBridge.onBlocked('no_login_btn', '未找到登录按钮');
                  return;
                }
                loginBtn.click();
                waitForCaptcha(0);
              }

              function waitForFingerprint(tries) {
                var fp = document.querySelector('#browserFingerprint');
                if ((fp && fp.value) || tries >= 18) {
                  startFlow();
                  return;
                }
                setTimeout(function(){ waitForFingerprint(tries + 1); }, 100);
              }

              function captureImgDataUrl(img) {
                var c = document.createElement('canvas');
                c.width = img.naturalWidth;
                c.height = img.naturalHeight;
                var ctx = c.getContext('2d');
                ctx.drawImage(img, 0, 0);
                return c.toDataURL('image/png');
              }

              // HTML <canvas> 默认自带 300x150，未真正绘制或隐藏时必须回退到 bgImg，否则会采出全透明空画布导致 dx=0
              function canvasHasImage(c) {
                if (!c || !c.width || !c.height || c.width < 120 || c.height < 60) return false;
                var st = window.getComputedStyle ? getComputedStyle(c) : null;
                if (st && (st.display === 'none' || st.visibility === 'hidden')) return false;
                try {
                  var ctx = c.getContext('2d');
                  if (!ctx) return false;
                  var sw = Math.min(c.width, 64), sh = Math.min(c.height, 64);
                  var sx = Math.floor((c.width - sw) / 2), sy = Math.floor((c.height - sh) / 2);
                  var data = ctx.getImageData(sx, sy, sw, sh).data;
                  var minL = 255, maxL = 0, visible = 0;
                  for (var i = 0; i < data.length; i += 16) {
                    if (data[i + 3] > 10) {
                      visible++;
                      var l = 0.299 * data[i] + 0.587 * data[i + 1] + 0.114 * data[i + 2];
                      if (l < minL) minL = l;
                      if (l > maxL) maxL = l;
                    }
                  }
                  return visible >= 8 && (maxL - minL) >= 4;
                } catch (e) {
                  return false;
                }
              }

              function waitForCaptcha(tries) {
                if (window.__luolitFormSent) return;
                var bgImg = document.querySelector('#tianai-captcha-slider-bg-img');
                var moveImg = document.querySelector('#tianai-captcha-slider-move-img');
                var btn = document.querySelector('#tianai-captcha-slider-move-btn');
                if (bgImg && moveImg && btn && bgImg.complete && moveImg.complete && bgImg.naturalWidth > 0 && moveImg.naturalWidth > 0) {
                  if (window.__luolitNeedNewImg && window.__luolitLastBgSrc && bgImg.src === window.__luolitLastBgSrc) {
                    if (tries === 3 && !window.__luolitRefreshClicked) {
                      window.__luolitRefreshClicked = true;
                      var rBtn = document.querySelector('#tianai-captcha-slider-refresh-btn');
                      if (rBtn) rBtn.click();
                    }
                    if (tries < 15) {
                      setTimeout(function(){ waitForCaptcha(tries + 1); }, 180);
                      return;
                    }
                  }
                  window.__luolitNeedNewImg = false;
                  window.__luolitRefreshClicked = false;
                  window.__luolitLastBgSrc = bgImg.src;
                  var canvas = document.querySelector('#tianai-captcha-slider-bg-canvas');
                  var needShuffleWait = canvasHasImage(canvas) || (window.currentCaptcha && window.currentCaptcha.currentCaptchaData && bgImg.src);
                  setTimeout(function(){
                    try {
                      if (window.__luolitFormSent) return;
                      var cNow = document.querySelector('#tianai-captcha-slider-bg-canvas');
                      var useCanvas = canvasHasImage(cNow);
                      var bgDataUrl = useCanvas ? cNow.toDataURL('image/png') : captureImgDataUrl(bgImg);
                      var tplDataUrl = captureImgDataUrl(moveImg);
                      var bgRectW = bgImg.getBoundingClientRect().width;
                      var canvasRectW = cNow ? cNow.getBoundingClientRect().width : 0;
                      var wrap = document.querySelector('#tianai-captcha .content, #tianai-captcha-slider-bg-div, #tianai-captcha');
                      var wrapW = wrap ? wrap.getBoundingClientRect().width : 0;
                      var dispW = Math.round(bgRectW || canvasRectW || wrapW || bgImg.width || 300);
                      var meta = 'src=' + (useCanvas ? 'canvas(' + cNow.width + 'x' + cNow.height + ')' : 'img') +
                        ' nat=' + bgImg.naturalWidth + 'x' + bgImg.naturalHeight +
                        ' tpl=' + moveImg.naturalWidth + 'x' + moveImg.naturalHeight +
                        ' dispW=' + dispW;
                      LuolitCasAutoBridge.solveSlider(bgDataUrl, tplDataUrl, dispW, meta);
                    } catch (e) {
                      LuolitCasAutoBridge.onBlocked('capture_failed', String(e));
                    }
                  }, needShuffleWait ? 420 : 120);
                  return;
                }
                if (tries >= 30) {
                  LuolitCasAutoBridge.onBlocked('captcha_timeout', '滑块弹窗未加载');
                  return;
                }
                setTimeout(function(){ waitForCaptcha(tries + 1); }, 180);
              }

              window.__luolitRetryOrFail = function(reason) {
                window.__luolitSliderAttempt++;
                if (window.__luolitSliderAttempt >= 3) {
                  LuolitCasAutoBridge.onBlocked('slider_failed', reason || '滑块验证失败');
                  return;
                }
                window.__luolitNeedNewImg = true;
                window.__luolitRefreshClicked = true;
                var refreshBtn = document.querySelector('#tianai-captcha-slider-refresh-btn');
                if (refreshBtn) refreshBtn.click();
                setTimeout(function(){ waitForCaptcha(0); }, 500);
              };

              window.__luolitDragSlider = function(moveX) {
                try {
                  var btn = document.querySelector('#tianai-captcha-slider-move-btn');
                  if (!btn) {
                    LuolitCasAutoBridge.onBlocked('no_slider_btn', '未找到滑块按钮');
                    return;
                  }
                  var rect = btn.getBoundingClientRect();
                  var startX = Math.round(rect.left + rect.width / 2);
                  var startY = Math.round(rect.top + rect.height / 2);

                  function buildTrack(dist) {
                    var steps = 22 + Math.floor(Math.random() * 13);
                    var duration = 460 + Math.floor(Math.random() * 260);
                    var easePow = 1.9 + Math.random() * 0.7;
                    var hasOvershoot = dist >= 40 && Math.random() < 0.6;
                    var overshoot = hasOvershoot ? (2 + Math.floor(Math.random() * 4)) : 0;
                    var yFreq = 1.5 + Math.random() * 2.5;
                    var yPhase = Math.random() * Math.PI * 2;
                    var yAmp = 1.0 + Math.random() * 1.8;
                    var yDrift = (Math.random() - 0.5) * 3.0;
                    var avgDt = duration / steps;
                    var pts = [];
                    for (var i = 1; i <= steps; i++) {
                      var p = i / steps;
                      var x;
                      if (i === steps) {
                        x = Math.round(startX + dist);
                      } else if (hasOvershoot && p > 0.78) {
                        if (p < 0.88) {
                          var sub = (p - 0.78) / 0.10;
                          var base = 1 - Math.pow(1 - p, easePow);
                          x = Math.round(startX + dist * base + overshoot * sub);
                        } else {
                          var back = (p - 0.88) / 0.12;
                          x = Math.round(startX + dist + overshoot * (1 - back));
                        }
                      } else {
                        var eased = 1 - Math.pow(1 - p, easePow);
                        x = Math.round(startX + dist * eased);
                      }
                      var jitterY = i < steps
                        ? Math.round(Math.sin(p * Math.PI * yFreq + yPhase) * yAmp + yDrift * p + (Math.random() - 0.5) * 1.6)
                        : 0;
                      var dt = Math.max(8, Math.round(avgDt * (0.75 + Math.random() * 0.55)));
                      pts.push({ x: x, y: startY + jitterY, dt: dt });
                    }
                    return { pts: pts, duration: duration };
                  }

                  var trackPlan = buildTrack(moveX);
                  var track = trackPlan.pts;
                  var releaseDelay = 60 + Math.floor(Math.random() * 81);

                  function fireTouch(type, x, y) {
                    var touch = new Touch({
                      identifier: 1, target: btn, clientX: x, clientY: y, pageX: x, pageY: y
                    });
                    var active = type === 'touchend' ? [] : [touch];
                    var targetEl = type === 'touchstart' ? btn : window;
                    targetEl.dispatchEvent(new TouchEvent(type, {
                      bubbles: true, cancelable: true, view: window,
                      touches: active, targetTouches: active, changedTouches: [touch]
                    }));
                  }

                  function runTouchDrag() {
                    try {
                      var tPlan = buildTrack(moveX);
                      var tTrack = tPlan.pts;
                      var tIdx = 0;
                      fireTouch('touchstart', startX, startY);
                      function tTick() {
                        try {
                          var pt = tTrack[tIdx];
                          fireTouch('touchmove', pt.x, pt.y);
                          tIdx++;
                          if (tIdx < tTrack.length) {
                            setTimeout(tTick, tTrack[tIdx].dt);
                          } else {
                            setTimeout(function(){
                              try {
                                fireTouch('touchend', startX + moveX, startY);
                                setTimeout(function(){ pollAfterDrag(0); }, 240);
                              } catch (e) {
                                LuolitCasAutoBridge.onBlocked('js_drag_error', String(e));
                              }
                            }, 60 + Math.floor(Math.random() * 81));
                          }
                        } catch (e) {
                          LuolitCasAutoBridge.onBlocked('js_drag_error', String(e));
                        }
                      }
                      setTimeout(tTick, 16 + Math.floor(Math.random() * 20));
                    } catch (e) {
                      LuolitCasAutoBridge.onBlocked('touch_unsupported', String(e));
                    }
                  }

                  if (window.__luolitDragMode === 'touch') {
                    runTouchDrag();
                    return;
                  }

                  btn.dispatchEvent(new MouseEvent('mousedown', {
                    bubbles: true, cancelable: true, view: window, clientX: startX, clientY: startY
                  }));

                  var stepIdx = 0;
                  var modeChecked = window.__luolitDragMode === 'mouse';
                  function tick() {
                    try {
                      var pt = track[stepIdx];
                      window.dispatchEvent(new MouseEvent('mousemove', {
                        bubbles: true, cancelable: true, view: window, clientX: pt.x, clientY: pt.y
                      }));
                      if (!modeChecked && (pt.x - startX) >= 12) {
                        modeChecked = true;
                        var nowRect = btn.getBoundingClientRect();
                        if (Math.abs(nowRect.left - rect.left) < 2) {
                          window.dispatchEvent(new MouseEvent('mouseup', {
                            bubbles: true, cancelable: true, view: window, clientX: startX, clientY: startY
                          }));
                          window.__luolitDragMode = 'touch';
                          LuolitCasAutoBridge.onLog('drag switch to touch');
                          runTouchDrag();
                          return;
                        }
                        window.__luolitDragMode = 'mouse';
                        LuolitCasAutoBridge.onLog('drag mode=mouse steps=' + track.length + ' dur=' + trackPlan.duration);
                      }
                      stepIdx++;
                      if (stepIdx < track.length) {
                        setTimeout(tick, track[stepIdx].dt);
                      } else {
                        setTimeout(function(){
                          try {
                            window.dispatchEvent(new MouseEvent('mouseup', {
                              bubbles: true, cancelable: true, view: window, clientX: startX + moveX, clientY: startY
                            }));
                            setTimeout(function(){ pollAfterDrag(0); }, 240);
                          } catch (e) {
                            LuolitCasAutoBridge.onBlocked('js_drag_error', String(e));
                          }
                        }, releaseDelay);
                      }
                    } catch (e) {
                      LuolitCasAutoBridge.onBlocked('js_drag_error', String(e));
                    }
                  }
                  setTimeout(tick, 16 + Math.floor(Math.random() * 20));
                } catch (e) {
                  LuolitCasAutoBridge.onBlocked('js_drag_error', String(e));
                }
              };

              function waitSubmitAfterTacClosed(waits) {
                try {
                  if (window.__luolitFormSent) return;
                  var codeIn = document.querySelector('#codeInput, input[name="dynamicCode"], input[name="code"]');
                  var bodyTxt = document.body ? (document.body.innerText || '') : '';
                  if (codeIn || bodyTxt.indexOf('动态') >= 0 || bodyTxt.indexOf('验证码验证') >= 0 || document.title.indexOf('验证') >= 0) {
                    LuolitCasAutoBridge.onBlocked('dynamic_code', '需要企业微信动态验证码');
                    return;
                  }
                  var errNode = document.querySelector('#error');
                  var errMsg = errNode ? (errNode.innerText || errNode.textContent || '').trim() : '';
                  if (errMsg && (errMsg.indexOf('密码') >= 0 || errMsg.indexOf('用户名') >= 0 || errMsg.indexOf('不存在') >= 0 || errMsg.indexOf('锁定') >= 0 || errMsg.indexOf('冻结') >= 0)) {
                    LuolitCasAutoBridge.onBlocked('bad_credentials', errMsg);
                    return;
                  }
                  if (document.querySelector('#tianai-captcha')) {
                    waitForCaptcha(0);
                    return;
                  }
                  if (waits >= 12) {
                    window.__luolitSliderAttempt++;
                    LuolitCasAutoBridge.onLog('tac closed without submit attempt=' + window.__luolitSliderAttempt + ' err=' + (errMsg || 'none'));
                    if (window.__luolitSliderAttempt >= 3) {
                      LuolitCasAutoBridge.onBlocked('slider_closed', errMsg || '滑块验证关闭且未触发登录提交');
                      return;
                    }
                    window.__luolitNeedNewImg = true;
                    window.__luolitRefreshClicked = false;
                    var reLoginBtn = document.querySelector('#login');
                    if (reLoginBtn) reLoginBtn.click();
                    setTimeout(function(){ waitForCaptcha(0); }, 450);
                    return;
                  }
                  setTimeout(function(){ waitSubmitAfterTacClosed(waits + 1); }, 210);
                } catch (e) {
                  LuolitCasAutoBridge.onBlocked('js_drag_error', String(e));
                }
              }

              function pollAfterDrag(checks) {
                try {
                  if (window.__luolitFormSent) return;
                  var tacEl = document.querySelector('#tianai-captcha');
                  if (!tacEl) {
                    // TAC 已销毁，确认 2.5s 内是否真正触发表单提交；若被 TAC 自行关闭则立即重试或上报
                    waitSubmitAfterTacClosed(0);
                    return;
                  }
                  var errTip = document.querySelector('#tianai-captcha-tips.tianai-captcha-tips-error');
                  if (errTip || checks >= 8) {
                    window.__luolitSliderAttempt++;
                    LuolitCasAutoBridge.onLog('slider attempt ' + window.__luolitSliderAttempt + ' failed' + (errTip ? ' (tip)' : ' (stay)'));
                    if (window.__luolitSliderAttempt >= 3) {
                      LuolitCasAutoBridge.onBlocked('slider_failed', '滑块连续 3 次未通过');
                      return;
                    }
                    window.__luolitNeedNewImg = true;
                    window.__luolitRefreshClicked = false;
                    setTimeout(function(){ waitForCaptcha(0); }, 500);
                    return;
                  }
                  setTimeout(function(){ pollAfterDrag(checks + 1); }, 160);
                } catch (e) {
                  LuolitCasAutoBridge.onBlocked('js_drag_error', String(e));
                }
              }

              waitForFingerprint(0);
              } catch (e) {
                LuolitCasAutoBridge.onBlocked('js_error', String(e));
              }
            })();
        """.trimIndent()
    }
}
