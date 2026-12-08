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

/**
 * 诊断：把 `AuthLog` 里的东西和本机会话状态摊到界面上。
 *
 * ## 为什么需要它
 *
 * `AuthLog` 从很早就在写（登录、CAS 换票、滑块、探针、解绑全都有记录），但
 * **全仓只有测试在读**（`AuthLog.readAll()`）。线上出问题时唯一的办法是
 * `adb shell run-as com.luolit.lite cat files/auth-diag.log` —— 用户手里没有 adb，
 * 于是「为什么又掉线了」永远只能靠猜。见 `docs/DEFECTS.md` D8。
 *
 * ## 边界
 *
 * 它**不改任何业务状态**：读日志、清日志、往剪贴板放一份。
 * 日志本身由 `AuthLog` 脱敏（不写密码、不写 cookie 值、学号打码），
 * 所以这里可以放心整份复制给用户。
 */
class DiagnosticController(
    private val store: Store,
    private val events: AppEvents,
    private val scope: CoroutineScope,
) {

    private val _ui = MutableStateFlow(read())
    val ui: StateFlow<DiagnosticUiState> = _ui.asStateFlow()

    /** 重新读一次日志与凭证状态。进诊断页时调。 */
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

    /**
     * 整份日志放进剪贴板。
     *
     * 在 controller 里做而不是页面里：`ClipboardManager` 需要 Context，
     * 而 `feature` 层拿不到 `container`；顺带结果也能走同一条 toast 通道。
     */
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
        // 日计数只在「记的那天就是今天」时算数，否则显示 0（跨天后还没人写过）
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
            // 新的在前：用户打开这一页是为了看「刚才那一下怎么了」，
            // 而不是从头读三个月前的登录记录。
            logTail = lines.takeLast(TAIL_LINES).asReversed(),
        )
    }

    private companion object {
        /** 界面只给这么多行。整份日志可能上千行，全塞进 sheet 只会卡。 */
        const val TAIL_LINES = 200
    }
}
