package com.luolit.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luolit.app.core.designsystem.icon.ProvideLitIcons
import com.luolit.app.core.designsystem.theme.LitTheme
import com.luolit.app.data.AppEvent
import com.luolit.app.data.StoreGradesRepository
import com.luolit.app.feature.grades.GradesViewModel
import com.luolit.app.feature.overview.LitRechargeSheet
import com.luolit.app.feature.overview.OverviewLayout
import com.luolit.app.login.CardLoginActivity
import com.luolit.app.login.CardPayWebActivity
import com.luolit.app.login.CheckinWebActivity
import com.luolit.app.login.LoginActivity
import com.luolit.app.model.RechargeTarget
import com.luolit.app.model.RechargeUiState
import com.luolit.app.model.Phase
import com.luolit.app.ui.TaskViewModel
import com.luolit.app.ui.bath.BathViewModel
import com.luolit.app.ui.checkin.CheckinViewModel
import com.luolit.app.ui.exams.ExamViewModel
import com.luolit.app.ui.native.NativeApp
import com.luolit.app.ui.overview.OverviewViewModel
import com.luolit.app.ui.schedule.ScheduleViewModel
import com.luolit.app.ui.settings.AppearanceViewModel
import com.luolit.app.ui.settings.SettingsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.icons.MochiIonicons

/**
 * 应用主入口：当前只承载新的原生 Mochi 界面。
 *
 * 学校登录页仍使用 WebView，但主界面不再依赖 WebShell、Vue 或 assets/www。
 */
class MainActivity : ComponentActivity() {

