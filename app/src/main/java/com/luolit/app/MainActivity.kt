package com.luolit.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import com.luolit.app.feature.tasks.TaskScheduleScreen
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luolit.app.core.designsystem.icon.ProvideLitIcons
import com.luolit.app.core.designsystem.theme.LitTheme
import com.luolit.app.data.StoreGradesRepository
import com.luolit.app.data.campus.readCalendarTasks
import com.luolit.app.feature.grades.GradesViewModel
import com.luolit.app.feature.onboarding.OnboardingScreen
import com.luolit.app.model.RechargeTarget
import com.luolit.app.model.Phase
import com.luolit.app.ui.AppEventEffects
import com.luolit.app.ui.LoginLaunchEffects
import com.luolit.app.ui.RechargeSheetHost
import com.luolit.app.ui.TaskViewModel
import com.luolit.app.ui.bath.BathViewModel
import com.luolit.app.ui.charger.ChargerViewModel
import com.luolit.app.ui.checkin.CheckinViewModel
import com.luolit.app.ui.exams.ExamViewModel
import com.luolit.app.ui.native.NativeApp
import com.luolit.app.ui.onboarding.OnboardingViewModel
import com.luolit.app.ui.overview.OverviewViewModel
import com.luolit.app.ui.schedule.ScheduleViewModel
import com.luolit.app.ui.settings.AppearanceViewModel
import com.luolit.app.ui.settings.SettingsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.icons.MochiIonicons

