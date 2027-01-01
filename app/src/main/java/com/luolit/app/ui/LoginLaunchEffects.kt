package com.luolit.app.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.luolit.app.data.AppContainer
import com.luolit.app.feature.grades.GradesViewModel
import com.luolit.app.login.CasLoginActivity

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
        if (result.resultCode == Activity.RESULT_OK) {
            vm.onUnifiedLoginResult()
            container.eduAuth.reset()
            container.sso.reload()
        } else {
            vm.onLoginResult(null)
        }
        onLoginFinished()
    }

    LaunchedEffect(loginRequest) {
        if (loginRequest > 0L) {
            gradesVm.consumeLoginRequest()
            loginLauncher.launch(Intent(context, CasLoginActivity::class.java))
        }
    }
}
