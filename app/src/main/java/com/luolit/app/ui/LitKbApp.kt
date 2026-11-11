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
import com.journeyapps.barcodescanner.ScanContract
import com.luolit.app.login.CardLoginActivity
import com.luolit.app.login.LoginActivity
import com.luolit.app.scan.buildScanOptions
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

    // 校园卡绑定：和教务登录是两条独立的入口，两边结果各归各的，互不影响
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

    // ZXing 扫码：CaptureActivity 自己处理相机权限，回传扫到的文本
    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        vm.onScanResult(result.contents)
    }
    val startScan: () -> Unit = {
        vm.setScanning(true)
        runCatching { scanLauncher.launch(buildScanOptions()) }
            .onFailure { vm.onScanResult(null) }
    }

    LaunchedEffect(state.toast) {
        val message = state.toast ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        delay(600)
        vm.consumeToast()
    }

    // 只读态下点了需要账号的操作（刷新 / 加考试）：这里统一拉起登录页。
    // 页面只管把意图交给 ViewModel，不必各自记住「失效时该开登录页」这条规则。
    LaunchedEffect(state.loginRequest) {
        if (state.loginRequest > 0L) startLogin()
    }

    // 校园卡绑定页同理：页面只把「要绑定」的意图交给 ViewModel，开哪个 Activity 由外壳决定
    LaunchedEffect(state.card.bindRequest) {
        if (state.card.bindRequest > 0L) {
            runCatching { cardLauncher.launch(Intent(context, CardLoginActivity::class.java)) }
                .onFailure { vm.onCardCookie(null) }
        }
    }

    LitKbTheme(spec = state.theme, fontScale = state.fontScale) {
        // 触感开关在设置里，作用范围是整个 App：dock、按钮、下拉、手势都从这里取，
        // 一处关掉全部静音。放进组合局部变量而不是逐层传参：它要在几十个控件里被读到。
        val haptics = rememberHaptics(state.haptics)
        CompositionLocalProvider(LocalHaptics provides haptics) {
            val configuration = LocalConfiguration.current
            val portrait = configuration.screenHeightDp >= configuration.screenWidthDp
            val wide = configuration.screenWidthDp >= 620
            val gridLayout = wide && !portrait
            // 分页状态提到外壳层：dock 高亮直接读它，滑动过程中不必把路由写进全局状态
            // 不用 rememberPagerState：它把页码存进 savedState，进程被回收后页码会单独恢复，
            // 而路由不会 —— 于是 dock 高亮（读页码）与路由各说各话，点「概览」还会因为
            // 「路由本来就是概览」而不响应。这里让翻页位置只由路由的初始值起步，之后以分页为准。
            //
            // 页数与页码都跟着「可见页面列表」走（用户可以在设置里改顺序、藏页面）：
            // 用 rememberUpdatedState 把最新列表交给 pageCount 的 lambda，避免整个 PagerState
            // 重建 —— 重建会把滚动位置和正在跑的动画一起丢掉。
            val routes = state.nav.visible
            val routesNow = rememberUpdatedState(routes)
            val pagerState = remember {
                PagerState(currentPage = routes.indexOf(vm.route.value).coerceAtLeast(0)) {
                    routesNow.value.size
                }
            }
            val scope = rememberCoroutineScope()
            val nav = remember { PagerNav() }
            // 排布变了（换顺序 / 藏页面）→ 页码整体平移。不重新对齐的话，画面会停在
            // 「位置没动、内容换人」的那一页上：明明刚在设置里把课表挪到第一页，
            // 回到导航却还停在原来的第 3 格。
            LaunchedEffect(routes) {
                val page = routes.indexOf(vm.route.value).coerceAtLeast(0)
                if (pagerState.currentPage != page) pagerState.scrollToPage(page)
            }
            // 点 dock / 侧栏的唯一入口：先写路由，再**当场**开动画。
            // 反过来（只写路由、等副作用去翻页）要等一次重组，点下去到画面动起来会晚两帧。
            val navigate: (Route) -> Unit = { target ->
                val page = routes.indexOf(target)
                if (page >= 0) {
                    vm.setRoute(target)
                    nav.launch(scope, pagerState, page)
                }
            }

            // 胶囊样式不占底栏位（占位就会在它背后留一条通栏底板），于是内容会一直画到
            // 屏幕底部。列表据此在自己的底部内边距里补上这段高度。
            val capsule = state.dockStyle == DockStyle.Capsule
            var dockHeight by remember { mutableStateOf(0.dp) }
            val density = LocalDensity.current

            if (portrait) {
                // 手机 / 竖屏平板：底部 dock
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = {
                        // 胶囊是浮层：提示条要抬到它上面，否则会被压在胶囊底下
                        SnackbarHost(snackbar, Modifier.padding(bottom = if (capsule) dockHeight else 0.dp))
                    },
                    contentWindowInsets = WindowInsets.safeDrawing,
                    bottomBar = {
                        // 登录门 / 加载 / 错误页不挂 dock：这时点标签只会把高亮挪走、内容不动，
                        // 看着像「点了没反应」，不如整屏交给单个引导操作。
                        // 经典样式是通栏底栏，占自己的位置；胶囊是浮层，见下面的 Box。
                        if (state.phase == Phase.Ready && !capsule) {
                            DockBar(
                                style = state.dockStyle,
                                routes = routes,
                                pager = pagerState,
                                onSelect = navigate,
                            )
                        }
                    },
                ) { inner ->
                    Box(Modifier.fillMaxSize()) {
                        CompositionLocalProvider(
                            LocalDockSpace provides if (capsule) dockHeight else 0.dp,
                        ) {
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
                                    onScan = startScan,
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
                // 横屏：左侧悬浮圆角侧栏 + 右侧内容
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(WindowInsets.safeDrawing.asPaddingValues())
                        .padding(Dim.md),
                ) {
                    Row(Modifier.fillMaxSize()) {
                        // 与竖屏 dock 同理：非就绪态不给导航，避免点了没反应
                        if (state.phase == Phase.Ready) {
                            SidePanel(
                                routes = routes,
                                pager = pagerState,
                                onSelect = navigate,
                                state = state,
                            )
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
                                onScan = startScan,
                                onRefresh = { vm.refresh() },
                            )
                        }
                    }
                    SnackbarHost(
                        snackbar,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = Dim.gap),
                    )
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/* 导航                                                                */
/* ------------------------------------------------------------------ */

/** 横屏侧栏：悬浮圆角面板，顶部品牌、中间导航、底部账号。 */
@Composable
private fun SidePanel(
    routes: List<Route>,
    pager: PagerState,
    onSelect: (Route) -> Unit,
    state: UiState,
) {
    // 高亮读分页位置而不是路由：点下去就亮，不必等翻页停稳后写回路由。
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
                Text(
                    "洛阳理工学院",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(Dim.section))
        SideSectionLabel("导航")
        navItemsOf(routes).forEach { item ->
            SideNavRow(
                item = item,
                selected = highlight == item.route,
                onClick = { onSelect(item.route) },
            )
        }

        Spacer(Modifier.height(Dim.section))
        SideSectionLabel("本学期")
        val data = state.snapshot?.data
        SideInfoRow(
            "当前周",
            data?.currentWeek?.takeIf { it > 0 }?.let { "第 $it 周" } ?: "—",
        )
        SideInfoRow("课程数", data?.let { "${it.grades.stat.courses} 门成绩" } ?: "—")
        SideInfoRow("课表", data?.let { "${it.weeks.size} 周" } ?: "—")

        Spacer(Modifier.weight(1f))

        val user = state.snapshot?.user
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
                Text(
                    (user?.name?.take(1) ?: "?"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.width(Dim.md))
            Column(Modifier.weight(1f)) {
                Text(
                    user?.name?.ifBlank { "未登录" } ?: if (state.phase == Phase.NeedLogin) "未登录" else "同学",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
                Text(
                    when {
                        // 只读态在侧栏也要看得出来：这里原本写的是账号 ID，
                        // 失效后 ID 还在，容易让人以为登录态没问题
                        state.readOnly -> "登录态已失效 · 只读"
                        else -> user?.id?.ifBlank { "已登录" } ?: "已登录"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.readOnly) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

/** 品牌方块：一个「洛」字，比单字母 L 更像中文应用。 */
@Composable
fun BrandMark(size: Int = 30) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(size / 3))
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "洛",
            color = MaterialTheme.colorScheme.onPrimary,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Black,
        )
    }
}

@Composable
private fun SideSectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        modifier = Modifier.padding(start = Dim.md, bottom = Dim.sm),
    )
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
        Icon(
            item.icon,
            contentDescription = null,
            modifier = Modifier.size(19.dp),
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(Dim.gap))
        Text(
            item.route.label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun SideInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dim.md, vertical = Dim.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/* ------------------------------------------------------------------ */
/* 内容区                                                              */
/* ------------------------------------------------------------------ */

/** 页面外壳：大标题 + 右上角动作 + 内容。五个页面共用同一套留白与标题字号。 */
@Composable
fun PageScaffold(
    title: String,
    subtitle: String? = null,
    wide: Boolean,
    actions: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = Dim.pagePad(wide)),
    ) {
        // 标题上沿的留白：宽屏松一点，窄屏收一点（与 titleGap 同一套档位）
        Spacer(Modifier.height(if (wide) Dim.gap else Dim.md))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.displaySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (actions != null) actions()
        }
        Spacer(Modifier.height(Dim.titleGap(wide)))
        Box(Modifier.weight(1f)) { content() }
    }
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
    onScan: () -> Unit,
    onRefresh: () -> Unit,
) {
    when (state.phase) {
        Phase.Boot, Phase.Loading -> LoadingScreen()
        Phase.Failed -> ErrorScreen(state.error) { onRefresh() }
        Phase.NeedLogin -> LoginGate(
            busy = state.scanning,
            message = state.scanMessage,
            onLogin = onLogin,
            onScan = onScan,
        )
        Phase.Ready -> Column(Modifier.fillMaxSize()) {
            // 只读态常驻一条横幅：它不属于任何一页，所以挂在分页之上，
            // 翻页时不跟着滑、五页共享同一条说明。
            if (state.readOnly) {
                ReadOnlyBanner(
                    lastSyncAt = state.lastSyncAt,
                    onLogin = onLogin,
                    modifier = Modifier.padding(
                        start = Dim.pagePad(wide),
                        end = Dim.pagePad(wide),
                        top = 8.dp,
                    ),
                )
            }
            Box(Modifier.weight(1f)) {
                RoutePager(
                    state = state,
                    vm = vm,
                    nav = nav,
                    routes = routes,
                    pagerState = pagerState,
                    wide = wide,
                    grid = grid,
                    onLogin = onLogin,
                    onScan = onScan,
                )
            }
        }
    }
}

/**
 * 五个页面横向排布，左右滑动切换。
 *
 * 有三条路径会动分页，节拍各不相同，这是刻意的：
 *
 *  - **点 dock / 侧栏**：`PagerNav.launch` 在点击当下就开动画，同一帧开始滑。
 *    只写路由、等这里的效果去翻页的话，要等一次重组 + 副作用调度，实测画面晚约两帧
 *    （50ms），主观上就是「点下去先愣一下」。
 *  - **页面内跳转**（「查看课表」「全部成绩」）：只写路由，由下面的收集器开动画。
 *    这类跳转不在手指底下，多等一帧没有感知。
 *  - **手势滑动**：停稳后（`settledPage`）写一次路由。
 *
 * 高亮（dock / 侧栏）不参与这三条：它直接读 `pagerState.currentPage`，越半页即亮。
 * 曾经为了让高亮立刻跟随而把路由写回提前到 `currentPage`，结果每越半页就换一次
 * `UiState`，可见页面跟着整块重组，滑动中途掉帧 —— 所以高亮与路由始终分开取。
 *
 * 路由不在这里当参数传，而是就地收集：这样它变化时只影响这个函数，五个页面不会
 * 因为「父级读到新值」而整体重组。
 */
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
    onScan: () -> Unit,
) {
    val pages = routes

    // 手势 → 路由：停稳后写一次。
    LaunchedEffect(pagerState, pages) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            if (nav.programmatic) return@collect
            // 排布刚变、分页还没校正时可能读到越界位置，忽略这一帧即可
            val target = pages.getOrNull(page) ?: return@collect
            if (vm.route.value != target) vm.setRoute(target)
        }
    }
    // 路由 → 翻页：服务页面内部跳转。dock 点击已在当下开动画，这里目标相同会直接跳过。
    LaunchedEffect(pagerState, vm, pages) {
        vm.route.collect { route ->
            val page = pages.indexOf(route)
            if (page >= 0) nav.run(pagerState, page)
        }
    }
    // 五页全部预组合。
    //
    // 分页只会组合「当前页 ± beyondViewportPageCount」这几页，超出的等滚到跟前才组合。
    // 那份组合工作夹在翻页动画中间就会变成一个 300ms 级的长帧 —— 画面定格在中间那一页上，
    // 用户看到的就是「点了考试，界面先在课表停一下」。所以先把五页都组合出来：
    // 之后任何跳转都只剩滚动，不再触发组合。
    //
    // 但不放在第一帧做：进「就绪」的那一刻要画首屏，再叠五页的组合，启动会明显一顿。
    // 先只组合当前页与邻页，等半秒（用户还在看首屏）再把剩下两页补齐。
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(pagerState) {
        delay(400)
        warm = true
    }
    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        beyondViewportPageCount = if (warm) pages.size else 1,
        // key 用路由名：换顺序时同一页跟着它自己的数据走，不会把滚动位置串到别的页上
        key = { pages.getOrNull(it)?.name ?: "page$it" },
    ) { page ->
        val pageRoute = pages.getOrNull(page) ?: return@HorizontalPager
        when (pageRoute) {
            Route.Overview -> OverviewScreen(state, vm, wide)
            Route.Week -> WeekScreen(state, vm, grid, wide, Modifier.fillMaxWidth())
            Route.Exam -> ExamScreen(state, vm, wide)
            Route.Grades -> GradesScreen(state, vm, wide, Modifier.fillMaxWidth())
            Route.Settings -> SettingsScreen(state, vm, onLogin, onScan, wide, Modifier.fillMaxWidth())
        }
    }
}

