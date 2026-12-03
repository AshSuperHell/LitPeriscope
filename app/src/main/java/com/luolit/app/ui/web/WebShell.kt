package com.luolit.app.ui.web

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import com.luolit.app.BuildConfig
import com.luolit.app.data.Store
import com.luolit.app.login.CardLoginActivity
import com.luolit.app.login.CardPayWebActivity
import com.luolit.app.login.CheckinWebActivity
import com.luolit.app.login.LoginActivity
import com.luolit.app.notify.AppNotifier
import com.luolit.app.notify.BackgroundHealth
import com.luolit.app.ui.TaskViewModel
import com.luolit.app.ui.UiState
import com.luolit.app.ui.theme.MonetPalette
import com.luolit.app.ui.theme.UiStyle

/**
 * Compose 只留一个壳：一块 WebView，加两件只有原生能做对的事。
 *
 * ## 为什么不让底栏留在 Compose
 *
 * 试过两种切法，最后选了"整屏一个 WebView"：
 *  - 底栏留 Compose + 内容进 Web：两套导航要双向同步（Compose 的 PagerState、
 *    Web 自己的路由），返回键还得判断是哪一层，横滑翻页的手势又会和 Web 内横向滚动打架；
 *  - 整屏进 Web：只有一个路由、一个返回栈，代价是翻页动画要 Web 自己做。
 *
 * 后者少一个状态机，所以选它。
 *
 * ## 这个壳负责的三件事
 *
 * 1. **安全区**：edge-to-edge 之后，状态栏/导航栏/输入法的高度由 Compose 算，
 *    用 padding 把 WebView 让进去。让 CSS 去猜 env(safe-area-inset-*) 在旧 WebView 上不可靠。
 * 2. **登录**：登录页是原生 Activity（要拿 Cookie），只能从这里发起、在这里收回。
 * 3. **返回键**：先问 Web 要不要消费（切回概览），不问就退出。
 */
