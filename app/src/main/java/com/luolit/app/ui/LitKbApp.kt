package com.luolit.app.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.login.CardLoginActivity
import com.luolit.app.login.LoginActivity
import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LitKbTheme
import com.luolit.app.ui.theme.LocalExtraColors
import kotlinx.coroutines.delay

@Composable
fun LitKbApp(state: UiState, vm: TaskViewModel) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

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

    val startLogin: () -> Unit = {
        loginLauncher.launch(Intent(context, LoginActivity::class.java))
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

    LaunchedEffect(state.toast) {
        val message = state.toast ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        delay(600)
        vm.consumeToast()
    }

    LaunchedEffect(state.loginRequest) {
        if (state.loginRequest > 0L) {
            startLogin()
            // 用完即清：计数器留着 > 0 的旧值，Activity 重建后 effect 重跑，
            // 登录页会在没人点「登录」的情况下自己弹出来
            vm.consumeLoginRequest()
        }
    }

    LaunchedEffect(state.card.bindRequest) {
        if (state.card.bindRequest > 0L) {
            runCatching { cardLauncher.launch(Intent(context, CardLoginActivity::class.java)) }
                .onFailure { vm.onCardCookie(null) }
            // 与 loginRequest 同理：消费完归零，防止重建后绑定页自己弹出来
            vm.consumeCardBindRequest()
        }
    }

    LitKbTheme(spec = state.theme, fontScale = state.fontScale) {
        val haptics = rememberHaptics(state.haptics)
        CompositionLocalProvider(LocalHaptics provides haptics) {
            val configuration = LocalConfiguration.current
            val portrait = configuration.screenHeightDp >= configuration.screenWidthDp
            val wide = configuration.screenWidthDp >= 620
            val gridLayout = wide && !portrait

            val routes = state.nav.visible
            val routesNow = rememberUpdatedState(routes)
            val pagerState = remember {
                PagerState(currentPage = routes.indexOf(vm.route.value).coerceAtLeast(0)) {
                    routesNow.value.size
                }
            }
            val scope = rememberCoroutineScope()
            val nav = remember { PagerNav() }
            LaunchedEffect(routes) {
                val page = routes.indexOf(vm.route.value).coerceAtLeast(0)
                if (pagerState.currentPage != page) pagerState.scrollToPage(page)
            }
            val navigate: (Route) -> Unit = { target ->
                val page = routes.indexOf(target)
                if (page >= 0) {
                    vm.setRoute(target)
                    nav.launch(scope, pagerState, page)
                }
            }

            val capsule = state.dockStyle == DockStyle.Capsule
            var dockHeight by remember { mutableStateOf(0.dp) }
            val density = LocalDensity.current

            if (portrait) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = {
                        SnackbarHost(snackbar, Modifier.padding(bottom = if (capsule) dockHeight else 0.dp))
                    },
                    contentWindowInsets = WindowInsets.safeDrawing,
                    bottomBar = {
                        if (state.phase == Phase.Ready && !capsule) {
                            DockBar(style = state.dockStyle, routes = routes, pager = pagerState, onSelect = navigate)
                        }
                    },
                ) { inner ->
                    Box(Modifier.fillMaxSize()) {
                        CompositionLocalProvider(LocalDockSpace provides if (capsule) dockHeight else 0.dp) {
                            Box(Modifier.fillMaxSize().padding(inner)) {
                                ContentArea(
                                    state = state,
                                    vm = vm,
                                    nav = nav,
                                    routes = routes,
                                    pagerState = pagerState,
                                    wide = wide,
                                    grid = gridLayout,
                                    onLogin = startLogin,
                                    onWebDavImport = { vm.requestDavImport() },
                                    onRefresh = { vm.refresh() },
                                )
                            }
                        }
                        if (state.phase == Phase.Ready && capsule) {
                            DockBar(
                                style = DockStyle.Capsule,
                                routes = routes,
                                pager = pagerState,
                                onSelect = navigate,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .onSizeChanged { dockHeight = with(density) { it.height.toDp() } },
                            )
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(WindowInsets.safeDrawing.asPaddingValues())
                        .padding(Dim.md),
                ) {
                    Row(Modifier.fillMaxSize()) {
                        if (state.phase == Phase.Ready) {
                            SidePanel(routes = routes, pager = pagerState, onSelect = navigate, state = state)
                            Spacer(Modifier.width(Dim.gap))
                        }
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            ContentArea(
                                state = state,
                                vm = vm,
                                nav = nav,
                                routes = routes,
                                pagerState = pagerState,
                                wide = wide,
                                grid = gridLayout,
                                onLogin = startLogin,
                                onWebDavImport = { vm.requestDavImport() },
                                onRefresh = { vm.refresh() },
                            )
                        }
                    }
                    SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = Dim.gap))
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/* 导航                                                                */
/* ------------------------------------------------------------------ */

@Composable
private fun SidePanel(
    routes: List<Route>,
    pager: PagerState,
    onSelect: (Route) -> Unit,
    state: UiState,
) {
    val highlight = routes.getOrNull(pager.currentPage)
    Column(
        modifier = Modifier
            .width(216.dp)
            .fillMaxHeight()
            .clip(Dim.dialogShape)
            .background(LocalExtraColors.current.card)
            .padding(horizontal = Dim.md, vertical = Dim.gap),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Dim.sm, vertical = Dim.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark()
            Spacer(Modifier.width(Dim.md))
            Column {
                Text("洛理Lite", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text("洛阳理工学院", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(Dim.section))
        SideSectionLabel("导航")
        navItemsOf(routes).forEach { item ->
            SideNavRow(item = item, selected = highlight == item.route, onClick = { onSelect(item.route) })
        }
        Spacer(Modifier.height(Dim.section))
        SideSectionLabel("本学期")
        val data = state.snapshot?.data
        SideInfoRow("当前周", data?.currentWeek?.takeIf { it > 0 }?.let { "第 $it 周" } ?: "—")
        SideInfoRow("课程数", data?.let { "${it.grades.stat.courses} 门成绩" } ?: "—")
        SideInfoRow("课表", data?.let { "${it.weeks.size} 周" } ?: "—")
        Spacer(Modifier.weight(1f))
        val user = state.snapshot?.user
        // 和概览首行共用同一个称呼：设了昵称，左下角跟着一起改。
        // 之前这里直接取教务姓名，于是概览叫「小明」、左下角还叫「张三」，像两个人。
        // 名字缺数据时的回落也交给 overviewName（统一「同学」），副行负责说明登录状态。
        val displayName = overviewName(state.nameMode, state.nickname, user?.name)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Dim.innerShape)
                .background(LocalExtraColors.current.cardAlt)
                .padding(horizontal = Dim.md, vertical = Dim.controlPadV),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(displayName.take(1), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(Dim.md))
            Column(Modifier.weight(1f)) {
                Text(displayName, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                Text(
                    when {
                        // 侧栏只有一百多 dp：旧文案「登录态已失效 · 只读」会被截成「…· 只」，
                        // 索性只说到「失效」，只读的事实由概览上的提示负责。
                        state.readOnly && state.everExpired -> "登录已失效"
                        state.readOnly -> "未登录 · 浏览缓存"
                        else -> user?.id?.ifBlank { "已登录" } ?: "已登录"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.readOnly && state.everExpired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun BrandMark(size: Int = 30) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(size / 3))
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Text("洛", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun SideSectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f), modifier = Modifier.padding(start = Dim.md, bottom = Dim.sm))
}

@Composable
private fun SideNavRow(item: NavItem, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent)
            .hapticClickable(onClick = onClick)
            .padding(horizontal = Dim.md, vertical = Dim.controlPadV),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(item.icon, contentDescription = null, modifier = Modifier.size(19.dp), tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(Dim.gap))
        Text(item.route.label, style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun SideInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dim.md, vertical = Dim.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/* ------------------------------------------------------------------ */
/* 内容区                                                              */
/* ------------------------------------------------------------------ */

/**
 * 页面外壳：大标题 + 右上角动作 + 内容。
 *
 * 内容区自动带**下拉刷新**：从 [LocalRefresh] 取当前的刷新状态（由外壳注入）。
 * 指示器画在标题下方、内容顶部，而不是压在标题行上 —— 从页头下拉时，
 * 眼睛刚好落在标题与第一张卡之间。
 */
@Composable
fun PageScaffold(
    title: String,
    subtitle: String? = null,
    wide: Boolean,
    actions: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val refresh = LocalRefresh.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = Dim.pagePad(wide)),
    ) {
        Spacer(Modifier.height(if (wide) Dim.gap else Dim.md))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.displaySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (actions != null) actions()
        }
        Spacer(Modifier.height(Dim.titleGap(wide)))
        Box(Modifier.weight(1f)) {
            if (refresh == null) {
                content()
            } else {
                PullRefreshBox(
                    state = refresh.state,
                    refreshing = refresh.refreshing,
                    onRefresh = refresh.onRefresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    content()
                }
            }
        }
    }
}

/**
 * 从 [UiState] 推 [RefreshState]。
 *
 * 四种来源严格分开：正在刷新 → Busy；有结论 → Ok / Notice（未登录）/ Warn（失效、失败）。
 * **「未登录」不是警告**：主动退出登录的人没做错事，这里给中性提示，
 * 只有「登录态被服务端判失效」才亮黄三角。
 */
fun refreshStateFor(state: UiState): RefreshState = when {
    state.refreshing -> RefreshState.Busy
    state.refreshMark == RefreshMark.Ok -> RefreshState.Ok
    state.refreshMark == RefreshMark.Notice -> RefreshState.Notice(
        reason = state.refreshReason ?: "未登录",
    )
    state.refreshMark == RefreshMark.Warn -> RefreshState.Warn(
        reason = state.refreshReason ?: "登录已失效",
    )
    else -> RefreshState.Idle
}

@Composable
private fun ContentArea(
    state: UiState,
    vm: TaskViewModel,
    nav: PagerNav,
    routes: List<Route>,
    pagerState: PagerState,
    wide: Boolean,
    grid: Boolean,
    onLogin: () -> Unit,
    onWebDavImport: () -> Unit,
    onRefresh: () -> Unit,
) {
    when (state.phase) {
        Phase.Boot, Phase.Loading -> LoadingScreen()
        Phase.Failed -> ErrorScreen(state.error) { onRefresh() }
        Phase.NeedLogin -> LoginGate(onLogin = onLogin, onWebDavImport = onWebDavImport)
        Phase.DavSetup -> DavSetupScreen(state = state, vm = vm, onCancel = { vm.cancelDavImport() }, onLogin = onLogin)
        Phase.Ready -> Box(Modifier.fillMaxSize()) {
            RoutePager(state = state, vm = vm, nav = nav, routes = routes, pagerState = pagerState, wide = wide, grid = grid, onLogin = onLogin, onWebDavImport = onWebDavImport, onRefresh = onRefresh)
        }
    }
}

@Composable
private fun RoutePager(
    state: UiState,
    vm: TaskViewModel,
    nav: PagerNav,
    routes: List<Route>,
    pagerState: PagerState,
    wide: Boolean,
    grid: Boolean,
    onLogin: () -> Unit,
    onWebDavImport: () -> Unit,
    onRefresh: () -> Unit,
) {
    val pages = routes

    LaunchedEffect(pagerState, pages) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            if (nav.programmatic) return@collect
            val target = pages.getOrNull(page) ?: return@collect
            if (vm.route.value != target) vm.setRoute(target)
        }
    }
    LaunchedEffect(pagerState, vm, pages) {
        vm.route.collect { route ->
            val page = pages.indexOf(route)
            if (page >= 0) nav.run(pagerState, page)
        }
    }
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(pagerState) {
        delay(400)
        warm = true
    }
    // **下拉刷新挂在分页器外层的 CompositionLocal 上**：五个页面共用同一条刷新动作，
    // 指示器由各自的 PageScaffold 画在标题下方（见 PageScaffold 里的 PullRefreshBox），
    // 不会压在大标题上，也不会出现「概览能下拉、考试不能」的割裂。
    // 手势本身走 nestedScroll，只在当前页已经滚到顶部时才接管，和翻页互不干扰。
    CompositionLocalProvider(
        LocalRefresh provides RefreshController(
            state = refreshStateFor(state),
            refreshing = state.refreshing,
            onRefresh = onRefresh,
        ),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = if (warm) pages.size else 1,
            key = { pages.getOrNull(it)?.name ?: "page$it" },
        ) { page ->
            val pageRoute = pages.getOrNull(page) ?: return@HorizontalPager
            when (pageRoute) {
                Route.Overview -> OverviewScreen(state, vm, wide, onLogin, onRefresh)
                Route.Week -> WeekScreen(state, vm, grid, wide, Modifier.fillMaxWidth(), onLogin, onRefresh)
                Route.Exam -> ExamScreen(state, vm, wide, onLogin, onRefresh)
                Route.Grades -> GradesScreen(state, vm, wide, Modifier.fillMaxWidth(), onLogin, onRefresh)
                Route.Settings -> SettingsScreen(
                    state = state,
                    vm = vm,
                    onLogin = onLogin,
                    wide = wide,
                    // 离开设置页再回来时，从一级菜单重新开始
                    isCurrent = pagerState.currentPage == page,
                )
            }
        }
    }
}

@Composable
private fun LoadingScreen() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(Dim.section))
            Text("正在从教务系统读取…", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ErrorScreen(message: String?, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(Dim.xl), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("读取失败", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(Dim.md))
            Text(message ?: "未知错误", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(Dim.xl))
            ActionButton(text = "重试", tone = ButtonTone.Solid, onClick = onRetry)
        }
    }
}

@Composable
private fun LoginGate(onLogin: () -> Unit, onWebDavImport: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(WindowInsets.safeDrawing.asPaddingValues()),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 460.dp).padding(Dim.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BrandMark(size = 52)
            Spacer(Modifier.height(Dim.gap))
            Text("洛理Lite", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(Dim.xl))
            ActionButton(text = "登录教务系统", tone = ButtonTone.Solid, onClick = onLogin, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(Dim.md))
            ActionButton(text = "WebDAV 配置导入", onClick = onWebDavImport, modifier = Modifier.fillMaxWidth())
        }
    }
}
