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

        fun read(store: Store): AutoLoginUiState = AutoLoginUiState(
            enabled = store.session.secrets.has(SecretStore.Scope.Sso),
            autoLogin = store.preference.ssoAutoLoginOn,
            blockedReason = store.preference.ssoAutoBlockedReason,
        )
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
            val saved = withContext(Dispatchers.IO) {
                store.session.secrets.remember(SecretStore.Scope.Sso, user, password)
            }
            if (!gate.isCurrent(gen)) return@launch
            if (saved) {
                withContext(Dispatchers.IO) {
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

    fun setAutoLogin(on: Boolean) {
        if (on && !store.session.secrets.has(SecretStore.Scope.Sso)) {
            _ui.update { it.copy(error = "请先在下方保存统一身份账号密码") }
            events.toast("请先保存统一身份账号密码")
            return
        }
        store.preference.ssoAutoLoginOn = on
        if (on) {
            store.preference.ssoAutoBlockedReason = ""
            store.preference.ssoAutoLastFailAt = 0L
        }
        reload()
        events.toast(if (on) "已开启统一身份掉线自动重登（遇动态码停手）" else "已关闭统一身份掉线自动重登")
    }

    fun clearCredentials() {
        store.preference.ssoAutoLoginOn = false
        store.preference.ssoAutoBlockedReason = ""
        store.preference.ssoAutoLastFailAt = 0L
        scope.launch(Dispatchers.IO) { store.session.secrets.forget(SecretStore.Scope.Sso) }
        _ui.value = AutoLoginUiState()
        events.toast("已清除统一身份本地账号密码")
    }

    /** 诊断测试的进度由 [CampusCoordinator] 驱动，这里只负责显示。 */
    fun setTestState(busy: Boolean, ok: Boolean?, message: String?, error: String? = _ui.value.error) {
        _ui.update { it.copy(testBusy = busy, testOk = ok, testMessage = message, error = error) }
    }
}
