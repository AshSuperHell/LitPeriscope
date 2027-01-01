package com.openlit.litkoi.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openlit.litkoi.core.designsystem.icon.LitIcon
import com.openlit.litkoi.core.designsystem.icon.LitIcons
import com.openlit.litkoi.core.data.security.SecretStore
import com.openlit.litkoi.data.AppContainer
import com.openlit.litkoi.data.CasAutoAuth
import com.openlit.litkoi.data.CasLoginController
import com.openlit.litkoi.data.CasLoginState
import com.openlit.litkoi.data.applyCampusSession
import com.openlit.litkoi.data.destroyQuietly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@Composable
fun CasLoginPage(
    container: AppContainer,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    onSwitchToWeb: () -> Unit,
) {
    val context = LocalContext.current
    val scheme = MochiTheme.colorScheme
    var account by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var rememberPassword by remember { mutableStateOf(false) }
    var dynamicCode by remember { mutableStateOf("") }
    var submittedAccount by remember { mutableStateOf("") }
    var submittedPassword by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var disposed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val controller = remember(container) { CasLoginController(context) { !disposed } }
    val state by controller.state.collectAsState()

    LaunchedEffect(Unit) {
        val creds = withContext(Dispatchers.IO) {
            runCatching { container.store.session.secrets.load(SecretStore.Scope.Sso) }.getOrNull()
        }
        if (creds != null) {
            if (account.isBlank()) account = creds.account
            if (password.isEmpty()) password = creds.password
            rememberPassword = true
        }
    }

    DisposableEffect(controller) {
        onDispose {
            disposed = true
            controller.destroyQuietly()
        }
    }

    fun persistAndFinish(session: com.openlit.litkoi.core.data.auth.CampusSession) {
        if (saving || disposed) return
        saving = true
        saveError = null
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    container.store.applyCampusSession(session, manual = true)
                    val secrets = container.store.session.secrets
                    if (rememberPassword && submittedAccount.isNotBlank()) {
                        secrets.remember(SecretStore.Scope.Sso, submittedAccount, submittedPassword)
                    } else if (secrets.has(SecretStore.Scope.Sso)) {
                        secrets.forget(SecretStore.Scope.Sso)
                    }
                    CasAutoAuth.clearAutoBlockState(container.store, clearOkGap = true)
                }.isSuccess
            }
            if (disposed) return@launch
            if (saved) {
                onDone()
            } else {
                saving = false
                saveError = "无法保存登录会话，请重试"
            }
        }
    }

    LaunchedEffect(state) {
        val current = state
        if (current is CasLoginState.Success) persistAndFinish(current.session)
    }

    val busy = state is CasLoginState.Loading ||
        state is CasLoginState.Submitting ||
        state is CasLoginState.VerifyingSlider
    val dynamicRequired = state is CasLoginState.DynamicCodeRequired
    val statusText = when (val current = state) {
        is CasLoginState.Loading -> current.message
        is CasLoginState.Submitting -> current.message
        CasLoginState.VerifyingSlider -> "正在验证滑块…"
        else -> ""
    }

    fun startLogin() {
        if (busy || dynamicRequired || saving) return
        submittedAccount = account.trim()
        submittedPassword = password
        controller.submitCredentials(account, password)
    }

    MochiLazyCompactTitleScaffold(
        title = "统一认证登录",
        navigationIcon = { MochiBackButton() },
    ) {
        item(key = "cas-form") {
            MochiListSection(header = "学校统一身份认证") {
                Column(Modifier.fillMaxWidth()) {
                    MochiListTextFieldRow(
                        value = account,
                        onValueChange = { account = it },
                        label = "学号",
                        placeholder = "学号 / 工号",
                    )
                    MochiListTextFieldRow(
                        value = password,
                        onValueChange = { password = it },
                        label = "密码",
                        placeholder = "统一身份认证密码",
                        secure = true,
                    )
                    MochiListRow(
                        title = "记住密码",
                        subtitle = "本机加密保存",
                        trailing = {
                            MochiSwitch(
                                checked = rememberPassword,
                                onCheckedChange = { rememberPassword = it },
                                enabled = !busy,
                            )
                        },
                    )
                }
            }
        }

        if (statusText.isNotEmpty()) {
            item(key = "cas-status") {
                MochiListSection {
                    MochiListRow(
                        title = statusText,
                        leading = { MochiActivityIndicator(size = 18.dp) },
                    )
                }
            }
        }

        val dynamicState = state
        if (dynamicState is CasLoginState.DynamicCodeRequired) {
            item(key = "cas-dynamic") {
                MochiListSection(header = "企业微信动态验证码") {
                    Column(Modifier.fillMaxWidth()) {
                        if (dynamicState.message.isNotBlank() && dynamicState.message != "需要企业微信动态验证码") {
                            MochiListRow(
                                title = dynamicState.message,
                                leading = { LitIcon(LitIcons.Warning, tint = scheme.error) },
                            )
                        }
                        MochiListTextFieldRow(
                            value = dynamicCode,
                            onValueChange = { input ->
                                dynamicCode = input.filter { it.isLetterOrDigit() }.take(8)
                            },
                            label = "动态验证码",
                            placeholder = "在「企业微信」中查看",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            MochiButton(
                                onClick = {
                                    val code = dynamicCode
                                    dynamicCode = ""
                                    controller.submitDynamicCode(code)
                                },
                                style = MochiButtonStyle.Filled,
                                enabled = dynamicCode.isNotBlank() && !busy,
                                minHeight = 46.dp,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(if (busy) "提交中…" else "提交验证码")
                            }
                        }
                    }
                }
            }
        }

        val failedState = state
        if (failedState is CasLoginState.Failed || saveError != null) {
            val message = (failedState as? CasLoginState.Failed)?.message ?: saveError.orEmpty()
            item(key = "cas-failed") {
                MochiListSection(header = "登录未完成") {
                    Column(Modifier.fillMaxWidth()) {
                        MochiListRow(
                            title = message,
                            leading = { LitIcon(LitIcons.Warning, tint = scheme.error) },
                        )
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            MochiButton(
                                onClick = {
                                    if (failedState is CasLoginState.Failed) {
                                        startLogin()
                                    } else {
                                        (state as? CasLoginState.Success)?.let { persistAndFinish(it.session) }
                                    }
                                },
                                style = MochiButtonStyle.Tonal,
                                enabled = !busy && !saving,
                                minHeight = 44.dp,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("重试")
                            }
                        }
                    }
                }
            }
        }

        item(key = "cas-action") {
            MochiListSection {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MochiButton(
                        onClick = { startLogin() },
                        style = MochiButtonStyle.Filled,
                        enabled = !busy && !saving && !dynamicRequired && account.isNotBlank() && password.isNotEmpty(),
                        minHeight = 48.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (busy || saving) "登录中…" else "登录")
                    }
                    Spacer(Modifier.height(8.dp))
                    MochiButton(
                        onClick = {
                            controller.destroyQuietly()
                            onSwitchToWeb()
                        },
                        style = MochiButtonStyle.Text,
                        enabled = !busy,
                        minHeight = 42.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("改用网页登录")
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "洛鲤为非官方项目，与洛阳理工学院官方无关。",
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                    )
                }
            }
        }
    }
}