/**
 * 刷新按钮：转圈 → 对号 / 叉。
 *
 * 结果直接画在按钮上，不再弹「已更新」那种 snackbar 黑条。
 */
@Composable
fun RefreshAction(
    busy: Boolean,
    mark: RefreshMark = RefreshMark.None,
    onClick: () -> Unit,
) {
    val accent = when (mark) {
        RefreshMark.Success -> LocalExtraColors.current.success
        RefreshMark.Failure -> MaterialTheme.colorScheme.error
        RefreshMark.None -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = Modifier
            .size(Dim.actionSize)
            .clip(CircleShape)
            .background(LocalExtraColors.current.cardAlt)
            .hapticClickable(enabled = !busy, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when {
            busy -> CircularProgressIndicator(
                modifier = Modifier.size(17.dp),
                strokeWidth = 2.dp,
            )
            mark == RefreshMark.Success -> Icon(
                Icons.Filled.Check,
                contentDescription = "已更新",
                modifier = Modifier.size(20.dp),
                tint = accent,
            )
            mark == RefreshMark.Failure -> Icon(
                Icons.Filled.Close,
                contentDescription = "刷新失败",
                modifier = Modifier.size(20.dp),
                tint = accent,
            )
            else -> Icon(
                Icons.Filled.Refresh,
                contentDescription = "刷新数据",
                modifier = Modifier.size(19.dp),
                tint = accent,
            )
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
            Text(
                message ?: "未知错误",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Dim.xl))
            ActionButton(text = "重试", tone = ButtonTone.Solid, onClick = onRetry)
        }
    }
}

@Composable
private fun LoginGate(
    busy: Boolean,
    message: String?,
    onLogin: () -> Unit,
    onScan: () -> Unit,
) {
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
            Spacer(Modifier.height(Dim.xs))
            Text(
                "洛阳理工学院 · 教务",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(Dim.gap))
            Text(
                "登录一次即可查看课表、考试与成绩。会打开内置登录页，账号密码只在教务站内提交，登录态只保存在这台设备上。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Dim.xl))
            ActionButton(
                text = "登录教务系统",
                tone = ButtonTone.Solid,
                onClick = onLogin,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Dim.md))
            ActionButton(
                text = if (busy) "识别中…" else "扫码登录",
                enabled = !busy,
                onClick = onScan,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Dim.md))
            Text(
                if (message != null) message else "另一台设备已登录？扫描它的同步码可直接登录",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Dim.gap))
            Text(
                "只读查询，不改动任何教务数据",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
