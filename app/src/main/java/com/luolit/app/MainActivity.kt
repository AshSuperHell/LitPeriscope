package com.luolit.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luolit.app.core.designsystem.theme.LitTheme
import com.luolit.app.data.Store
import com.luolit.app.ui.TaskViewModel
import com.luolit.app.ui.native.NativeApp

/**
 * 应用主入口：当前只承载新的原生 M3E 界面。
 *
 * 学校登录页仍使用 WebView，但主界面不再依赖 WebShell、Vue 或 assets/www。
 */
class MainActivity : ComponentActivity() {

    private var pendingRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingRoute = intent?.getStringExtra(EXTRA_ROUTE)
        val store = Store(applicationContext)
        com.luolit.app.widget.ScheduleWidget.refresh(applicationContext)

        setContent {
            val systemDark = isSystemInDarkTheme()
            val vm: TaskViewModel = viewModel(factory = TaskViewModel.factory(store, systemDark))
            val state by vm.state.collectAsState()

            LaunchedEffect(systemDark) { vm.onSystemDark(systemDark) }
            LaunchedEffect(pendingRoute) {
                val target = pendingRoute ?: return@LaunchedEffect
                vm.setRouteHint(target)
                pendingRoute = null
            }

            LitTheme(
                darkTheme = state.dark,
                dynamicColor = state.dynamicColor,
            ) {
                NativeApp(
                    state = state,
                    onGradeQuery = vm::onGradeQuery,
                    onGradeTerm = vm::onGradeTerm,
                    onRefresh = { vm.refresh(withCard = false) },
                    onLogin = vm::requestLogin,
                )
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
            val appContext = applicationContext
            com.luolit.app.notify.KeepAliveScheduler.sync(appContext, Store(appContext))
        }
    }

    companion object {
        const val EXTRA_ROUTE = "extra_route"
    }
}
