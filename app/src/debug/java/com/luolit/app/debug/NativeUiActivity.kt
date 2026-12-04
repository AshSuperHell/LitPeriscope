package com.luolit.app.debug

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luolit.app.LitApplication
import com.luolit.app.core.designsystem.theme.LitTheme
import com.luolit.app.data.StoreGradesRepository
import com.luolit.app.feature.grades.GradesScreen
import com.luolit.app.feature.grades.GradesViewModel
import com.luolit.app.login.LoginActivity
import com.luolit.app.model.Phase
import com.luolit.app.ui.TaskViewModel
import com.luolit.app.ui.settings.AppearanceViewModel

/**
 * 原生界面迁移期的真机预览入口，只在 debug 包中存在。
 *
 * 不复制数据、不造假状态：直接复用 MainActivity 的 Store 与 TaskViewModel，
 * 因此这里看到的成绩与正式 Web 界面来自同一份数据。
 *
 * 启动：
 *   adb shell am start -n com.luolit.lite/com.luolit.app.debug.NativeUiActivity
 */
class NativeUiActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as LitApplication).container
        val store = container.store

        setContent {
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
            val loginRequest by gradesVm.loginRequest.collectAsState()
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
                    loginLauncher.launch(Intent(this@NativeUiActivity, LoginActivity::class.java))
                }
            }

            LitTheme(darkTheme = appearance.dark, dynamicColor = appearance.dynamicColor) {
                GradesScreen(
                    state = gradesState,
                    onQueryChange = gradesVm::onQueryChange,
                    onTermSelected = gradesVm::onTermSelected,
                    onRefresh = gradesVm::refresh,
                    onLogin = gradesVm::requestLogin,
                    // 这个调试界面只单独渲染一页，没有导航栈可推，设置入口给个空实现
                    onOpenSettings = {},
                )
            }
        }
    }
}
