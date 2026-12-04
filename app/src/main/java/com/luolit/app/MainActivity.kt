package com.luolit.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luolit.app.core.designsystem.icon.ProvideLitIcons
import com.luolit.app.core.designsystem.theme.LitTheme
import com.luolit.app.data.StoreGradesRepository
import com.luolit.app.feature.grades.GradesViewModel
import com.luolit.app.login.LoginActivity
import com.luolit.app.model.Phase
import com.luolit.app.ui.TaskViewModel
import com.luolit.app.ui.exams.ExamViewModel
import com.luolit.app.ui.native.NativeApp
import com.luolit.app.ui.settings.AppearanceViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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
        enableEdgeToEdge()
        pendingRoute = intent?.getStringExtra(EXTRA_ROUTE)
        val container = (application as LitApplication).container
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

            LaunchedEffect(eduState.snapshot, eduState.phase, eduState.readOnly) {
                repository.reloadFromStore(isLoading = eduState.phase == Phase.Loading)
            }
            LaunchedEffect(loginRequest) {
                if (loginRequest > 0L) {
                    gradesVm.consumeLoginRequest()
                    loginLauncher.launch(Intent(this@MainActivity, LoginActivity::class.java))
                }
            }
            LaunchedEffect(systemDark) { appearanceVm.onSystemDark(systemDark) }
            LaunchedEffect(pendingRoute) {
                val target = pendingRoute ?: return@LaunchedEffect
                vm.setRouteHint(target)
                pendingRoute = null
            }

            LitTheme(
                darkTheme = appearance.dark,
                dynamicColor = appearance.dynamicColor,
            ) {
                ProvideLitIcons {
                    NativeApp(
                        state = state,
                        gradesState = gradesState,
                        examsState = examsState,
                        onGradeQuery = gradesVm::onQueryChange,
                        onGradeTerm = gradesVm::onTermSelected,
                        onGradeRefresh = gradesVm::refresh,
                        onGradeLogin = gradesVm::requestLogin,
                        onExamTerm = examsVm::selectTerm,
                        onExamRefresh = examsVm::refresh,
                        onExamSave = examsVm::save,
                        onExamDelete = examsVm::delete,
                    )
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
 * 图标资源（约 600KB 文本）在后台读进来，冷启动时第一次画图标不再卡一下。
 * 进程级、只持有 applicationContext，和界面生命周期无关。
 */
private val IconPreloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
