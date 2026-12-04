package com.luolit.app.data.edu

import com.luolit.app.core.data.jw.CaptchaSolver
import com.luolit.app.core.data.jw.JwAuth
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.AppEvents
import com.luolit.app.data.CaptchaOcr
import com.luolit.app.data.SessionGate
import com.luolit.app.data.Store
import com.luolit.app.model.AutoLoginUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 教务自动登录：保存凭证、静默 OCR 补登与失效后重登。
 *
 * 教务走自己的 `/new/login`（图片验证码），和统一身份的 CAS（滑块 + 可选企业微信
 * 动态码）完全独立：两套凭证分开存、分开开关。验证码识别依赖 ONNX 与模型 assets，
 * 所以这个类留在 app 侧；数据层只认 [CaptchaSolver] 这个口子。
 *
 * 只管「把会话拿到手」：登录成功写完 cookie 之后调 [onLoginSucceeded]，让教务那块
 * （`EduController`）去重置阶段并补一次刷新 —— 这里不碰快照与登录阶段。
 */
class EduAuthController(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
) {

    private val _ui = MutableStateFlow(
        AutoLoginUiState(enabled = store.session.secrets.has(SecretStore.Scope.Edu)),
    )
    val ui: StateFlow<AutoLoginUiState> = _ui.asStateFlow()

    /** 自动登录成功换了新会话：教务那块重置阶段（回 Loading）并补一次静默刷新。 */
    var onLoginSucceeded: () -> Unit = {}

    /** 失效后用存下的凭证重登成功：教务那块补一次刷新（`silent = !report`）。 */
    var onRefreshRequested: (silent: Boolean) -> Unit = {}

    private var retryJob: Job? = null

    /** 验证码识别依赖 ONNX 与模型 assets，留在 app 侧；数据层只认 [CaptchaSolver] 这个口子。 */
    private fun captchaSolver(): CaptchaSolver = CaptchaSolver { jpeg ->
        CaptchaOcr.recognize(store.appContext, jpeg)
    }

    /** 保存凭证并立即登录一次，成功后由 [onLoginSucceeded] 接管后续刷新。 */
    fun saveAuto(account: String, password: String) {
        val user = account.trim()
        if (user.isEmpty() || password.isEmpty()) {
            _ui.update { it.copy(error = "学号和密码都要填") }
            return
        }
        if (_ui.value.busy) return
        val gen = gate.current()
        _ui.update { it.copy(busy = true, error = null) }
        scope.launch {
            try {
                val session = withContext(Dispatchers.IO) {
                    JwAuth.login(user, password, captchaSolver())
                }
                if (!gate.isCurrent(gen)) return@launch
                val saved = withContext(Dispatchers.IO) {
                    store.session.secrets.remember(SecretStore.Scope.Edu, user, password)
                }
                if (!saved) {
                    _ui.update { it.copy(busy = false, error = "登录成功，但这台机器存不了密码") }
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    store.session.cookie = session.cookie
                    store.session.sessionExpired = false
                    store.clearData()
                }
                gate.bump()
                _ui.update { it.copy(enabled = true, busy = false, error = null) }
                events.toast("教务自动登录已开启")
                onLoginSucceeded()
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                val message = (e as? ApiException)?.message ?: e.message ?: "教务自动登录没成功"
                _ui.update { it.copy(busy = false, error = message) }
            }
        }
    }

    /** 只把凭证加密存本机，不立即登录（给「先存着、以后手动登」的人）。 */
    fun saveLocalOnly(account: String, password: String) {
        val user = account.trim()
        if (user.isEmpty() || password.isEmpty()) {
            _ui.update { it.copy(error = "学号和密码都要填") }
            return
        }
        if (_ui.value.busy) return
        val gen = gate.current()
        _ui.update { it.copy(busy = true, error = null) }
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                store.session.secrets.remember(SecretStore.Scope.Edu, user, password)
            }
            if (!gate.isCurrent(gen)) return@launch
            if (!saved) {
                _ui.update { it.copy(busy = false, error = "这台机器存不了本地加密凭证") }
            } else {
                _ui.update { it.copy(enabled = true, busy = false, error = null) }
                events.toast("教务账号密码已加密存本机（不上传）")
            }
        }
    }

    fun disableAuto() {
        scope.launch(Dispatchers.IO) { store.session.secrets.forget(SecretStore.Scope.Edu) }
        _ui.update { it.copy(enabled = false, error = null) }
        events.toast("已关闭教务自动登录")
    }

    /** 刷新前的静默补登：会话失效且存过凭证时，先登回来再刷。 */
    suspend fun autoLoginMissing() {
        val creds = if (store.session.cookie.isBlank() && store.session.sessionExpired) {
            withContext(Dispatchers.IO) { store.session.secrets.load(SecretStore.Scope.Edu) }
        } else {
            null
        }
        if (creds != null) {
            try {
                val session = withContext(Dispatchers.IO) {
                    JwAuth.login(creds.account, creds.password, captchaSolver())
                }
                withContext(Dispatchers.IO) {
                    store.session.cookie = session.cookie
                    store.session.sessionExpired = false
                }
                _ui.update { it.copy(error = null) }
            } catch (e: Exception) {
                val message = (e as? ApiException)?.message ?: "教务自动登录失败"
                _ui.update { it.copy(error = message) }
            }
        }
    }

    /** 教务被判失效后用存下的凭证重登，成功就让教务补一次刷新。 */
    fun retryWithAuto(report: Boolean = false) {
        if (retryJob?.isActive == true) return
        val gen = gate.current()
        retryJob = scope.launch {
            val creds = withContext(Dispatchers.IO) { store.session.secrets.load(SecretStore.Scope.Edu) } ?: return@launch
            try {
                val session = withContext(Dispatchers.IO) {
                    JwAuth.login(creds.account, creds.password, captchaSolver())
                }
                if (!gate.isCurrent(gen)) return@launch
                withContext(Dispatchers.IO) {
                    store.session.cookie = session.cookie
                    store.session.sessionExpired = false
                }
                _ui.update { it.copy(error = null) }
                delay(80)
                if (!gate.isCurrent(gen)) return@launch
                onRefreshRequested(!report)
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                val message = (e as? ApiException)?.message ?: "教务自动登录失败"
                _ui.update { it.copy(error = message) }
            }
        }
    }

    /**
     * 回到「有没有凭证」的初始态。退出登录（凭证已 forgetAll）之后 enabled 自然为 false。
     */
    fun reset() {
        _ui.value = AutoLoginUiState(enabled = store.session.secrets.has(SecretStore.Scope.Edu))
    }
}
