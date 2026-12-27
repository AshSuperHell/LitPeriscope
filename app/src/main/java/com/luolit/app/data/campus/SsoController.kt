package com.luolit.app.data.campus

import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.AppEvents
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.SessionGate
import com.luolit.app.data.Store
import com.luolit.app.login.WebSession
import com.luolit.app.notify.KeepAliveProbeJob
import com.luolit.app.model.AutoLoginUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val saveMutex = Mutex()
    var onAccountChanged: () -> Unit = {}

    companion object {

        fun read(store: Store): AutoLoginUiState {
            val hasCreds = store.session.secrets.has(SecretStore.Scope.Sso)
            return AutoLoginUiState(
                enabled = hasCreds,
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

    fun resetBusy() {
        _ui.update { it.copy(busy = false, testBusy = false) }
    }

    fun save(account: String, password: String) {
        val user = account.trim()
        if (user.isEmpty() || password.isEmpty()) {
            _ui.update { it.copy(error = "学号和密码都要填") }
            return
        }
        scope.launch {
            val saved = try {
                saveCredentials(SecretStore.Credentials(user, password))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(error = e.message ?: "无法切换统一身份账号") }
                return@launch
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

    suspend fun saveCredentials(credentials: SecretStore.Credentials): Boolean {
        val generation = gate.current()
        return saveMutex.withLock {
            if (!gate.isCurrent(generation)) return@withLock false
            val previous = withContext(Dispatchers.IO) { store.session.secrets.load(SecretStore.Scope.Sso) }
            if (!gate.isCurrent(generation)) return@withLock false
            val changed = !credentials.account.equals(previous?.account, ignoreCase = true)
            if (!changed) return@withLock persistCredentials(credentials, generation)
            KeepAliveProbeJob.betweenProbes {
                CasAutoAuth.betweenLogins {
                    if (!gate.isCurrent(generation)) return@betweenLogins false
                    val saveGeneration = gate.bump()
                    try {
                        withContext(Dispatchers.IO) {
                            store.clearCard()
                            store.clearPower()
                            store.clearCheckin()
                            if (!store.session.secrets.has(SecretStore.Scope.Edu)) store.session.clearCookie()
                        }
                        WebSession.clearAndAwait()
                        persistCredentials(credentials, saveGeneration)
                    } finally {
                        onAccountChanged()
                    }
                }
            }
        }
    }

    private suspend fun persistCredentials(credentials: SecretStore.Credentials, generation: Int) =
        withContext(Dispatchers.IO) {
            if (!gate.isCurrent(generation)) return@withContext false
            val saved = store.session.secrets.remember(SecretStore.Scope.Sso, credentials.account, credentials.password)
            if (saved) CasAutoAuth.clearAutoBlockState(store, clearOkGap = true)
            saved
        }

    /** 诊断测试的进度由 [CampusCoordinator] 驱动，这里只负责显示。 */
    fun setTestState(busy: Boolean, ok: Boolean?, message: String?, error: String? = _ui.value.error) {
        _ui.update { it.copy(testBusy = busy, testOk = ok, testMessage = message, error = error) }
    }
}
