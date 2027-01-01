package com.openlit.litkoi.data.edu

import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.core.data.net.ApiException
import com.openlit.litkoi.core.data.security.SecretStore
import com.openlit.litkoi.data.AppEvents
import com.openlit.litkoi.data.CasAutoAuth
import com.openlit.litkoi.data.CasSso
import com.openlit.litkoi.data.EduWebSession
import com.openlit.litkoi.data.SessionGate
import com.openlit.litkoi.data.Store
import com.openlit.litkoi.model.AutoLoginUiState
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

//教务统一走学校 CAS：存一次统一身份凭证，教务会话失效时由这里换票续期。
class EduAuthController internal constructor(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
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
        ): Boolean = store.session.eduExpected && (hasCasTgc() || CasAutoAuth.canAttempt(store))

        fun read(store: Store): AutoLoginUiState {
            val hasCreds = store.session.eduExpected &&
                (store.session.secrets.has(SecretStore.Scope.Sso) || CasSso.hasTgc(CasSso.readIdsCookie()))
            return AutoLoginUiState(
                enabled = hasCreds,
                blockedReason = store.preference.ssoAutoBlockedReason,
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
        if (!gate.isCurrent(gen) || !store.session.eduExpected ||
            !(hasCasTgc() || store.session.secrets.has(SecretStore.Scope.Sso))
        ) {
            return RenewOutcome.Failure("教务自动登录失败")
        }
        var candidate = if (hasCasTgc()) obtainCasEduSession() else null
        var viaAuto = false
        if (candidate.isNullOrBlank()) {
            val casRes = tryCasAutoLogin()
            onSsoChanged()
            when (casRes) {
                is CasAutoAuth.Result.Success -> {
                    candidate = obtainCasEduSession()?.takeIf { it.isNotBlank() }
                        ?: casRes.session.edu.takeIf { it.isNotBlank() }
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
                    return RenewOutcome.Failure(casRes.reason)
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
        return RenewOutcome.Failure("教务自动登录未获取到会话")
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
