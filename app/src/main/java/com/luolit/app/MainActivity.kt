package com.luolit.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.luolit.app.data.Store
import com.luolit.app.ui.LitKbApp
import com.luolit.app.ui.TaskViewModel
import com.luolit.app.ui.theme.LitKbTheme
import com.luolit.app.ui.web.WebShell

/**
 * 界面这一层换成了 Web（Vue 3 + Vite，产物打进 assets）。
 *
 * 原来的 Compose 页面没有删：[USE_WEB_UI] 置 false 就回到旧界面。
 * 留着不是为了"以后可能用"，是为了**对照**：拟态的参数两边必须一致，
 * 改完 CSS 之后要能用同一份数据在两边各截一张图比影子，否则只能凭记忆调。
 */
private const val USE_WEB_UI = true

class MainActivity : ComponentActivity() {

    private var pendingRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hideSystemBars()
        pendingRoute = intent?.getStringExtra(EXTRA_ROUTE)
        val store = Store(applicationContext)
        com.luolit.app.widget.ScheduleWidget.refresh(applicationContext)

        setContent {
            // 「跟随系统」时由这里把系统的深浅交给 ViewModel；uiMode 变了 Activity 不重建，
            // 但 Compose 会重新读取配置，LaunchedEffect 的 key 一变就同步过去。
            val systemDark = isSystemInDarkTheme()
            val vm: TaskViewModel = viewModel(factory = TaskViewModel.factory(store, systemDark))
            val state by vm.state.collectAsState()
            LaunchedEffect(systemDark) { vm.onSystemDark(systemDark) }
            LaunchedEffect(pendingRoute) {
                val target = pendingRoute ?: return@LaunchedEffect
                vm.setRouteHint(target)
                pendingRoute = null
            }

            if (USE_WEB_UI) {
                LitKbTheme(dark = state.dark, fontScale = state.fontScale) {
                    WebShell(
                        state = state,
                        vm = vm,
                        store = store,
                        version = BuildConfig.VERSION_NAME,
                    )
                }
            } else {
                LitKbApp(state = state, vm = vm)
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

    /**
     * 从登录页、弹窗、锁屏回来会重新拿到焦点，系统顺手把两条栏放回来 —— 再收一次。
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /**
     * 全屏：状态栏和导航栏都收起来，内容直接铺到屏幕四边。
     *
     * 用 sticky immersive（BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE）而不是一刀切地禁掉：
     * 从边缘上滑还能临时把栏拉出来看时间、切任务，松手自己缩回去 —— 真禁了反而不方便。
     *
     * 内容要盖住刘海那一块，否则上下会留一条黑边：WebShell 里的 safeDrawing padding
     * 在栏隐藏时自然变成 0，Web 自己按 100% 高度排，不用另算。
     */
    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    companion object {
        const val EXTRA_ROUTE = "extra_route"
    }
}
