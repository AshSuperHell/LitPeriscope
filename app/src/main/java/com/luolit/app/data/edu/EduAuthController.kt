package com.luolit.app.data.edu

import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.jw.CaptchaSolver
import com.luolit.app.core.data.jw.JwAuth
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.AppEvents
import com.luolit.app.data.CaptchaOcr
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.CasSso
import com.luolit.app.data.EduWebSession
import com.luolit.app.data.SessionGate
import com.luolit.app.data.Store
import com.luolit.app.model.AutoLoginUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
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
class EduAuthController internal constructor(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
    private val loginJw: suspend (String, String) -> JwAuth.Session = { user, pass ->
        withContext(Dispatchers.IO) {
            JwAuth.login(user, pass, CaptchaSolver { jpeg -> CaptchaOcr.recognize(store.appContext, jpeg) })
        }
    },
    private val loadEduCreds: suspend () -> SecretStore.Credentials? = {
        withContext(Dispatchers.IO) { store.session.secrets.load(SecretStore.Scope.Edu) }
    },
    private val hasCasTgc: () -> Boolean = { CasSso.hasTgc(CasSso.readIdsCookie()) },
    private val obtainCasEduSession: suspend () -> String? = { EduWebSession.obtain(store.appContext) },
    private val tryCasAutoLogin: suspend () -> CasAutoAuth.Result = {
        CasAutoAuth.tryAutoLoginIfEnabled(store.appContext, store, bypassCooldown = true)
    },
    private val verifyEduCookie: suspend (String) -> Unit = { cookie ->
        withContext(Dispatchers.IO) { EduWebSession.verify(cookie) }
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private val _ui = MutableStateFlow(read(store))
    val ui: StateFlow<AutoLoginUiState> = _ui.asStateFlow()

    companion object {

        fun hasAutoLogin(
            store: Store,
            hasCasTgc: () -> Boolean = { CasSso.hasTgc(CasSso.readIdsCookie()) },
        ): Boolean {
            if (store.session.secrets.has(SecretStore.Scope.Edu)) return true
            return store.session.eduExpected && (hasCasTgc() || CasAutoAuth.canAttempt(store, bypassCooldown = true))
        }

        fun read(store: Store): AutoLoginUiState {
            val hasCreds = store.session.secrets.has(SecretStore.Scope.Edu) ||
                (
                    store.session.eduExpected &&
                        (store.session.secrets.has(SecretStore.Scope.Sso) || CasSso.hasTgc(CasSso.readIdsCookie()))
                    )
            return AutoLoginUiState(
                enabled = hasCreds,
                autoLogin = hasCreds,
            )
        }
    }

    /** 自动登录成功换了新会话：教务那块重置阶段（回 Loading）并补一次静默刷新。 */
    var onLoginSucceeded: () -> Unit = {}

    /** 失效后用存下的凭证重登成功：教务那块补一次刷新（`silent = !report`）。 */
    var onRefreshRequested: (silent: Boolean) -> Unit = {}

    /** 走 CAS 兜底重登后统一身份阻断/计数状态可能变化，通知外部重读。 */
    var onSsoChanged: () -> Unit = {}

    private var retryJob: Job? = null

    private sealed interface RenewOutcome {
        data class Success(val cookie: String, val via: String) : RenewOutcome
        data class Failure(val message: String) : RenewOutcome
    }

    /**
     * 能不能自动重登：
     *  - 本机存了教务自有凭证（[SecretStore.Scope.Edu]）；或
     *  - 曾登录过教务且未主动退出（[com.luolit.app.core.data.session.SessionStore.eduExpected]），
     *    同时当前持有 CAS TGC 或可尝试统一身份自动重登。
     */
    fun canAutoLogin(): Boolean = hasAutoLogin(store, hasCasTgc)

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
                val session = loginJw(user, password)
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
                // 存下密码就是同意自动重登，开关跟着打开。
                store.preference.eduAutoLoginOn = true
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

    /** 用户拨「教务自动登录」开关。关掉不会删凭证，只是不再自动重登。 */
    fun setAutoLogin(on: Boolean) {
        store.preference.eduAutoLoginOn = on
        _ui.update { it.copy(autoLogin = on) }
    }

    /** 刷新前的静默补登：没有有效会话且可自动重登（自有凭证或 CAS）时，先登回来再刷。 */
    suspend fun autoLoginMissing() {
        if (!canAutoLogin() || store.session.cookie.isNotBlank()) return
        val gen = gate.current()
        CasSso.withEduRenewLock {
            if (!gate.isCurrent(gen) || store.session.cookie.isNotBlank()) return@withEduRenewLock
            when (val outcome = renewSession()) {
                is RenewOutcome.Success -> {
                    // 登录期间用户可能已经退出：此时写盘会把刚清掉的 cookie 恢复回来
                    if (!gate.isCurrent(gen)) return@withEduRenewLock
                    withContext(ioDispatcher) {
                        store.session.cookie = outcome.cookie
                        store.session.eduEverLoggedIn = true
                        store.session.sessionExpired = false
                    }
                    AuthLog.record("EduAuto", "autoLoginMissing ok via=${outcome.via}")
                    _ui.update { read(store).copy(error = null) }
                }
                is RenewOutcome.Failure -> {
                    if (!gate.isCurrent(gen)) return@withEduRenewLock
                    AuthLog.record("EduAuto", "autoLoginMissing failed msg=${outcome.message}")
                    _ui.update { it.copy(error = outcome.message) }
                }
            }
        }
    }

    /** 教务被判失效后自动重登（优先自有凭证，其次 CAS 换票/重登），成功就让教务补一次刷新。 */
    fun retryWithAuto(report: Boolean = false) {
        if (!canAutoLogin()) {
            AuthLog.record(
                "EduAuto",
                "retry skip eduExpected=${store.session.eduExpected} " +
                    "hasEdu=${store.session.secrets.has(SecretStore.Scope.Edu)} " +
                    "hasSso=${store.session.secrets.has(SecretStore.Scope.Sso)} " +
                    "hasTgc=${hasCasTgc()} blocked=${store.preference.ssoAutoBlockedReason}",
            )
            return
        }
        if (retryJob?.isActive == true) return
        val gen = gate.current()
        retryJob = scope.launch {
            CasSso.withEduRenewLock {
                if (!gate.isCurrent(gen)) return@withEduRenewLock
                if (store.session.cookie.isNotBlank()) {
                    _ui.update { read(store).copy(error = null) }
                    delay(80)
                    if (!gate.isCurrent(gen)) return@withEduRenewLock
                    onRefreshRequested(!report)
                    return@withEduRenewLock
                }
                when (val outcome = renewSession()) {
                    is RenewOutcome.Success -> {
                        if (!gate.isCurrent(gen)) return@withEduRenewLock
                        withContext(ioDispatcher) {
                            store.session.cookie = outcome.cookie
                            store.session.eduEverLoggedIn = true
                            store.session.sessionExpired = false
                        }
                        AuthLog.record("EduAuto", "retry ok via=${outcome.via}")
                        _ui.update { read(store).copy(error = null) }
                        delay(80)
                        if (!gate.isCurrent(gen)) return@withEduRenewLock
                        onRefreshRequested(!report)
                    }
                    is RenewOutcome.Failure -> {
                        if (!gate.isCurrent(gen)) return@withEduRenewLock
                        AuthLog.record("EduAuto", "retry failed msg=${outcome.message}")
                        _ui.update { it.copy(error = outcome.message) }
                    }
                }
            }
        }
    }

    private suspend fun renewSession(): RenewOutcome {
        var jwError: String? = null
        if (store.session.secrets.has(SecretStore.Scope.Edu)) {
            val creds = loadEduCreds()
            if (creds != null) {
                try {
                    val session = loginJw(creds.account, creds.password)
                    return RenewOutcome.Success(session.cookie, "jw-auth")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AuthLog.record("EduAuto", "jw-auth failed msg=${e.message}")
                    jwError = (e as? ApiException)?.message ?: e.message ?: "教务自动登录失败"
                }
            }
        }
        if (store.session.eduExpected && (hasCasTgc() || store.session.secrets.has(SecretStore.Scope.Sso))) {
            var candidate = if (hasCasTgc()) obtainCasEduSession() else null
            var viaAuto = false
            if (candidate.isNullOrBlank()) {
                val casRes = tryCasAutoLogin()
                onSsoChanged()
                when (casRes) {
                    is CasAutoAuth.Result.Success -> {
                        candidate = obtainCasEduSession()
                        viaAuto = true
                    }
                    is CasAutoAuth.Result.DynamicCodeRequired -> {
                        AuthLog.record("EduAuto", "cas need-2fa msg=${casRes.message}")
                        return RenewOutcome.Failure(casRes.message)
                    }
                    is CasAutoAuth.Result.BadCredentials -> {
                        AuthLog.record("EduAuto", "cas bad-creds msg=${casRes.message}")
                        return RenewOutcome.Failure(casRes.message)
                    }
                    is CasAutoAuth.Result.Failed -> {
                        AuthLog.record("EduAuto", "cas failed msg=${casRes.message}")
                        return RenewOutcome.Failure(casRes.message)
                    }
                    is CasAutoAuth.Result.Skipped -> {
                        AuthLog.record("EduAuto", "cas skipped reason=${casRes.reason}")
                        return RenewOutcome.Failure(jwError ?: casRes.reason)
                    }
                }
            }
            if (!candidate.isNullOrBlank()) {
                return try {
                    verifyEduCookie(candidate)
                    RenewOutcome.Success(candidate, if (viaAuto) "cas-auto" else "cas-tgc")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AuthLog.record("EduAuto", "cas verify failed msg=${e.message}")
                    RenewOutcome.Failure((e as? ApiException)?.message ?: "教务会话验证失败")
                }
            }
            return RenewOutcome.Failure(jwError ?: "教务自动登录未获取到会话")
        }
        return RenewOutcome.Failure(jwError ?: "教务自动登录失败")
    }

    /**
     * 回到「有没有凭证」的初始态。退出登录（凭证已 forgetAll）之后 enabled 自然为 false。
     */
    fun reset() {
        _ui.value = read(store)
    }
}
