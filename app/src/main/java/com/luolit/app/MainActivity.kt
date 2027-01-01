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
import com.luolit.app.feature.grades.GradesViewModel
import com.luolit.app.feature.onboarding.OnboardingScreen
import com.luolit.app.model.RechargeTarget
import com.luolit.app.model.Phase
import com.luolit.app.ui.AppEventEffects
import com.luolit.app.ui.LoginLaunchEffects
import com.luolit.app.ui.RechargeSheetHost
import com.luolit.app.ui.TaskViewModel
import com.luolit.app.ui.attendance.AttendanceViewModel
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
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.icons.MochiIonicons

class MainActivity : ComponentActivity() {

    private var pendingRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as LitApplication).container
        enableEdgeToEdge()
        applySystemBarIcons(container.appearance.ui.value.dark)
        pendingRoute = intent?.getStringExtra(EXTRA_ROUTE)
        if (intent?.getBooleanExtra(EXTRA_OPEN_UPDATE_DIALOG, false) == true) {
            container.update.openDownload()
        }
        val store = container.store
        com.luolit.app.widget.ScheduleWidgets.refresh(applicationContext)
        IconPreloadScope.launch { MochiIonicons.preload(applicationContext) }

        setContent {
            val systemDark = isSystemInDarkTheme()
            val vm: TaskViewModel = viewModel(factory = TaskViewModel.factory(container))
            val state by vm.state.collectAsState()
            val eduState by container.edu.ui.collectAsState()
            val appearanceVm: AppearanceViewModel = viewModel(factory = AppearanceViewModel.factory(container))
            val appearance by appearanceVm.ui.collectAsState()
            val repository = remember(store, vm) {
                StoreGradesRepository(store, onSnapshotChanged = vm::reloadSnapshotFromStore)
            }
            val gradesVm: GradesViewModel = viewModel(factory = GradesViewModel.Factory(repository))
            val gradesState by gradesVm.state.collectAsState()
            val examsVm: ExamViewModel = viewModel(factory = ExamViewModel.factory(container))
            val examsState by examsVm.ui.collectAsState()
            val homeworkState by container.homework.ui.collectAsState()
            val scheduleVm: ScheduleViewModel = viewModel(factory = ScheduleViewModel.factory(container))
            val scheduleState by scheduleVm.ui.collectAsState()
            val overviewLayout = vm.overviewLayout
            val overviewVm: OverviewViewModel =
                viewModel(factory = OverviewViewModel.factory(container, overviewLayout))
            val overviewState by overviewVm.ui.collectAsState()
            //充值弹层同时读卡与电费状态。
            val cardState by container.card.ui.collectAsState()
            val powerState by container.power.ui.collectAsState()
            var rechargeTarget by remember { mutableStateOf<RechargeTarget?>(null) }
            val settingsVm: SettingsViewModel = viewModel(
                factory = SettingsViewModel.factory(
                    container = container,
                    overviewLayout = overviewLayout,
                    overviewWriter = vm,
                    pageLayout = vm.pageLayout,
                    pageWriter = vm,
                    //登录请求必须和成绩页走同一个计数器。
                    onRequestLogin = gradesVm::requestLogin,
                    //登录只能拉起 Activity，由用户自己完成。
                    onBindCard = container.card::requestBind,
                    onLogoutEdu = vm::logoutEdu,
                    onLogoutSso = vm::logoutSso,
                    onFullLogout = vm::fullLogout,
                ),
            )
            val settingsState by settingsVm.ui.collectAsState()
            val bathVm: BathViewModel = viewModel(factory = BathViewModel.factory(container))
            val bathState by bathVm.ui.collectAsState()
            val checkinVm: CheckinViewModel = viewModel(factory = CheckinViewModel.factory(container))
            val checkinState by checkinVm.ui.collectAsState()
            val attendanceVm: AttendanceViewModel = viewModel(factory = AttendanceViewModel.factory(container))
            val attendanceState by attendanceVm.ui.collectAsState()
            val chargerVm: ChargerViewModel = viewModel(factory = ChargerViewModel.factory(container))
            val chargerState by chargerVm.ui.collectAsState()
            val chargerDetailState by chargerVm.detail.collectAsState()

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

            val toastState = rememberMochiToastState()
            AppEventEffects(container, checkinVm, attendanceVm, toastState)

            LitTheme(
                darkTheme = appearance.dark,
                dynamicColor = appearance.dynamicColor,
                glass = appearance.glass,
                seedColor = androidx.compose.ui.graphics.Color(appearance.themeSeed),
            ) {
                SideEffect { applySystemBarIcons(appearance.dark) }
                ProvideLitIcons {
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
                                homeworkState = homeworkState,
                                scheduleState = scheduleState,
                                settingsState = settingsState,
                                settingsActions = settingsVm.actions,
                                bathState = bathState,
                                bathActions = bathVm.actions,
                                checkinState = checkinState,
                                checkinActions = checkinVm.actions,
                                attendanceState = attendanceState,
                                attendanceActions = attendanceVm.actions,
                                chargerState = chargerState,
                                chargerDetailState = chargerDetailState,
                                chargerActions = chargerVm.actions,
                                onOverviewRefresh = overviewVm::refresh,
                                onOverviewJumpToWeek = { index ->
                                    //两步的顺序不能换，先切页的话，课表会先闪一帧旧周次
                                    scheduleVm.selectWeek(index)
                                    vm.setRouteHint("schedule")
                                },
                                onOverviewOpenTarget = { target -> vm.setRouteHint(target.route) },
                                onOverviewOpenSettings = { vm.setRouteHint("settings") },
                                onOverviewOpenRecharge = { target -> rechargeTarget = target },
                                onOverviewLoadCardTrades = container.card::fetchTrades,
                                onOverviewLoadCardStatus = container.card::fetchCardStatus,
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
                                onLoadHomework = container.homework::loadIfDue,
                                onIgnoreHomework = container.homework::ignore,
                                onRestoreHomework = container.homework::restore,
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
        if (intent.getBooleanExtra(EXTRA_OPEN_UPDATE_DIALOG, false)) {
            (application as? LitApplication)?.container?.update?.openDownload()
        }
    }

    override fun onResume() {
        super.onResume()
        runCatching {
            val app = application as LitApplication
            com.luolit.app.notify.KeepAliveScheduler.sync(app, app.container.store)
            com.luolit.app.notify.BathAutoCancelScheduler.sync(app, app.container.store)
            app.container.bath.reload()
            app.container.notify.refreshHealth()
            app.container.update.checkAutoIfDue(BuildConfig.VERSION_NAME)
        }
    }

    companion object {
        const val EXTRA_ROUTE = "extra_route"
        const val EXTRA_OPEN_UPDATE_DIALOG = "extra_open_update_dialog"
    }
}

//不能交给无参 enableEdgeToEdge()：它按系统深浅决定图标颜色，而应用主题是独立的 ThemeMode。
private fun ComponentActivity.applySystemBarIcons(isDarkTheme: Boolean) {
    WindowCompat.getInsetsController(window, window.decorView).apply {
        isAppearanceLightStatusBars = !isDarkTheme
        isAppearanceLightNavigationBars = !isDarkTheme
    }
}

private val IconPreloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