/**
 * 应用主入口：当前只承载新的原生 Mochi 界面。
 *
 * 学校登录页仍使用 WebView，但主界面不再依赖 WebShell、Vue 或 assets/www。
 *
 * 启动登录 / 绑卡、一次性事件与充值弹层各自拆到 `ui/` 下的 composable，
 * 这里只做页面编排与状态转发 —— 以前 4 个 launcher、16 条状态流全挤在
 * `onCreate` 里，加一个页面就要改这一处，改错没有测试能拦。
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
            // 考试页：教务考次 + 手动记录，由自己的 ViewModel 合成
            val examsVm: ExamViewModel = viewModel(factory = ExamViewModel.factory(container))
            val examsState by examsVm.ui.collectAsState()
            // 课表页：只读教务快照，「看第几周」存在容器里，与概览/小组件共用
            val scheduleVm: ScheduleViewModel = viewModel(factory = ScheduleViewModel.factory(container))
            val scheduleState by scheduleVm.ui.collectAsState()
            // 概览页：六条数据流合成一份状态。卡片排布由 TaskViewModel 持有唯一 StateFlow，
            // 设置页改完后概览页立刻收到新排布。
            val overviewLayout = vm.overviewLayout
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
            // （要同时清所有块），这里以回调注进去。
            val settingsVm: SettingsViewModel = viewModel(
                factory = SettingsViewModel.factory(
                    container = container,
                    // 概览排布：读这条流、写这三个动作都归外壳 TaskViewModel。
                    // 设置页只画，改完概览页立刻重组 —— 中间不再留第二份缓存。
                    overviewLayout = overviewLayout,
                    overviewWriter = vm,
                    // 页面设置：读这条流、写那两个动作同样归外壳。
                    pageLayout = vm.pageLayout,
                    pageWriter = vm,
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
                    // 真正的 launch 在 `LoginLaunchEffects` 里（Activity 的启动
                    // 必须在 composition 里拿 launcher，不能塞进 ViewModel）。
                    onBindCard = container.card::requestBind,
                    onLogoutEdu = vm::logoutEdu,
                    onLogoutSso = vm::logoutSso,
                    onFullLogout = vm::fullLogout,
                ),
            )
            val settingsState by settingsVm.ui.collectAsState()
            // 澡堂与查寝：都是推入页，各自一条状态流 + 一组意图
            val bathVm: BathViewModel = viewModel(factory = BathViewModel.factory(container))
            val bathState by bathVm.ui.collectAsState()
            val checkinVm: CheckinViewModel = viewModel(factory = CheckinViewModel.factory(container))
            val checkinState by checkinVm.ui.collectAsState()
            // 充电桩：列表与详情共用同一个 ViewModel
            val chargerVm: ChargerViewModel = viewModel(factory = ChargerViewModel.factory(container))
            val chargerState by chargerVm.ui.collectAsState()
            val chargerDetailState by chargerVm.detail.collectAsState()

            // 首次使用引导：由独立本机进度控制，老用户升级自动跳过，退出登录不重弹
            val onboardingVm: OnboardingViewModel = viewModel(
                factory = OnboardingViewModel.factory(
                    container = container,
                    onRequestLogin = gradesVm::requestLogin,
                    onBindCard = container.card::requestBind,
                ),
            )
            val onboardingState by onboardingVm.ui.collectAsState()
            var loginReturnTick by remember { mutableLongStateOf(0L) }

            LaunchedEffect(eduState.snapshot, eduState.phase, eduState.readOnly) {
                repository.reloadFromStore(isLoading = eduState.phase == Phase.Loading)
            }
            LoginLaunchEffects(container, vm, gradesVm, onLoginFinished = { loginReturnTick++ })
            LaunchedEffect(systemDark) { appearanceVm.onSystemDark(systemDark) }
            LaunchedEffect(pendingRoute, onboardingState.completed) {
                if (!onboardingState.completed) return@LaunchedEffect
                val target = pendingRoute ?: return@LaunchedEffect
                vm.setRouteHint(target)
                pendingRoute = null
            }

            // 一次性事件的总出口：Toast 与需要结果页的 Activity（查寝 / 支付）。
            val toastState = rememberMochiToastState()
            AppEventEffects(container, checkinVm, toastState)

            LitTheme(
                darkTheme = appearance.dark,
                dynamicColor = appearance.dynamicColor,
                glass = appearance.glass,
                seedColor = androidx.compose.ui.graphics.Color(appearance.themeSeed),
            ) {
                // 主题切换（含「跟随系统」时系统变深）后状态栏图标要跟着翻
                SideEffect { applySystemBarIcons(appearance.dark) }
                ProvideLitIcons {
                    // Box 是为了叠那颗 Toast：MochiToastHost 自己铺满（fillMaxSize）
                    // 且只有胶囊本身接触摸，所以叠在上面不会挡住页面
                    Box {
                        if (!onboardingState.completed) {
                            OnboardingScreen(
                                state = onboardingState,
                                actions = onboardingVm.actions,
                                loginReturnTick = loginReturnTick,
                            )
                        } else {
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
                                chargerState = chargerState,
                                chargerDetailState = chargerDetailState,
                                chargerActions = chargerVm.actions,
                                taskSchedule = {
                                    val controller = container.tasks
                                    val tasks by controller.tasks.collectAsState()
                                    val mode by controller.viewMode.collectAsState()
                                    TaskScheduleScreen(
                                        tasks = tasks,
                                        viewMode = mode,
                                        onSwitchMode = controller::setViewMode,
                                        onSave = controller::save,
                                        onReadCalendar = { days ->
                                            withContext(Dispatchers.IO) { readCalendarTasks(contentResolver, days) }
                                        },
                                        onImportCalendar = { drafts ->
                                            withContext(Dispatchers.IO) { controller.importCalendarTasks(drafts) }
                                        },
                                        onComplete = controller::complete,
                                        onDelete = controller::delete,
                                        onMoveOccurrence = controller::moveOccurrence,
                                        onSetOccurrenceTime = controller::setOccurrenceTime,
                                        onResetOccurrenceTime = controller::clearDayTime,
                                        onRemoveOccurrence = controller::removeOccurrence,
                                    )
                                },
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
                                onOverviewOpenRecharge = { target -> rechargeTarget = target },
                                onOverviewLoadCardTrades = container.card::fetchTrades,
                                onOverviewLoadCardStatus = container.card::fetchCardStatus,
                                onOverviewReportLossCard = container.card::reportLoss,
                                onOverviewCancelLossCard = container.card::cancelLoss,
                                onConsumeRouteHint = vm::consumeRouteHint,
                                onShowPage = { page -> vm.setPageVisible(page, true) },
                                onGradeQuery = gradesVm::onQueryChange,
                                onGradeTerm = gradesVm::onTermSelected,
                                onGradeRefresh = gradesVm::refresh,
                                onGradeLogin = gradesVm::requestLogin,
                                onExamTerm = examsVm::selectTerm,
                                onExamRefresh = examsVm::refresh,
                                onExamSave = examsVm::save,
                                onExamDelete = examsVm::delete,
                                onScheduleWeek = scheduleVm::selectWeek,
                                onScheduleViewMode = scheduleVm::selectViewMode,
                                onScheduleBackToThisWeek = scheduleVm::backToThisWeek,
                                onScheduleRefresh = scheduleVm::refresh,
                            )
                        }
                        MochiToastHost(state = toastState)

                        if (onboardingState.completed) {
                            rechargeTarget?.let { target ->
                                RechargeSheetHost(
                                    container = container,
                                    target = target,
                                    cardState = cardState,
                                    powerState = powerState,
                                    onDismiss = { rechargeTarget = null },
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
            app.container.notify.refreshHealth()
            app.container.update.checkAutoIfDue(BuildConfig.VERSION_NAME)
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
