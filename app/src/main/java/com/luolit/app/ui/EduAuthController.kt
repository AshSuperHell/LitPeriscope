package com.luolit.app.ui

import com.luolit.app.core.data.jw.CaptchaSolver
import com.luolit.app.core.data.jw.JwAuth
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.CaptchaOcr
import com.luolit.app.data.Store
import com.luolit.app.model.AutoLoginUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 教务自动登录管理器：保存凭证、静默 OCR 补登与失效后重登。
 */
internal class EduAuthController(
    private val store: Store,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<UiState>,
    private val sessionGen: () -> Int,
    private val onBumpGeneration: () -> Unit,
    private val onRefresh: (Boolean) -> Unit,
) {

    private var eduAutoJob: Job? = null

    /** 验证码识别依赖 ONNX 与模型 assets，留在 app 侧；数据层只认 [CaptchaSolver] 这个口子。 */
    private fun captchaSolver(): CaptchaSolver = CaptchaSolver { jpeg ->
        CaptchaOcr.recognize(store.appContext, jpeg)
    }

    fun saveAuto(account: String, password: String) {
        val user = account.trim()
        if (user.isEmpty() || password.isEmpty()) {
            state.update { it.copy(eduAuto = it.eduAuto.copy(error = "学号和密码都要填")) }
            return
        }
        if (state.value.eduAuto.busy) return
        val gen = sessionGen()
        state.update { it.copy(eduAuto = it.eduAuto.copy(busy = true, error = null)) }
        scope.launch {
            try {
                val session = withContext(Dispatchers.IO) {
                    JwAuth.login(user, password, captchaSolver())
                }
                if (gen != sessionGen()) return@launch
                val saved = withContext(Dispatchers.IO) {
                    store.session.secrets.remember(SecretStore.Scope.Edu, user, password)
                }
                if (!saved) {
                    state.update {
                        it.copy(
                            eduAuto = it.eduAuto.copy(
                                busy = false,
                                error = "登录成功，但这台机器存不了密码",
                            ),
                        )
                    }
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    store.session.cookie = session.cookie
                    store.session.sessionExpired = false
                    store.clearData()
                }
                onBumpGeneration()
                state.update {
                    it.copy(
                        phase = Phase.Loading,
                        snapshot = null,
                        readOnly = false,
                        everExpired = false,
                        eduAuto = it.eduAuto.copy(enabled = true, busy = false, error = null),
                        toast = "教务自动登录已开启",
                    )
                }
                onRefresh(true)
            } catch (e: Exception) {
                if (gen != sessionGen()) return@launch
                val message = (e as? ApiException)?.message ?: e.message ?: "教务自动登录没成功"
                state.update {
                    it.copy(eduAuto = it.eduAuto.copy(busy = false, error = message))
                }
            }
        }
    }

    fun saveLocalOnly(account: String, password: String) {
        val user = account.trim()
        if (user.isEmpty() || password.isEmpty()) {
            state.update { it.copy(eduAuto = it.eduAuto.copy(error = "学号和密码都要填")) }
            return
        }
        if (state.value.eduAuto.busy) return
        val gen = sessionGen()
        state.update { it.copy(eduAuto = it.eduAuto.copy(busy = true, error = null)) }
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                store.session.secrets.remember(SecretStore.Scope.Edu, user, password)
            }
            if (gen != sessionGen()) return@launch
            if (!saved) {
                state.update {
                    it.copy(eduAuto = it.eduAuto.copy(busy = false, error = "这台机器存不了本地加密凭证"))
                }
            } else {
                state.update {
                    it.copy(
                        eduAuto = AutoLoginUiState(enabled = true, busy = false, error = null),
                        toast = "教务账号密码已加密存本机（不上传）",
                    )
                }
            }
        }
    }

    fun disableAuto() {
        scope.launch(Dispatchers.IO) { store.session.secrets.forget(SecretStore.Scope.Edu) }
        state.update {
            it.copy(
                eduAuto = it.eduAuto.copy(enabled = false, error = null),
                toast = "已关闭教务自动登录",
            )
        }
    }

    suspend fun autoLoginMissing() {
        val credsEdu = if (store.session.cookie.isBlank() && store.session.sessionExpired) {
            withContext(Dispatchers.IO) { store.session.secrets.load(SecretStore.Scope.Edu) }
        } else {
            null
        }
        if (credsEdu != null) {
            try {
                val session = withContext(Dispatchers.IO) {
                    JwAuth.login(credsEdu.account, credsEdu.password, captchaSolver())
                }
                withContext(Dispatchers.IO) {
                    store.session.cookie = session.cookie
                    store.session.sessionExpired = false
                }
                state.update { it.copy(eduAuto = it.eduAuto.copy(error = null)) }
            } catch (e: Exception) {
                val message = (e as? ApiException)?.message ?: "教务自动登录失败"
                state.update { it.copy(eduAuto = it.eduAuto.copy(error = message)) }
            }
        }
    }

    fun retryWithAuto(report: Boolean = false) {
        if (eduAutoJob?.isActive == true) return
        val gen = sessionGen()
        eduAutoJob = scope.launch {
            val creds = withContext(Dispatchers.IO) { store.session.secrets.load(SecretStore.Scope.Edu) } ?: return@launch
            try {
                val session = withContext(Dispatchers.IO) {
                    JwAuth.login(creds.account, creds.password, captchaSolver())
                }
                if (gen != sessionGen()) return@launch
                withContext(Dispatchers.IO) {
                    store.session.cookie = session.cookie
                    store.session.sessionExpired = false
                }
                state.update { it.copy(eduAuto = it.eduAuto.copy(error = null)) }
                delay(80)
                if (gen != sessionGen()) return@launch
                onRefresh(!report)
            } catch (e: Exception) {
                if (gen != sessionGen()) return@launch
                val message = (e as? ApiException)?.message ?: "教务自动登录失败"
                state.update { it.copy(eduAuto = it.eduAuto.copy(error = message)) }
            }
        }
    }
}

