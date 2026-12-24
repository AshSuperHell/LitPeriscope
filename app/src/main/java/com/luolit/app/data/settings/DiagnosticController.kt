package com.luolit.app.data.settings

import android.content.ClipData
import android.content.ClipboardManager
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.AppEvents
import com.luolit.app.data.Store
import com.luolit.app.model.DiagnosticUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class DiagnosticController(
    private val store: Store,
    private val events: AppEvents,
    private val scope: CoroutineScope,
) {

    private val _ui = MutableStateFlow(read())
    val ui: StateFlow<DiagnosticUiState> = _ui.asStateFlow()

    fun refresh() {
        scope.launch {
            val text = withContext(Dispatchers.IO) { AuthLog.readAll() }
            _ui.value = read(text)
        }
    }

    fun clear() {
        AuthLog.clear()
        _ui.value = read("")
        events.toast("诊断日志已清空")
    }

    fun copyToClipboard() {
        scope.launch {
            val text = withContext(Dispatchers.IO) { AuthLog.readAll() }
            if (text.isBlank()) {
                events.toast("还没有诊断日志")
                return@launch
            }
            val ok = runCatching {
                val cm = store.appContext.getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("洛理Lite 诊断日志", text))
                true
            }.getOrDefault(false)
            events.toast(if (ok) "诊断日志已复制" else "这台机器不让写剪贴板")
        }
    }

    private fun read(text: String = AuthLog.readAll()): DiagnosticUiState {
        val lines = if (text.isBlank()) emptyList() else text.trimEnd().lines()
        //日计数只在「记的那天就是今天」时算数，否则显示 0（跨天后还没人写过）
        val today = LocalDate.now().toString()
        val todayCount = if (store.preference.ssoAutoLoginDay == today) {
            store.preference.ssoAutoLoginCount
        } else {
            0
        }
        return DiagnosticUiState(
            eduSession = store.session.cookie.isNotBlank(),
            ssoSession = store.session.cardCookie.isNotBlank(),
            eduCredential = store.session.secrets.has(SecretStore.Scope.Edu),
            ssoCredential = store.session.secrets.has(SecretStore.Scope.Sso),
            autoLoginToday = todayCount,
            autoLoginTotal = store.preference.ssoAutoTotalAttempts,
            autoLoginSuccess = store.preference.ssoAutoSuccessCount,
            autoLoginFailure = store.preference.ssoAutoFailCount,
            autoLoginLastOkAt = store.preference.ssoAutoLastOkAt,
            logLines = lines.size,
            logBytes = text.toByteArray(Charsets.UTF_8).size.toLong(),
            logTail = lines.takeLast(TAIL_LINES).asReversed(),
        )
    }

    private companion object {
        const val TAIL_LINES = 200
    }
}
