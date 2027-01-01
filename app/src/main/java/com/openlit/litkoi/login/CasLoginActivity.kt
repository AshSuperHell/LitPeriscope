package com.openlit.litkoi.login

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.openlit.litkoi.LitApplication
import com.openlit.litkoi.core.designsystem.icon.ProvideLitIcons
import com.openlit.litkoi.core.designsystem.theme.LitTheme
import com.openlit.litkoi.ui.login.CasLoginPage
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.rememberMochiToastState

class CasLoginActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as LitApplication).container

        setContent {
            val appearance by container.appearance.ui.collectAsState()
            val toastState = rememberMochiToastState()
            LitTheme(
                darkTheme = appearance.dark,
                dynamicColor = appearance.dynamicColor,
                glass = appearance.glass,
                seedColor = androidx.compose.ui.graphics.Color(appearance.themeSeed),
            ) {
                SideEffect {
                    window.decorView.setBackgroundColor(
                        if (appearance.dark) android.graphics.Color.BLACK else android.graphics.Color.WHITE,
                    )
                }
                ProvideLitIcons {
                    Box(Modifier.fillMaxSize()) {
                        val fallbackLauncher = rememberLauncherForActivityResult(
                            ActivityResultContracts.StartActivityForResult(),
                        ) { result ->
                            if (result.resultCode == RESULT_OK) {
                                setResult(RESULT_OK)
                                finish()
                            } else {
                                recreate()
                            }
                        }
                        BackHandler { finishCanceled() }
                        CasLoginPage(
                            container = container,
                            onCancel = { finishCanceled() },
                            onDone = {
                                setResult(RESULT_OK)
                                finish()
                            },
                            onSwitchToWeb = {
                                fallbackLauncher.launch(
                                    Intent(this@CasLoginActivity, CardLoginActivity::class.java),
                                )
                            },
                        )
                        MochiToastHost(state = toastState)
                    }
                }
            }
        }
    }

    private fun finishCanceled() {
        setResult(RESULT_CANCELED)
        finish()
    }
}
