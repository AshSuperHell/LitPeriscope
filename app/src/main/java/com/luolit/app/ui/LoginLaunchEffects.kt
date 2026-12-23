package com.luolit.app.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.luolit.app.data.AppContainer
import com.luolit.app.feature.grades.GradesViewModel
import com.luolit.app.login.CardLoginActivity
import com.luolit.app.login.LoginActivity
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 两条登录流程的启动副作用，从 `MainActivity` 里拆出来。
 *
 * 教务与统一身份是**两套独立流程**：前者是账号密码（[LoginActivity]），
 * 后者是带验证码的 SSO（[CardLoginActivity]）。合成一个按钮会让用户以为
 * 登一次两个都有 —— 但余额卡刷不刷新只取决于统一身份这一次绑定。
 *
 * 这个 composable 不画任何东西，只负责 launcher 与意图计数器的消费。
 */
@Composable
internal fun LoginLaunchEffects(
    container: AppContainer,
    vm: TaskViewModel,
    gradesVm: GradesViewModel,
    onLoginFinished: () -> Unit = {},
) {
    val context = LocalContext.current

    val loginRequest by gradesVm.loginRequest.collectAsState()
    val loginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val cookie = if (result.resultCode == android.app.Activity.RESULT_OK) {
            result.data?.getStringExtra(LoginActivity.RESULT_COOKIE)
        } else {
            null
        }
        vm.onLoginResult(cookie)
        if (cookie != null) {
            // 先让 onLoginResult 写完 eduEverLoggedIn 与 cookie，再刷新内存状态。
            container.eduAuth.reset()
            container.sso.reload()
        }
        onLoginFinished()
    }

    // 「绑定校园卡」的意图计数器，与上面那条登录请求是两套独立流程。
    // 用 remember 包一层：每次重组都新建 Flow 会让 collectAsState 反复重订阅。
    val cardBindRequestFlow = remember(container) {
        container.card.ui.map { it.bindRequest }.distinctUntilChanged()
    }
    val cardBindRequest by cardBindRequestFlow.collectAsState(0L)
    val cardLoginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val cookie = if (result.resultCode == android.app.Activity.RESULT_OK) {
            result.data?.getStringExtra(CardLoginActivity.RESULT_COOKIE)
        } else {
            // 用户中途退出：不清旧会话。一次没登成不等于原来那份失效了 ——
            // 清了会让余额卡从「旧数字」变成「一片空白」，比不登更糟。
            null
        }
        if (cookie != null) {
            // 走 CampusCoordinator 而不是 CardController：卡和电费同源，
            // 换 cookie 之后要一起刷，否则电费还是上一个会话的数字。
            container.sso.reload()
            container.campus.onCookie(cookie)
        }
        onLoginFinished()
    }

    LaunchedEffect(loginRequest) {
        if (loginRequest > 0L) {
            gradesVm.consumeLoginRequest()
            loginLauncher.launch(Intent(context, LoginActivity::class.java))
        }
    }
    LaunchedEffect(cardBindRequest) {
        if (cardBindRequest > 0L) {
            container.card.consumeBindRequest()
            cardLoginLauncher.launch(Intent(context, CardLoginActivity::class.java))
        }
    }
}
