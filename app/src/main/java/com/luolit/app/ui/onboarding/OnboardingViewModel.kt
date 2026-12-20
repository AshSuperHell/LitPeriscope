package com.luolit.app.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.data.AppContainer
import com.luolit.app.feature.onboarding.OnboardingActions
import com.luolit.app.feature.onboarding.OnboardingCloudStatus
import com.luolit.app.feature.onboarding.OnboardingStep
import com.luolit.app.feature.onboarding.OnboardingUiState
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.DavPreset
import com.luolit.app.model.DavUiState
import com.luolit.app.model.NotifyUiState
import com.luolit.app.model.ThemeMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * 首次使用引导的 ViewModel：把引导进度、两个校园账号状态、坚果云与外观合成单一流。
 *
 * 复用现有所有业务控制器（`edu` / `card` / `dav` / `appearance`），不另起第二套登录或主题逻辑。
 */
class OnboardingViewModel(
    private val container: AppContainer,
    private val onRequestLogin: () -> Unit,
    private val onBindCard: () -> Unit,
) : ViewModel() {

    private val initial = buildUiState()

    // combine 最多 5 条流，先把配置类状态打包后再与进度和账号流合并
    private val prefsFlow = combine(
        container.dav.ui,
        container.notify.ui,
        container.appearance.ui,
    ) { dav, notify, appearance ->
        OnboardingPrefs(dav = dav, notify = notify, appearance = appearance)
    }

    val ui: StateFlow<OnboardingUiState> = combine(
        container.onboarding.ui,
        container.edu.ui,
        container.card.ui,
        prefsFlow,
    ) { progress, _, _, prefs ->
        val dav = prefs.dav
        val session = container.store.session
        val cloudConnected = dav.configured && (dav.tested == true || dav.lastAt > 0L)
        if (cloudConnected && progress.cloudSkipped) {
            container.onboarding.clearCloudSkip()
        }
        val cloudStatus = when {
            cloudConnected -> OnboardingCloudStatus.Connected
            progress.cloudSkipped -> OnboardingCloudStatus.Skipped
            else -> OnboardingCloudStatus.NotConnected
        }
        OnboardingUiState(
            completed = progress.completed,
            step = OnboardingStep.of(progress.step),
            eduLoggedIn = session.loggedIn,
            ssoLoggedIn = session.cardBound,
            cloudStatus = cloudStatus,
            dav = dav,
            notify = prefs.notify,
            appearance = prefs.appearance,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = initial,
    )

    val actions: OnboardingActions = object : OnboardingActions {
        override fun next() {
            if (!ui.value.canProceed) return
            container.onboarding.next()
        }
        override fun back() = container.onboarding.back()
        override fun complete() = container.onboarding.complete()

        override fun loginEdu() = onRequestLogin()
        override fun loginSso() = onBindCard()
        override fun skipCloud() = container.onboarding.skipCloud()

        override fun setDavPreset(preset: DavPreset) = container.dav.applyPreset(preset)
        override fun setDavServer(value: String) = container.dav.setServer(value)
        override fun setDavDirectory(value: String) = container.dav.setDirectory(value)
        override fun setDavUser(value: String) = container.dav.setUser(value)
        override fun setDavPassword(value: String) = container.dav.setPassword(value)
        override fun testDav() = container.dav.test()

        override fun setKeepAlive(on: Boolean) = container.notify.setKeepAlive(on)
        override fun setCheckinReminder(on: Boolean) = container.notify.setCheckinReminder(on)
        override fun openNotificationSettings() = container.notify.openNotificationSettings()
        override fun openBatterySettings() = container.notify.openBatterySettings()
        override fun openExactAlarmSettings() = container.notify.openExactAlarmSettings()
        override fun openBackgroundPowerSettings() = container.notify.openBackgroundPowerSettings()
        override fun refreshNotifyHealth() = container.notify.refreshHealth()

        override fun setThemeMode(mode: ThemeMode) = container.appearance.setThemeMode(mode)
        override fun setDynamicColor(on: Boolean) = container.appearance.setDynamicColor(on)
        override fun setThemeSeed(argb: Long) = container.appearance.setThemeSeed(argb)
        override fun setGlass(on: Boolean) = container.appearance.setGlass(on)
    }

    private fun buildUiState(): OnboardingUiState {
        val progress = container.onboarding.ui.value
        val dav = container.dav.ui.value
        val session = container.store.session
        val cloudStatus = when {
            dav.configured && (dav.tested == true || dav.lastAt > 0L) -> OnboardingCloudStatus.Connected
            progress.cloudSkipped -> OnboardingCloudStatus.Skipped
            else -> OnboardingCloudStatus.NotConnected
        }
        return OnboardingUiState(
            completed = progress.completed,
            step = OnboardingStep.of(progress.step),
            eduLoggedIn = session.loggedIn,
            ssoLoggedIn = session.cardBound,
            cloudStatus = cloudStatus,
            dav = dav,
            notify = container.notify.ui.value,
            appearance = container.appearance.ui.value,
        )
    }

    private data class OnboardingPrefs(
        val dav: DavUiState,
        val notify: NotifyUiState,
        val appearance: AppearanceUiState,
    )

    companion object {
        fun factory(
            container: AppContainer,
            onRequestLogin: () -> Unit,
            onBindCard: () -> Unit,
        ) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                OnboardingViewModel(container, onRequestLogin, onBindCard) as T
        }
    }
}
