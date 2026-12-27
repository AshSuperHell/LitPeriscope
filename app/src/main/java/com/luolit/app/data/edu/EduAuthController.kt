package com.luolit.app.data.edu

import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.jw.CaptchaSolver
import com.luolit.app.core.data.jw.JwAuth
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitApi
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.AppEvents
import com.luolit.app.data.CaptchaOcr
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.CasSso
import com.luolit.app.data.EduWebSession
import com.luolit.app.data.SessionGate
import com.luolit.app.data.Store
import com.luolit.app.model.AutoLoginUiState
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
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
 *
 * ## 与 `SsoController` 的两处刻意不同
 *
 * 1. **保存即验证**。教务是图片验证码，[JwAuth.login] 能当场跑完识别并给出
 *    「账号或密码错」的结论；统一身份的 CAS 只能存着等下次用，存错密码要到掉线那天
 *    才发现。所以 [saveAndVerify] 先登一次，成功才落盘 —— 失败时用户手上还拿着
 *    刚输的密码，改起来成本最低。
 * 2. **没有任何开关**。判据只有 [canAutoLogin]：「本机存了凭证就自动重登」。
 *    曾经加过一个开关、默认关，结果是用户存了密码却一次都不跑 —— 那个洞只有
 *    隔天重登时才看得见。存密码这个动作本身就是同意。
 */
