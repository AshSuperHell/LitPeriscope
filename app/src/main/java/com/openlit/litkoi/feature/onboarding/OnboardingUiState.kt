package com.openlit.litkoi.feature.onboarding

import com.openlit.litkoi.model.AppearanceUiState
import com.openlit.litkoi.model.DavPreset
import com.openlit.litkoi.model.DavUiState
import com.openlit.litkoi.model.NotifyUiState
import com.openlit.litkoi.model.ThemeMode

enum class OnboardingStep(val index: Int) {
    Welcome(0),
    Privacy(1),
    Accounts(2),
    KeepAlive(3),
    Appearance(4),
    ;

    companion object {
        fun of(index: Int): OnboardingStep = entries.getOrElse(index.coerceIn(0, entries.lastIndex)) { Welcome }
    }
}

enum class OnboardingCloudStatus {
    NotConnected,
    Connected,
    Skipped,
}

data class OnboardingUiState(
    val completed: Boolean = true,
    val step: OnboardingStep = OnboardingStep.Welcome,
    val unifiedLoggedIn: Boolean = false,
    val cloudStatus: OnboardingCloudStatus = OnboardingCloudStatus.NotConnected,
    val dav: DavUiState = DavUiState(),
    val notify: NotifyUiState = NotifyUiState(),
    val appearance: AppearanceUiState = AppearanceUiState(),
) {
    val canProceed: Boolean
        get() = true
}

interface OnboardingActions {
    fun next()
    fun back()
    fun complete()

    fun loginUnified()
    fun skipCloud()

    fun setDavPreset(preset: DavPreset)
    fun setDavServer(value: String)
    fun setDavDirectory(value: String)
    fun setDavUser(value: String)
    fun setDavPassword(value: String)
    fun testDav()

    fun setKeepAlive(on: Boolean)
    fun setCheckinReminder(on: Boolean)
    fun openNotificationSettings()
    fun openBatterySettings()
    fun openExactAlarmSettings()
    fun openBackgroundPowerSettings()
    fun refreshNotifyHealth()

    fun setThemeMode(mode: ThemeMode)
    fun setDynamicColor(on: Boolean)
    fun setThemeSeed(argb: Long)
    fun setGlass(on: Boolean)
}