    private var pendingRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as LitApplication).container
        // 先把窗口铺满（内容画到状态栏下面），图标明暗随后由 applySystemBarIcons 单独管。
        enableEdgeToEdge()
        applySystemBarIcons(container.appearance.ui.value.dark)
        pendingRoute = intent?.getStringExtra(EXTRA_ROUTE)
        val store = container.store
        com.luolit.app.widget.ScheduleWidgets.refresh(applicationContext)
        IconPreloadScope.launch { MochiIonicons.preload(applicationContext) }

        setContent {
            val systemDark = isSystemInDarkTheme()
            val vm: TaskViewModel = viewModel(factory = TaskViewModel.factory(container))
            val state by vm.state.collectAsState()
            // 教务数据一条流：快照与登录阶段（M2 拆分后不再挂在 UiState 上）
            val eduState by container.edu.ui.collectAsState()
            // 外观自己一条流：主题要读它，设置页以后也读它
            val appearanceVm: AppearanceViewModel = viewModel(factory = AppearanceViewModel.factory(container))
            val appearance by appearanceVm.ui.collectAsState()
            val repository = remember(store, vm) {
                StoreGradesRepository(store, onSnapshotChanged = vm::reloadSnapshotFromStore)
            }
            val gradesVm: GradesViewModel = viewModel(factory = GradesViewModel.Factory(repository))
            val gradesState by gradesVm.state.collectAsState()
            val loginRequest by gradesVm.loginRequest.collectAsState()
            // 考试页：教务考次 + 手动记录，由自己的 ViewModel 合成
            val examsVm: ExamViewModel = viewModel(factory = ExamViewModel.factory(container))
            val examsState by examsVm.ui.collectAsState()
            // 课表页：只读教务快照，「看第几周」存在容器里，与概览/小组件共用
            val scheduleVm: ScheduleViewModel = viewModel(factory = ScheduleViewModel.factory(container))
            val scheduleState by scheduleVm.ui.collectAsState()
            // 概览页：六条数据流合成一份状态。卡片排布由 TaskViewModel 持有（设置页改完要立刻生效），
            // 这里把那条流引过去，概览只读不写。
            //
            // **整条链连 `stateIn` 一起放进 `remember`**：只 remember 上游、把 `stateIn` 留在外面
            // 的话，每次重组都会新建一个 `SharingStarted.Eagerly` 的 StateFlow 并起一条
            // collect 协程，旧的又不会停 —— 切几次标签就攒几条。`rememberCoroutineScope()`
            // 也换成 `viewModelScope`：它不随重组换新，流的生命周期跟 ViewModel 对齐。
            val overviewLayout: StateFlow<OverviewLayout> = remember(vm) {
                vm.state.map { it.overview }
                    .distinctUntilChanged()
                    .stateIn(
                        scope = vm.viewModelScope,
                        started = SharingStarted.Eagerly,
                        initialValue = vm.state.value.overview,
                    )
            }
            val overviewVm: OverviewViewModel =
                viewModel(factory = OverviewViewModel.factory(container, overviewLayout))
            val overviewState by overviewVm.ui.collectAsState()
            // 充值弹层要读两边的「正在下单 / 错误 / 可充房间」，所以卡与电费的状态
            // 在这一层也收一份。它们本来就在 `container` 上，只是之前只有 ViewModel 在用。
            val cardState by container.card.ui.collectAsState()
            val powerState by container.power.ui.collectAsState()
            // 非空 = 弹层开着，值是充哪一边
            var rechargeTarget by remember { mutableStateOf<RechargeTarget?>(null) }
            // 设置页：六条流合成一份状态。退出登录那两个动作还在外壳 TaskViewModel 里
            // （要同时清所有块），这里注进去 —— 等 M8 拆外壳时再搬进 ViewModel。
            val settingsVm: SettingsViewModel = viewModel(
                factory = SettingsViewModel.factory(
                    container = container,
                    // 概览排布：读这条流、写这三个动作都归外壳 TaskViewModel。
                    // 设置页只画，改完概览页立刻重组 —— 中间不再留第二份缓存。
                    overviewLayout = overviewLayout,
                    overviewWriter = vm,
                    // 登录请求必须和成绩页走**同一个**计数器。
                    //
                    // 外壳 `TaskViewModel` 曾经也有一份 `loginRequest`，但 M2 把成绩页
                    // 拆出独立 ViewModel 后，界面只监听 `gradesVm` 那一个，外壳那份成了
                    // 没人读的死字段。设置页的「重新登录」当时注的正是外壳那个 ——
                    // 于是从成绩页点能弹登录页，从设置页点毫无反应，两边都不报错。
                    // 现在外壳那份已删除，登录只有 `GradesViewModel.loginRequest` 一个来源。
                    onRequestLogin = gradesVm::requestLogin,
                    // 统一身份走另一条路：`CardLoginActivity` 是个带验证码的 WebView，
                    // 只能拉起 Activity 让用户自己登。这里只把「要绑卡」的意图加个计数，
                    // 真正的 launch 在下面那个 LaunchedEffect 里（Activity 的启动
                    // 必须在 composition 里拿 launcher，不能塞进 ViewModel）。
                    onBindCard = container.card::requestBind,
                    onLogout = vm::logout,
                    onFullLogout = vm::fullLogout,
                ),
            )
            val settingsState by settingsVm.ui.collectAsState()
            // 澡堂与查寝：都是推入页，各自一条状态流 + 一组意图
            val bathVm: BathViewModel = viewModel(factory = BathViewModel.factory(container))
            val bathState by bathVm.ui.collectAsState()
            val checkinVm: CheckinViewModel = viewModel(factory = CheckinViewModel.factory(container))
            val checkinState by checkinVm.ui.collectAsState()
            val loginLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult(),
            ) { result ->
                val cookie = if (result.resultCode == RESULT_OK) {
                    result.data?.getStringExtra(LoginActivity.RESULT_COOKIE)
                } else {
                    null
                }
                vm.onLoginResult(cookie)
            }
            // 「绑定校园卡」的意图计数器，与上面那条登录请求是**两套独立流程**：
            // 教务是账号密码（`LoginActivity`），统一身份是带验证码的 SSO（`CardLoginActivity`）。
            // 合成一个按钮会让用户以为登一次两个都有 —— 但余额卡刷不刷新只取决于这一次绑定。
            //
            // 用 remember 包一层：每次重组都新建 Flow 会让 collectAsState 反复重订阅。
            val cardBindRequestFlow = remember(container) {
                container.card.ui.map { it.bindRequest }.distinctUntilChanged()
            }
            val cardBindRequest by cardBindRequestFlow.collectAsState(0L)
            val cardLoginLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult(),
            ) { result ->
                val cookie = if (result.resultCode == RESULT_OK) {
                    result.data?.getStringExtra(CardLoginActivity.RESULT_COOKIE)
                } else {
                    // 用户中途退出：不清旧会话。一次没登成不等于原来那份失效了 ——
                    // 清了会让余额卡从「旧数字」变成「一片空白」，比不登更糟。
                    null
                }
                if (cookie != null) {
                    // 走 CampusCoordinator 而不是 CardController：卡和电费同源，
                    // 换 cookie 之后要一起刷，否则电费还是上一个会话的数字。
                    container.campus.onCookie(cookie)
                }
            }

            LaunchedEffect(eduState.snapshot, eduState.phase, eduState.readOnly) {
                repository.reloadFromStore(isLoading = eduState.phase == Phase.Loading)
            }
            LaunchedEffect(loginRequest) {
                if (loginRequest > 0L) {
                    gradesVm.consumeLoginRequest()
                    loginLauncher.launch(Intent(this@MainActivity, LoginActivity::class.java))
                }
            }
            LaunchedEffect(cardBindRequest) {
                if (cardBindRequest > 0L) {
                    container.card.consumeBindRequest()
                    cardLoginLauncher.launch(Intent(this@MainActivity, CardLoginActivity::class.java))
                }
            }
            LaunchedEffect(systemDark) { appearanceVm.onSystemDark(systemDark) }
            LaunchedEffect(pendingRoute) {
                val target = pendingRoute ?: return@LaunchedEffect
                vm.setRouteHint(target)
                pendingRoute = null
            }

            // 一次性事件的总出口。
            //
            // `AppEvents` 从 M2 就存在，但**一直没有任何订阅方** —— 十几个
            // `events.toast(...)`（预约成功、签到成功、探针结果）全部被静默丢掉，
            // `OpenWeb` 更是让「打开官方查寝页」点了毫无反应。事件通道只写不读，
            // 表现出来的就是「点了没反应也不报错」，正是这个项目已经踩过两次的坑。
            val toastState = rememberMochiToastState()
            val checkinWebLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult(),
            ) { result ->
                // 网页登录回来：可能拿到了新会话，让它重新读一次状态
                checkinVm.onWebResult(result.resultCode == RESULT_OK)
            }
            // 支付页。校园卡与电费**共用这一个 launcher**：它们都是「打开后端给的
            // 支付地址 → 用户付完 → 回来拉一次余额」，差别只在标题与回来时刷哪边。
            //
            // 回来时两边都刷：一次充值只会成功一边，但多刷一次便宜的 GET 远比
            // 「充完电费，电费卡还是旧数字」要好。`onPayReturned()` 自己会先等
            // 当前刷新跑完再拉，所以不会和并发冲突。
            val payLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult(),
            ) {
                container.card.onPayReturned()
                container.power.onPayReturned()
            }
            LaunchedEffect(container) {
                container.events.flow.collect { event ->
                    when (event) {
                        is AppEvent.Toast -> toastState.show(event.text)
                        is AppEvent.OpenWeb -> when (event.tag) {
                            // 查寝官方页：有专门的 Activity —— 它会共享 CookieManager、
                            // 自动放行定位权限，并在落地后把新会话写回磁盘。
                            // 换成通用浏览器就没有这些效果，签到仍会失败。
                            "checkin" -> checkinWebLauncher.launch(
                                Intent(this@MainActivity, CheckinWebActivity::class.java),
                            )

                            else -> Unit
                        }
                        // 支付页走自己的 Activity：它要处理「跳农行 App 再回来」、
                        // 只对特定域名注入 JS 桥，还要在 `onPause` 之后正确收尾。
                        // 换成通用 WebView 就拿不到支付结果，充值会卡在首页。
                        is AppEvent.OpenPay -> payLauncher.launch(
                            Intent(this@MainActivity, CardPayWebActivity::class.java)
                                .putExtra(
                                    CardPayWebActivity.EXTRA_PAY_URL,
                                    event.url,
                                )
                                .putExtra(
                                    CardPayWebActivity.EXTRA_TITLE,
                                    if (event.tag == "power") "寝室电费充值" else "校园卡充值 · 农行掌银",
                                ),
                        )
                    }
                }
            }

            LitTheme(
                darkTheme = appearance.dark,
                dynamicColor = appearance.dynamicColor,
                glass = appearance.glass,
            ) {
                // 主题切换（含「跟随系统」时系统变深）后状态栏图标要跟着翻
                SideEffect { applySystemBarIcons(appearance.dark) }
                ProvideLitIcons {
                    // Box 是为了叠那颗 Toast：MochiToastHost 自己铺满（fillMaxSize）
                    // 且只有胶囊本身接触摸，所以叠在上面不会挡住页面
                    Box {
                        NativeApp(
                            state = state,
                            overviewState = overviewState,
                            gradesState = gradesState,
                            examsState = examsState,
                            scheduleState = scheduleState,
                            settingsState = settingsState,
                            settingsActions = settingsVm.actions,
                            bathState = bathState,
                            bathActions = bathVm.actions,
                            checkinState = checkinState,
                            checkinActions = checkinVm.actions,
                            onOverviewRefresh = overviewVm::refresh,
                            onOverviewJumpToWeek = { index ->
                                // 概览的学期进度点某一周：先把课表切到那一周，再翻到课表页。
                                // 两步的顺序不能换 —— 先切页的话，课表会先闪一帧旧周次
                                scheduleVm.selectWeek(index)
                                vm.setRouteHint("schedule")
                            },
                            onOverviewOpenTarget = { target -> vm.setRouteHint(target.route) },
                            // 设置现在是推入页，不再是标签：走 routeHint 让 NativeApp
                            // 自己决定怎么打开，与通知、小组件进来的路径是同一条。
                            onOverviewOpenSettings = { vm.setRouteHint("settings") },
                            // 充值：卡与电费共用同一个弹层，只在这里决定是哪一个。
                            // 房间列表来自电费状态（一个账号可能有好几个房间），
                            // 校园卡没有这一步。
                            onOverviewOpenRecharge = { target -> rechargeTarget = target },
                            onConsumeRouteHint = vm::consumeRouteHint,
                            onGradeQuery = gradesVm::onQueryChange,
                            onGradeTerm = gradesVm::onTermSelected,
                            onGradeRefresh = gradesVm::refresh,
                            onGradeLogin = gradesVm::requestLogin,
                            onExamTerm = examsVm::selectTerm,
                            onExamRefresh = examsVm::refresh,
                            onExamSave = examsVm::save,
                            onExamDelete = examsVm::delete,
                            onScheduleWeek = scheduleVm::selectWeek,
                            onScheduleBackToThisWeek = scheduleVm::backToThisWeek,
                            onScheduleRefresh = scheduleVm::refresh,
                        )
                        MochiToastHost(state = toastState)

                        // 充值弹层。`key(target)` 让它换目标时重建，
                        // 不会把上一次充值的金额与错误带过去。
                        rechargeTarget?.let { target ->
                            val rechargeState = when (target) {
                                RechargeTarget.Card -> RechargeUiState(
                                    target = target,
                                    busy = cardState.recharging,
                                    error = cardState.rechargeError,
                                )

                                RechargeTarget.Power -> {
                                    val rooms = powerState.devices
                                        .filter { it.roomId.isNotBlank() }
                                        .map { device ->
                                            RechargeUiState.Room(
                                                id = device.roomId,
                                                label = listOf(device.buildName, device.room)
                                                    .filter { it.isNotBlank() }
                                                    .joinToString(" ")
                                                    .ifBlank { device.roomId },
                                            )
                                        }
                                    RechargeUiState(
                                        target = target,
                                        busy = powerState.recharging,
                                        error = powerState.rechargeError,
                                        rooms = rooms,
                                        // 只读一个房间时自动选中：让用户为一个
                                        // 只有一种选择的选项再点一次是白费一步
                                        selectedRoomId = rooms.singleOrNull()?.id.orEmpty(),
                                    )
                                }
                            }
                            var powerRoom by remember(target) { mutableStateOf("") }
                            val effective = if (target == RechargeTarget.Power) {
                                rechargeState.copy(
                                    selectedRoomId = powerRoom.ifBlank { rechargeState.selectedRoomId },
                                )
                            } else {
                                rechargeState
                            }
                            key(target) {
                                LitRechargeSheet(
                                    state = effective,
                                    onDismiss = { rechargeTarget = null },
                                    onSelectRoom = { powerRoom = it },
                                    onSubmit = { amount ->
                                        when (target) {
                                            RechargeTarget.Card -> container.card.recharge(amount.toIntOrNull() ?: 0)
                                            RechargeTarget.Power -> container.power.recharge(
                                                amountRaw = amount,
                                                roomId = effective.selectedRoomId,
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_ROUTE)?.let { pendingRoute = it }
    }

    override fun onResume() {
        super.onResume()
        runCatching {
            val app = application as LitApplication
            com.luolit.app.notify.KeepAliveScheduler.sync(app, app.container.store)
        }
    }

    companion object {
        const val EXTRA_ROUTE = "extra_route"
    }
}

/**
 * 状态栏 / 导航栏的图标明暗，跟着**应用主题**走。
 *
 * 不能交给无参 `enableEdgeToEdge()`：它按系统深浅决定图标颜色，而应用主题是
 * 独立的 `ThemeMode`。系统深色 + 应用浅色时会得到「浅底白图标」，状态栏几乎看不见；
 * 反过来系统浅色 + 应用深色又是「深底深图标」。所以每次主题变化都自己重设一遍。
 *
 * `isAppearanceLightStatusBars = true` 表示「背景是浅色，图标用深色」。
 */
private fun ComponentActivity.applySystemBarIcons(isDarkTheme: Boolean) {
    WindowCompat.getInsetsController(window, window.decorView).apply {
        isAppearanceLightStatusBars = !isDarkTheme
        isAppearanceLightNavigationBars = !isDarkTheme
    }
}

/**
 * 图标资源（约 600KB 文本）在后台读进来，冷启动时第一次画图标不再卡一下。
 * 进程级、只持有 applicationContext，和界面生命周期无关。
 */
private val IconPreloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
