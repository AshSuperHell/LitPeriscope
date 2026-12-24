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
            container.eduAuth.reset()
            container.sso.reload()
        }
        onLoginFinished()
    }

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
            null
        }
        if (cookie != null) {
            //换 cookie 之后要一起刷，否则电费还是上一个会话的数字。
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
