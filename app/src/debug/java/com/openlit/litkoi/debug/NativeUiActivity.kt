package com.openlit.litkoi.debug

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
import com.openlit.litkoi.LitApplication
import com.openlit.litkoi.core.designsystem.theme.LitTheme
import com.openlit.litkoi.data.StoreGradesRepository
import com.openlit.litkoi.feature.grades.GradesScreen
import com.openlit.litkoi.feature.grades.GradesViewModel
import com.openlit.litkoi.login.CasLoginActivity
import com.openlit.litkoi.model.Phase
import com.openlit.litkoi.ui.TaskViewModel
import com.openlit.litkoi.ui.settings.AppearanceViewModel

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
                if (result.resultCode == RESULT_OK) {
                    vm.onUnifiedLoginResult()
                } else {
                    vm.onLoginResult(null)
                }
            }

            LaunchedEffect(eduState.snapshot, eduState.phase, eduState.readOnly) {
                repository.reloadFromStore(isLoading = eduState.phase == Phase.Loading)
            }
            LaunchedEffect(loginRequest) {
                if (loginRequest > 0L) {
                    gradesVm.consumeLoginRequest()
                    loginLauncher.launch(Intent(this@NativeUiActivity, CasLoginActivity::class.java))
                }
            }

            LitTheme(darkTheme = appearance.dark, dynamicColor = appearance.dynamicColor) {
                GradesScreen(
                    state = gradesState,
                    onQueryChange = gradesVm::onQueryChange,
                    onTermSelected = gradesVm::onTermSelected,
                    onRefresh = gradesVm::refresh,
                    onLogin = gradesVm::requestLogin,
                    onOpenSettings = {},
                )
            }
        }
    }
}