@Composable
fun WebShell(
    state: UiState,
    vm: TaskViewModel,
    store: Store,
    version: String,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val bridge = remember { WebBridge(activity ?: context as Activity, vm, store, version) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pendingLogContent by remember { mutableStateOf<String?>(null) }
    var pendingLocationAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var returningFromExternalPay by rememberSaveable { mutableStateOf(false) }
    var returningFromExternalPowerPay by rememberSaveable { mutableStateOf(false) }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val ok = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val act = pendingLocationAction
        pendingLocationAction = null
        if (ok) {
            act?.invoke()
        } else {
            Toast.makeText(context, "未授予定位权限，无法获取当前位置", Toast.LENGTH_SHORT).show()
        }
    }

    val notifyPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted && !AppNotifier.canPostNotifications(context)) {
            runCatching { context.startActivity(BackgroundHealth.notificationSettingsIntent(context)) }
        }
        vm.refreshBackgroundHealth()
    }

    val settingsReturnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        vm.refreshBackgroundHealth()
    }

    val createLogDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val content = pendingLogContent
        pendingLogContent = null
        if (uri != null && content != null) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(content.toByteArray(Charsets.UTF_8))
                }
            }.isSuccess
            Toast.makeText(context, if (ok) "日志已导出" else "导出日志失败", Toast.LENGTH_SHORT).show()
        }
    }

    DisposableEffect(bridge) {
        bridge.onRequestNotificationPermission = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (AppNotifier.canPostNotifications(context)) {
                    vm.refreshBackgroundHealth()
                } else {
                    runCatching { notifyPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                        .onFailure {
                            runCatching {
                                settingsReturnLauncher.launch(BackgroundHealth.notificationSettingsIntent(context))
                            }
                        }
                }
            } else {
                runCatching {
                    settingsReturnLauncher.launch(BackgroundHealth.notificationSettingsIntent(context))
                }
            }
        }
        bridge.onRequestBatteryOptimization = {
            runCatching {
                settingsReturnLauncher.launch(BackgroundHealth.ignoreBatteryOptimizationIntent(context))
            }.onFailure {
                runCatching {
                    settingsReturnLauncher.launch(BackgroundHealth.batteryOptimizationListIntent())
                }.onFailure {
                    runCatching {
                        settingsReturnLauncher.launch(BackgroundHealth.appDetailsIntent(context))
                    }
                }
            }
        }
        bridge.onRequestExactAlarmPermission = {
            runCatching {
                settingsReturnLauncher.launch(BackgroundHealth.exactAlarmSettingsIntent(context))
            }
        }
        bridge.onRequestLocationPermission = { onGranted ->
            pendingLocationAction = onGranted
            runCatching {
                locationPermissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    ),
                )
            }.onFailure {
                pendingLocationAction = null
                Toast.makeText(context, "无法请求定位权限", Toast.LENGTH_SHORT).show()
            }
        }
        bridge.onExportLogDocument = { fileName, content ->
            pendingLogContent = content
            runCatching { createLogDocLauncher.launch(fileName) }
                .onFailure {
                    pendingLogContent = null
                    Toast.makeText(context, "无法打开文件选择器", Toast.LENGTH_SHORT).show()
                }
        }
        onDispose {
            bridge.onRequestNotificationPermission = null
            bridge.onRequestBatteryOptimization = null
            bridge.onRequestExactAlarmPermission = null
            bridge.onRequestLocationPermission = null
            bridge.onExportLogDocument = null
            bridge.release()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshBackgroundHealth()
                if (returningFromExternalPay) {
                    returningFromExternalPay = false
                    vm.onCardPayReturned()
                }
                if (returningFromExternalPowerPay) {
                    returningFromExternalPowerPay = false
                    vm.onPowerPayReturned()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    /* ---------------- 登录：原生 Activity 去，Cookie 回来 ---------------- */

    val loginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val cookie = if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringExtra(LoginActivity.RESULT_COOKIE)
        } else {
            null
        }
        vm.onLoginResult(cookie)
    }

    val cardLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val cookie = if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringExtra(CardLoginActivity.RESULT_COOKIE)
        } else {
            null
        }
        vm.onCardCookie(cookie)
    }

    val checkinWebLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        vm.onCheckinWebResult(result.resultCode == Activity.RESULT_OK)
    }

    val cardPayLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) vm.onCardPayReturned()
    }

    val powerPayLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) vm.onPowerPayReturned()
    }

    LaunchedEffect(state.loginRequest) {
        if (state.loginRequest > 0L) {
            runCatching { loginLauncher.launch(Intent(context, LoginActivity::class.java)) }
                .onFailure { vm.onLoginResult(null) }
            // 用完归零：Activity 重建后 effect 会带着旧值重跑，登录页就会自己弹出来
            vm.consumeLoginRequest()
        }
    }

    LaunchedEffect(state.card.bindRequest) {
        if (state.card.bindRequest > 0L) {
            runCatching { cardLauncher.launch(Intent(context, CardLoginActivity::class.java)) }
                .onFailure { vm.onCardCookie(null) }
            vm.consumeCardBindRequest()
        }
    }

    LaunchedEffect(state.card.payRequest) {
        if (state.card.payRequest == 0L) return@LaunchedEffect
        val url = state.card.payUrl
        try {
            if (url.isBlank()) return@LaunchedEffect
            if (CardPayWebActivity.isWebUrl(url)) {
                runCatching {
                    cardPayLauncher.launch(Intent(context, CardPayWebActivity::class.java).apply {
                        putExtra(CardPayWebActivity.EXTRA_PAY_URL, url)
                    })
                }.onFailure {
                    Toast.makeText(context, "无法打开校园卡支付页", Toast.LENGTH_SHORT).show()
                }
            } else {
                returningFromExternalPay = CardPayWebActivity.openExternal(context, url)
            }
        } finally {
            vm.consumeCardPayRequest()
        }
    }

    LaunchedEffect(state.power.payRequest) {
        if (state.power.payRequest == 0L) return@LaunchedEffect
        val url = state.power.payUrl
        try {
            if (url.isBlank()) return@LaunchedEffect
            if (CardPayWebActivity.isWebUrl(url)) {
                runCatching {
                    powerPayLauncher.launch(Intent(context, CardPayWebActivity::class.java).apply {
                        putExtra(CardPayWebActivity.EXTRA_PAY_URL, url)
                        putExtra(CardPayWebActivity.EXTRA_TITLE, "寝室电费充值")
                    })
                }.onFailure {
                    Toast.makeText(context, "无法打开电费支付页", Toast.LENGTH_SHORT).show()
                }
            } else {
                returningFromExternalPowerPay = CardPayWebActivity.openExternal(context, url)
            }
        } finally {
            vm.consumePowerPayRequest()
        }
    }

    LaunchedEffect(state.checkin.openWebRequest) {
        if (state.checkin.openWebRequest > 0L) {
            runCatching { checkinWebLauncher.launch(Intent(context, CheckinWebActivity::class.java)) }
                .onFailure { vm.onCheckinWebResult(false) }
            vm.consumeCheckinWebRequest()
        }
    }

    /* ---------------- 状态推送 ---------------- */

    LaunchedEffect(state) {
        // 状态由 WebBridge 在后台线程序列化；页面未 ready 前会暂存最新一份，ready() / onPageFinished 时立即下发
        bridge.push(state)
    }

    /* ---------------- 返回键 ---------------- */

    BackHandler(enabled = true) {
        val view = webView
        if (view == null) {
            activity?.finish()
            return@BackHandler
        }
        // 先让 Web 处理（设置→概览、非首页→首页），它不要才退出 App。
        // 反过来做的话，在二级页面按返回会直接退到桌面。
        view.evaluateJavascript("window.__neoBack?window.__neoBack():false") { result ->
            if (result?.trim('"') != "true") activity?.finish()
        }
    }

    /*
     * 内边距只算左右（横屏挖孔）与底部（手势条 + 输入法）。
     *
     * **顶部一点不让**：状态栏本来就是隐藏的，让出来就是页面顶上那条"白边"，
     * 概览那行时间/状态灯会被压到白边下面。displayCutout 的顶部也不让 ——
     * 竖屏的挖孔在中间，页头内容从左边开始，不会撞上；横屏的挖孔在左右，归
     * 下面的 Horizontal 处理。
     */
    val sideBottom = WindowInsets.safeDrawing
        .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
        .asPaddingValues()

    /*
     * 输入法可见性直接交给 Web（`window.__neoKeyboard`）。
     *
     * 让 Web 去猜 innerHeight 变矮并不可靠：外面这层 padding 一变，WebView 的
     * 布局视口虽然缩了，resize 的时机和值在旧 WebView 上都不稳；原生 insets 是
     * 权威值，键盘一露头 Web 就能把 dock 收走，不会先被顶上去再滑下来。
     */
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    LaunchedEffect(imeBottom, webView) {
        val view = webView ?: return@LaunchedEffect
        view.post {
            runCatching {
                view.evaluateJavascript(
                    "window.__neoKeyboard&&window.__neoKeyboard(${imeBottom > 0})",
                    null,
                )
            }
        }
    }

    val palette = MonetPalette.resolve(
        context = context,
        dark = state.dark,
        uiStyle = state.uiStyle,
        dynamicColor = state.dynamicColor,
        seedId = state.seedColor,
        amoled = state.amoled,
    )

    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                if (state.uiStyle == UiStyle.M3E) {
                    drawRect(Color(palette.bgArgb))
                    return@drawBehind
                }
                /*
                 * Neo 模式 body 背景：radial-gradient(120% 80% at 18% -10%, face-top 0%, 透明 55%)
                 */
                val dark = state.dark
                drawRect(if (dark) Color(0xFF24262C) else Color(0xFFE7EAF1))
                val rx = size.width * 1.2f
                val ry = size.height * 0.8f
                val face = if (dark) Color(0xFF2C2F37) else Color(0xFFEDF0F6)
                val faceTransparent = if (dark) Color(0x002C2F37) else Color(0x00EDF0F6)
                withTransform({ scale(scaleX = rx / ry, scaleY = 1f, pivot = Offset.Zero) }) {
                    drawRect(
                        Brush.radialGradient(
                            0f to face,
                            0.55f to faceTransparent,
                            center = Offset(size.width * 0.18f * ry / rx, -size.height * 0.10f),
                            radius = ry,
                        ),
                    )
                }
            },
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .padding(sideBottom),
            factory = { ctx ->
                createWebView(ctx, bridge, palette.bgArgb).also {
                    webView = it
                    bridge.attach(it)
                    // 带上安装时间戳：WebView 会缓存拦截到的 https 响应，
                    // 换包后地址不变就可能继续吃上一版的 JS——改完 CSS 看不到变化，最费时间。
                    it.loadUrl("$INDEX_URL?v=${installStamp(ctx)}")
                }
            },
            update = { view ->
                // 只改底色：加载中/透明区域不该闪白，尤其在深色下
                view.setBackgroundColor(palette.bgArgb)
            },
        )
    }
}

