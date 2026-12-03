package com.luolit.app.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luolit.app.data.Store
import com.luolit.app.feature.grades.GradesScreen
import com.luolit.app.feature.grades.toGradesUiState
import com.luolit.app.core.designsystem.theme.LitTheme
import com.luolit.app.ui.TaskViewModel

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
        val store = Store(applicationContext)

        setContent {
            val vm: TaskViewModel = viewModel(factory = TaskViewModel.factory(store, false))
            val state by vm.state.collectAsState()
            val gradesState = remember(state) { state.toGradesUiState() }

            LitTheme(darkTheme = state.dark, dynamicColor = state.dynamicColor) {
                GradesScreen(
                    state = gradesState,
                    onQueryChange = vm::onGradeQuery,
                    onTermSelected = vm::onGradeTerm,
                    onRefresh = { vm.refresh(withCard = false) },
                    onLogin = vm::requestLogin,
                )
            }
        }
    }
}