class EduAuthController(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
) {

    private val _ui = MutableStateFlow(read(store))
    val ui: StateFlow<AutoLoginUiState> = _ui.asStateFlow()

    companion object {

        fun read(store: Store): AutoLoginUiState {
            val hasCreds = store.session.secrets.has(SecretStore.Scope.Edu)
            return AutoLoginUiState(
                enabled = hasCreds,
                blockedReason = store.preference.eduAutoBlockedReason,
            )
        }
    }

    /** 自动登录成功换了新会话：教务那块重置阶段（回 Loading）并补一次静默刷新。 */
    var onLoginSucceeded: () -> Unit = {}

    /** 失效后用存下的凭证重登成功：教务那块补一次刷新（`silent = !report`）。 */
    var onRefreshRequested: (silent: Boolean) -> Unit = {}

    private var retryJob: Job? = null

    /**
     * 能不能自动重登：
     * 1. 本机存有教务自有凭证（[SecretStore.Scope.Edu]）；
     * 2. 或走统一身份（CAS）登录的教务会话失效/仍处于期望登录态，且当前持有 `TGC` 或可用的 `Scope.Sso` 凭证。
     *
     * 主动退出教务时会清掉 `loggedIn` 与 `sessionExpired`，因此不会越权把已退出的教务登回去。
     */
    fun canAutoLogin(): Boolean {
        if (store.session.secrets.has(SecretStore.Scope.Edu)) return EduAutoLogin.canAttempt(store)
        val eduExpected = store.session.loggedIn || store.session.sessionExpired
        if (!eduExpected) return false
        return CasSso.hasTgc(CasSso.readIdsCookie()) || CasAutoAuth.canAttempt(store)
    }

    /** 验证码识别依赖 ONNX 与模型 assets，留在 app 侧；数据层只认 [CaptchaSolver] 这个口子。 */
    private fun captchaSolver(): CaptchaSolver = CaptchaSolver { jpeg ->
        CaptchaOcr.recognize(store.appContext, jpeg)
    }

    /**
     * 保存凭证，**并立刻用它登一次验证**。
     *
     * 为什么要先登再存：存错密码在界面上看不出来（凭证是密文、也不回显），要等到
     * 隔天掉线、自动重登失败，用户才会看到「学号或密码不正确」—— 那时他已经不记得
     * 当时输的是什么了。教务的验证码能本地识别，这次验证的成本几乎为零。
     *
     * 登录成功会顺手把存储的 cookie 换新，所以这一步同时等于「立刻重登了一次」。
     */
    fun saveAndVerify(account: String, password: String) {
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
                if (!gate.isCurrent(gen)) return@launch
                gate.bump()
                store.session.startEduSession(session.cookie)
                EduAutoLogin.clear(store)
                _ui.update { read(store).copy(busy = false, error = null) }
                events.toast("教务账号密码已加密存本机，掉线会自动重登")
                onLoginSucceeded()
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                val message = (e as? ApiException)?.message ?: e.message ?: "教务登录没成功"
                _ui.update { it.copy(busy = false, error = message) }
            }
        }
    }

    /** 刷新前的静默补登：没有有效会话且可自动重登时，先登回来再刷。 */
    suspend fun autoLoginMissing() {
        val gen = gate.current()
        if (!canAutoLogin() || store.session.cookie.isNotBlank()) return
        try {
            val cookie = acquireEduCookie(autoTimeoutMs = 18_000L, gen = gen) ?: return
            // 登录期间用户可能已经退出：此时写盘会把刚清掉的 cookie 恢复回来
            if (!gate.isCurrent(gen)) return
            withContext(Dispatchers.IO) {
                store.session.cookie = cookie
                store.session.sessionExpired = false
            }
            _ui.update { it.copy(error = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = (e as? ApiException)?.message ?: "教务自动登录失败"
            AuthLog.record("JwAuto", "autoLoginMissing failed msg=${AuthLog.sanitizeMessage(message)}")
            if (gate.isCurrent(gen)) _ui.update { read(store).copy(error = message) }
        }
    }

    /** 教务被判失效后尝试自动重登（优先自有凭证，否则走 CAS 换票/自动过滑块），成功就补一次刷新。 */
    fun retryWithAuto(report: Boolean = false) {
        if (!canAutoLogin()) return
        if (retryJob?.isActive == true) return
        val gen = gate.current()
        retryJob = scope.launch {
            try {
                val cookie = acquireEduCookie(autoTimeoutMs = 18_000L, gen = gen) ?: return@launch
                if (!gate.isCurrent(gen)) return@launch
                withContext(Dispatchers.IO) {
                    store.session.cookie = cookie
                    store.session.sessionExpired = false
                }
                _ui.update { it.copy(error = null) }
                delay(80)
                if (!gate.isCurrent(gen)) return@launch
                onRefreshRequested(!report)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                val message = (e as? ApiException)?.message ?: "教务自动登录失败"
                AuthLog.record("JwAuto", "retry failed msg=${AuthLog.sanitizeMessage(message)}")
                _ui.update { read(store).copy(error = message) }
            }
        }
    }

    private suspend fun acquireEduCookie(autoTimeoutMs: Long, gen: Int): String? = CasSso.withEduRenewLock {
        if (!gate.isCurrent(gen)) return@withEduRenewLock null
        // 等锁期间若别的协程已经把教务会话续回来了，直接复用避免重复登录
        val latest = withContext(Dispatchers.IO) { store.session.cookie }
        if (latest.isNotBlank() && !store.session.sessionExpired) {
            return@withEduRenewLock latest
        }

        val eduCreds = withContext(Dispatchers.IO) { store.session.secrets.load(SecretStore.Scope.Edu) }
        if (eduCreds != null) {
            val session = EduAutoLogin.attempt(store, { gate.isCurrent(gen) }, eduCreds) {
                withContext(Dispatchers.IO) { JwAuth.login(it.account, it.password, captchaSolver()) }
            } ?: return@withEduRenewLock null
            AuthLog.record("JwAuto", "renewed via edu-creds")
            return@withEduRenewLock session.cookie
        }

        // 没有教务自有凭证：走统一身份（CAS）无感换票；无 TGC 时再尝试一次自动过滑块。
        var cookie = if (CasSso.hasTgc(CasSso.readIdsCookie())) {
            EduWebSession.obtain(store.appContext)
        } else {
            null
        }
        var viaAuto = false
        if (cookie.isNullOrBlank() && CasAutoAuth.canAttempt(store)) {
            when (val res = CasAutoAuth.tryAutoLoginIfEnabled(store.appContext, store, timeoutMs = autoTimeoutMs)) {
                is CasAutoAuth.Result.Success -> {
                    cookie = EduWebSession.obtain(store.appContext)
                    viaAuto = true
                }
                is CasAutoAuth.Result.DynamicCodeRequired -> throw ApiException(true, res.message)
                is CasAutoAuth.Result.BadCredentials -> throw ApiException(true, res.message)
                is CasAutoAuth.Result.Failed -> throw ApiException(false, res.message)
                is CasAutoAuth.Result.Skipped -> {
                    AuthLog.record("JwAuto", "cas skip reason=${res.reason} transient=${res.transient}")
                    return@withEduRenewLock null
                }
            }
        }
        if (cookie.isNullOrBlank()) {
            AuthLog.record("JwAuto", "cas renew failed viaAuto=$viaAuto")
            return@withEduRenewLock null
        }
        val today = LocalDate.now()
        withContext(Dispatchers.IO) { LitApi(cookie).calendar(today, today.plusDays(1)) }
        AuthLog.record("JwAuto", "renewed via ${if (viaAuto) "cas-auto" else "cas-tgc"}")
        cookie
    }

    /**
     * 回到「有没有凭证」的初始态。退出登录（凭证已 forgetAll）之后 enabled 自然为 false。
     */
    fun reset() {
        retryJob?.cancel()
        retryJob = null
        _ui.value = read(store)
    }
}