/**
 * WebView 的配置项每条都有理由，别照着模板抄：
 * - `allowFileAccess = false`：页面从 asset loader 的 https 域名进来，不需要 file:// 权限；
 *   开着等于给 XSS 留一条读本地文件的退路。
 * - `textZoom = 100`：字号由 CSS 变量控制。系统字号再乘一次会出现"设置里选大、
 *   实际变大两档"，而且和原生页的字号对不上。
 * - `cacheMode = LOAD_NO_CACHE`：页面本身在 assets 里，不走 HTTP 缓存；WebView 会把拦截
 *   请求当成可缓存资源导致换包后吃到旧 JS，所以显式禁用缓存（配合 `?v=installStamp`）。
 */
@SuppressLint("SetJavaScriptEnabled")
private fun createWebView(context: Context, bridge: WebBridge, bgArgb: Int): WebView {
    val loader = WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .build()

    return WebView(context).apply {
        setBackgroundColor(bgArgb)
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false

        /*
         * 双指缩放必须在这里掐死，不能只靠 WebSettings.setSupportZoom(false)。
         *
         * setSupportZoom 只关掉了 WebView 自己的缩放控件/双击缩放，Android 上
         * Chromium 的 pinch 仍会改 visual viewport 的 scale。我们的页面靠
         * `#app { height:100% }` 的高度链 + `position:fixed` 的 dock 排版，一旦
         * visual viewport 被缩放，内容层被平移出视口、dock 却还钉在底部 —— 就是白屏。
         * 而且 WebView 会把缩放状态留在实例里，重进 App 还是白的。
         *
         * 第二根手指落下（ACTION_POINTER_DOWN）就吞掉整个手势，直到所有手指抬起。
         * 单指滚动/下拉刷新完全不受影响。
         */
        var pinching = false
        setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN -> pinching = true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (ev.pointerCount <= 1) pinching = false
                }
            }
            pinching
        }
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            textZoom = 100
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = true
            // 页面来自 assets，不需要走缓存；拦截响应在部分 WebView 上会被当成可缓存资源
            cacheMode = WebSettings.LOAD_NO_CACHE
        }

        addJavascriptInterface(bridge, "AndroidBridge")

        webViewClient = object : WebViewClientCompat() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? = loader.shouldInterceptRequest(request.url)

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                bridge.onPageReady()
                // 白屏时没有 DevTools 可用：把页面自己的诊断结果打到 logcat。
                // 只在 debug 打，线上不往日志里写课程名/姓名。
                if (BuildConfig.DEBUG) {
                    view.postDelayed({
                        view.evaluateJavascript(
                            "JSON.stringify(window.__neoDebug?window.__neoDebug():{noProbe:true})",
                        ) { result -> android.util.Log.i("WebProbe", result) }
                    }, 1200)
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean {
                val url = request.url
                // 自己的页面（assets）继续在 WebView 里走
                if (url.host == "appassets.androidplatform.net") return false
                // 仅放行 http/https 外链（帮助文档、Gitee）交给系统浏览器，拦截其它自定义 scheme
                val scheme = url.scheme?.lowercase()
                if (scheme == "http" || scheme == "https") {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url)) }
                }
                return true
            }
        }

        webChromeClient = object : WebChromeClient() {
            // 仅在 debug 包输出控制台日志，避免 release 环境泄漏信息或产生额外日志开销
            override fun onConsoleMessage(msg: android.webkit.ConsoleMessage): Boolean {
                if (BuildConfig.DEBUG) {
                    android.util.Log.i("WebConsole", "${msg.messageLevel()} ${msg.message()} @${msg.lineNumber()}")
                }
                return true
            }
        }
    }
}

private const val INDEX_URL = "https://appassets.androidplatform.net/assets/www/index.html"

/** 每次安装都会变的时间戳，用作资源版本号。 */
private fun installStamp(context: Context): Long = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
}.getOrDefault(System.currentTimeMillis())
