package com.luolit.app.data.campus

import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.AppEvents
import com.luolit.app.data.SessionGate
import com.luolit.app.data.Store
import com.luolit.app.model.AutoLoginUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 统一身份认证（CAS）的**本地凭证与自动重登开关**。
 *
 * 这里刻意不碰校园卡和电费的状态：它只回答「本机存没存账号密码」「要不要掉线自动重登」
 * 「上次为什么被阻断」。真正拿这些凭证去换票的是 [CardController] 与 [PowerController]，
 * 而「一次重登同时影响两边」的诊断动作在 [CampusCoordinator]。
 *
 * 凭证存 [SecretStore]（Android Keystore 加密），**只在本机、绝不上传**。
 */
class SsoController(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
) {

    private val _ui = MutableStateFlow(read(store))
    val ui: StateFlow<AutoLoginUiState> = _ui.asStateFlow()

    companion object {

        fun read(store: Store): AutoLoginUiState {
            val hasCreds = store.session.secrets.has(SecretStore.Scope.Sso)
            return AutoLoginUiState(
                enabled = hasCreds,
                autoLogin = hasCreds,
                blockedReason = store.preference.ssoAutoBlockedReason,
            )
        }
    }

    /** 重读磁盘。诊断测试的进行状态只在内存里，不能被一次重读抹掉。 */
    fun reload() = _ui.update {
        read(store).copy(testBusy = it.testBusy, testOk = it.testOk, testMessage = it.testMessage)
    }

    /** 退出登录 / 解绑：连诊断状态一起清掉。 */
    fun reset() {
        _ui.value = AutoLoginUiState()
    }

    fun save(account: String, password: String) {
        val user = account.trim()
        if (user.isEmpty() || password.isEmpty()) {
            _ui.update { it.copy(error = "学号和密码都要填") }
            return
        }
        val gen = gate.current()
        scope.launch {
            if (!gate.isCurrent(gen)) return@launch
            val saved = withContext(Dispatchers.IO) {
                store.session.secrets.remember(SecretStore.Scope.Sso, user, password)
            }
            if (!gate.isCurrent(gen)) {
                // 写入期间退出了登录：撤回刚存的凭证，别把它留在盘上
                withContext(Dispatchers.IO) { store.session.secrets.forget(SecretStore.Scope.Sso) }
                return@launch
            }
            if (saved) {
                withContext(Dispatchers.IO) {
                    // 第一次存下密码就等于同意自动重登，开关跟着打开
                    store.preference.ssoAutoLoginOn = true
                    store.preference.ssoAutoBlockedReason = ""
                    store.preference.ssoAutoLastFailAt = 0L
                }
            }
            _ui.update {
                if (saved) {
                    read(store).copy(testBusy = it.testBusy, testOk = it.testOk, testMessage = it.testMessage)
                } else {
                    it.copy(error = "这台机器存不了本地加密凭证")
                }
            }
            if (saved) events.toast("统一身份账号密码已加密存本机（不上传）")
        }
    }

    /** 用户拨「统一身份自动登录」开关。关掉不会删凭证，只是不再自动重登。 */
    fun setAutoLogin(on: Boolean) {
        store.preference.ssoAutoLoginOn = on
        _ui.update { it.copy(autoLogin = on) }
    }

    /** 诊断测试的进度由 [CampusCoordinator] 驱动，这里只负责显示。 */
    fun setTestState(busy: Boolean, ok: Boolean?, message: String?, error: String? = _ui.value.error) {
        _ui.update { it.copy(testBusy = busy, testOk = ok, testMessage = message, error = error) }
    }
}
