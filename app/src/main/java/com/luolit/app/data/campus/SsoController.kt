package com.luolit.app.data.campus

import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.AppEvents
import com.luolit.app.data.CasAutoAuth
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

//只维护账号密码与自动重登状态，不改校园卡和电费状态。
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

    //诊断测试的进行状态只在内存里，不能被一次重读抹掉。
    fun reload() = _ui.update {
        read(store).copy(testBusy = it.testBusy, testOk = it.testOk, testMessage = it.testMessage)
    }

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
                withContext(Dispatchers.IO) { store.session.secrets.forget(SecretStore.Scope.Sso) }
                return@launch
            }
            if (saved) {
                withContext(Dispatchers.IO) {
                    store.preference.ssoAutoLoginOn = true
                    CasAutoAuth.clearAutoBlockState(store, clearOkGap = true)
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

    fun setAutoLogin(on: Boolean) {
        store.preference.ssoAutoLoginOn = on
        _ui.update { it.copy(autoLogin = on) }
    }

    fun setTestState(busy: Boolean, ok: Boolean?, message: String?, error: String? = _ui.value.error) {
        _ui.update { it.copy(testBusy = busy, testOk = ok, testMessage = message, error = error) }
    }
}
