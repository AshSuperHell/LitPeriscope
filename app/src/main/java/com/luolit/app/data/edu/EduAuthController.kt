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
import java.io.IOException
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

//教务是图片验证码，JwAuth.login 能当场跑完识别并给出 「账号或密码错」的结论；统一身份的 CAS 只能存着等下次用，存错密码要到掉线那天才发现。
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
        CasAutoAuth.tryAutoLoginIfEnabled(store.appContext, store)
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
            if (store.session.secrets.has(SecretStore.Scope.Edu) && EduAutoLogin.canAttempt(store)) return true
            return store.session.eduExpected && (hasCasTgc() || CasAutoAuth.canAttempt(store))
        }

        fun read(store: Store): AutoLoginUiState {
            val hasCreds = store.session.secrets.has(SecretStore.Scope.Edu) ||
                (
                    store.session.eduExpected &&
                        (store.session.secrets.has(SecretStore.Scope.Sso) || CasSso.hasTgc(CasSso.readIdsCookie()))
                    )
            return AutoLoginUiState(
                enabled = hasCreds,
                blockedReason = store.preference.eduAutoBlockedReason,
            )
        }
    }

    var onLoginSucceeded: () -> Unit = {}

    var onRefreshRequested: (silent: Boolean) -> Unit = {}

    var onSsoChanged: () -> Unit = {}

    private var retryJob: Job? = null

    private sealed interface RenewOutcome {
        data class Success(val cookie: String, val via: String) : RenewOutcome
        data class Failure(val message: String) : RenewOutcome
    }

    fun canAutoLogin(): Boolean = hasAutoLogin(store, hasCasTgc)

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
                store.session.startEduSession(session.cookie)
                gate.bump()
                EduAutoLogin.clear(store)
                _ui.update { read(store).copy(busy = false, error = null) }
                events.toast("教务账号密码已加密存本机，掉线会自动重登")
                onLoginSucceeded()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                val message = (e as? ApiException)?.message ?: e.message ?: "教务登录没成功"
                _ui.update { it.copy(busy = false, error = message) }
            }
        }
    }

    suspend fun autoLoginMissing() {
        if (!canAutoLogin() || store.session.cookie.isNotBlank()) return
        val gen = gate.current()
        CasSso.withEduRenewLock {
            if (!gate.isCurrent(gen) || store.session.cookie.isNotBlank()) return@withEduRenewLock
            when (val outcome = renewSession(gen)) {
                is RenewOutcome.Success -> {
                    if (!persistRenewal(gen, outcome.cookie)) return@withEduRenewLock
                    AuthLog.record("EduAuto", "autoLoginMissing ok via=${outcome.via}")
                    _ui.update { read(store).copy(error = null) }
                }
                is RenewOutcome.Failure -> {
                    if (!gate.isCurrent(gen)) return@withEduRenewLock
                    AuthLog.record("EduAuto", "autoLoginMissing failed msg=${outcome.message}")
                    _ui.update { read(store).copy(error = outcome.message) }
                }
            }
        }
    }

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
                when (val outcome = renewSession(gen)) {
                    is RenewOutcome.Success -> {
                        if (!persistRenewal(gen, outcome.cookie)) return@withEduRenewLock
                        AuthLog.record("EduAuto", "retry ok via=${outcome.via}")
                        _ui.update { read(store).copy(error = null) }
                        delay(80)
                        if (!gate.isCurrent(gen)) return@withEduRenewLock
                        onRefreshRequested(!report)
                    }
                    is RenewOutcome.Failure -> {
                        if (!gate.isCurrent(gen)) return@withEduRenewLock
                        AuthLog.record("EduAuto", "retry failed msg=${outcome.message}")
                        _ui.update { read(store).copy(error = outcome.message) }
                    }
                }
            }
        }
    }

    private suspend fun persistRenewal(gen: Int, cookie: String): Boolean {
        return try {
            withContext(ioDispatcher) {
                if (!gate.isCurrent(gen)) return@withContext false
                store.session.renewEduSession(cookie)
                true
            }
        } catch (e: IOException) {
            AuthLog.record("EduAuto", "save failed msg=${e.message}")
            if (gate.isCurrent(gen)) _ui.update { it.copy(error = "无法保存教务会话") }
            false
        }
    }

    private suspend fun renewSession(gen: Int): RenewOutcome {
        var jwError: String? = null
        if (store.session.secrets.has(SecretStore.Scope.Edu)) {
            val creds = loadEduCreds()
            if (creds != null) {
                try {
                    val session = EduAutoLogin.attempt(store, { gate.isCurrent(gen) }, creds) {
                        loginJw(it.account, it.password)
                    }
                    if (session != null) return RenewOutcome.Success(session.cookie, "jw-auth")
                    jwError = store.preference.eduAutoBlockedReason.takeIf { it.isNotBlank() }
                        ?.let(CasAutoAuth::blockedMessage)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AuthLog.record("EduAuto", "jw-auth failed msg=${e.message}")
                    jwError = (e as? ApiException)?.message ?: e.message ?: "教务自动登录失败"
                }
            }
        }
        if (gate.isCurrent(gen) && store.session.eduExpected &&
            (hasCasTgc() || store.session.secrets.has(SecretStore.Scope.Sso))
        ) {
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

    fun reset() {
        retryJob?.cancel()
        retryJob = null
        _ui.value = read(store)
    }

    fun reload() {
        _ui.update { read(store).copy(busy = it.busy, error = it.error) }
    }
}
