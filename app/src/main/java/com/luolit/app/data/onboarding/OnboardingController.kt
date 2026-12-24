package com.luolit.app.data.onboarding

import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class OnboardingProgress(
    val completed: Boolean,
    val step: Int,
    val cloudSkipped: Boolean,
)

class OnboardingController(
    private val store: Store,
) {

    private val _ui = MutableStateFlow(resolveInitial(store))
    val ui: StateFlow<OnboardingProgress> = _ui.asStateFlow()

    fun goToStep(step: Int) {
        if (_ui.value.completed) return
        val clamped = step.coerceIn(FIRST_STEP, LAST_STEP)
        if (clamped == _ui.value.step) return
        store.preference.saveOnboardingProgress(
            state = STATE_ACTIVE,
            step = clamped,
            cloudSkipped = _ui.value.cloudSkipped,
        )
        _ui.update { it.copy(step = clamped) }
    }

    fun next() {
        if (_ui.value.completed) return
        if (_ui.value.step >= LAST_STEP) {
            complete()
        } else {
            goToStep(_ui.value.step + 1)
        }
    }

    fun back() {
        if (_ui.value.completed || _ui.value.step <= FIRST_STEP) return
        goToStep(_ui.value.step - 1)
    }

    fun skipCloud() {
        if (_ui.value.completed) return
        store.preference.saveOnboardingProgress(
            state = STATE_ACTIVE,
            step = _ui.value.step,
            cloudSkipped = true,
        )
        _ui.update { it.copy(cloudSkipped = true) }
    }

    fun clearCloudSkip() {
        if (_ui.value.completed || !_ui.value.cloudSkipped) return
        store.preference.saveOnboardingProgress(
            state = STATE_ACTIVE,
            step = _ui.value.step,
            cloudSkipped = false,
        )
        _ui.update { it.copy(cloudSkipped = false) }
    }

    fun complete() {
        if (_ui.value.completed) return
        store.preference.saveOnboardingProgress(
            state = STATE_DONE,
            step = LAST_STEP,
            cloudSkipped = _ui.value.cloudSkipped,
        )
        _ui.update { it.copy(completed = true, step = LAST_STEP) }
    }

    companion object {
        const val STATE_ACTIVE = "active"
        const val STATE_DONE = "done"
        const val FIRST_STEP = 0
        const val LAST_STEP = 4

        //不读取 themeMode 和 resolvedDark，它们启动时会被写默认值；只看真实用户记录和 prefAt。
        internal fun hasLegacyUsageRecord(store: Store): Boolean {
            val session = store.session
            val pref = store.preference
            return store.readSnapshot() != null ||
                store.dataAt > 0L ||
                store.readManualExams().isNotEmpty() ||
                session.loggedIn ||
                session.sessionExpired ||
                session.userId.isNotBlank() ||
                session.userName.isNotBlank() ||
                session.cardBound ||
                session.cardEverBound ||
                session.zhydBound ||
                store.cardAt > 0L ||
                store.powerAt > 0L ||
                store.bathLastAt > 0L ||
                store.checkinLastAt > 0L ||
                session.secrets.has(SecretStore.Scope.Edu) ||
                session.secrets.has(SecretStore.Scope.Sso) ||
                pref.davUser.isNotBlank() ||
                pref.davHasPassword ||
                pref.davLastSyncAt > 0L ||
                pref.prefAt > 0L ||
                pref.legacyTheme != null
        }

        private fun resolveInitial(store: Store): OnboardingProgress {
            val pref = store.preference
            return when (pref.onboardingState) {
                STATE_DONE -> OnboardingProgress(
                    completed = true,
                    step = LAST_STEP,
                    cloudSkipped = pref.onboardingCloudSkipped,
                )

                STATE_ACTIVE -> OnboardingProgress(
                    completed = false,
                    step = pref.onboardingStep.coerceIn(FIRST_STEP, LAST_STEP),
                    cloudSkipped = pref.onboardingCloudSkipped,
                )

                else -> {
                    if (hasLegacyUsageRecord(store)) {
                        pref.saveOnboardingProgress(
                            state = STATE_DONE,
                            step = LAST_STEP,
                            cloudSkipped = false,
                        )
                        OnboardingProgress(completed = true, step = LAST_STEP, cloudSkipped = false)
                    } else {
                        pref.saveOnboardingProgress(
                            state = STATE_ACTIVE,
                            step = FIRST_STEP,
                            cloudSkipped = false,
                        )
                        OnboardingProgress(completed = false, step = FIRST_STEP, cloudSkipped = false)
                    }
                }
            }
        }
    }
}
