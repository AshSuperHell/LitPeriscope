package com.luolit.app.ui.settings

import android.content.pm.PackageManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.data.AppContainer
import com.luolit.app.feature.overview.OverviewLayout
import com.luolit.app.feature.overview.OverviewSection
import com.luolit.app.feature.settings.OverviewLayoutWriter
import com.luolit.app.feature.settings.PageLayout
import com.luolit.app.feature.settings.PageLayoutWriter
import com.luolit.app.feature.settings.SettingsActions
import com.luolit.app.feature.settings.SettingsUiState
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.AutoLoginUiState
import com.luolit.app.model.CardUiState
import com.luolit.app.model.DavPreset
import com.luolit.app.model.DavUiState
import com.luolit.app.model.DiagnosticUiState
import com.luolit.app.model.EduUiState
import com.luolit.app.model.LauncherIcon
import com.luolit.app.model.NameMode
import com.luolit.app.model.NavPage
import com.luolit.app.model.NotifyUiState
import com.luolit.app.model.RefreshUiState
import com.luolit.app.model.ThemeMode
import com.luolit.app.model.UpdateUiState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class SettingsViewModel(
    private val container: AppContainer,
    private val versionName: String,
    private val onRequestLogin: () -> Unit,
    private val onBindCard: () -> Unit,
    private val onLogoutEdu: () -> Unit,
    private val onLogoutSso: () -> Unit,
    private val onFullLogout: () -> Unit,
    private val overviewLayout: StateFlow<OverviewLayout>,
    private val overviewWriter: OverviewLayoutWriter,
    private val pageLayout: StateFlow<PageLayout>,
    private val pageWriter: PageLayoutWriter,
) : ViewModel() {

    private val merged = combine(
        combine(container.appearance.ui, overviewLayout, pageLayout) { appearance, overview, pages ->
            LookParts(appearance, overview, pages)
        },
        combine(container.notify.ui, container.refresh.ui) { notify, refresh ->
            NotifyParts(notify, refresh)
        },
        combine(container.dav.ui, container.update.ui, container.diagnostic.ui, container.update.autoCheck) {
                dav, update, diagnostic, autoUpdateCheck ->
            MiscParts(dav, update, diagnostic, autoUpdateCheck)
        },
        combine(
            container.edu.ui,
            container.card.ui,
            container.sso.ui,
            container.eduAuth.ui,
        ) { edu, card, sso, eduCred -> AccountParts(edu, card, sso, eduCred) },
    ) { look, notifyParts, misc, parts ->
        val session = container.store.session
        SettingsUiState(
            account = SettingsUiState.AccountUi(
                name = parts.edu.snapshot?.user?.name.orEmpty(),
                id = parts.edu.snapshot?.user?.id.orEmpty(),
                eduLoggedIn = session.loggedIn,
                cardLoggedIn = session.cardBound,
                expired = !session.loggedIn && session.sessionExpired,
                cardExpired = !session.cardBound && parts.card.hasBalance,
                readOnly = parts.edu.readOnly,
                lastSyncAt = parts.edu.lastSyncAt,
                sso = parts.sso,
                edu = parts.eduCred,
            ),
            appearance = look.appearance,
            overview = look.overview,
            pages = look.pages,
            notify = notifyParts.notify,
            refresh = notifyParts.refresh,
            dav = misc.dav,
            update = misc.update,
            diagnostic = misc.diagnostic.copy(versionName = versionName),
            versionName = versionName,
            autoUpdateCheck = misc.autoUpdateCheck,
        )
    }

    private data class AccountParts(
        val edu: EduUiState,
        val card: CardUiState,
        val sso: AutoLoginUiState,
        val eduCred: AutoLoginUiState,
    )

    private data class LookParts(
        val appearance: AppearanceUiState,
        val overview: OverviewLayout,
        val pages: PageLayout,
    )

    private data class NotifyParts(
        val notify: NotifyUiState,
        val refresh: RefreshUiState,
    )

    private data class MiscParts(
        val dav: DavUiState,
        val update: UpdateUiState,
        val diagnostic: DiagnosticUiState,
        val autoUpdateCheck: Boolean,
    )

    val ui: StateFlow<SettingsUiState> =
        merged.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState(versionName = versionName))

    val actions: SettingsActions = object : SettingsActions {

        override fun setThemeMode(mode: ThemeMode) = container.appearance.setThemeMode(mode)
        override fun setDynamicColor(on: Boolean) = container.appearance.setDynamicColor(on)

        override fun setThemeSeed(argb: Long) = container.appearance.setThemeSeed(argb)
        override fun setGlass(on: Boolean) = container.appearance.setGlass(on)
        override fun setNameMode(mode: NameMode) = container.appearance.setNameMode(mode)
        override fun setLauncherIcon(icon: LauncherIcon) = container.appearance.setLauncherIcon(icon)
        override fun editNickname(current: String) = Unit
        override fun setNickname(value: String) = container.appearance.setNickname(value)

        override fun setClassReminder(on: Boolean) = container.notify.setClassReminder(on)
        override fun setPowerLowAlert(on: Boolean) = container.notify.setPowerLowAlert(on)
        override fun setCheckinReminder(on: Boolean) = container.notify.setCheckinReminder(on)
        override fun setKeepAlive(on: Boolean) = container.notify.setKeepAlive(on)
        override fun runProbeNow() = container.notify.runProbeNow()
        override fun refreshNotifyHealth() = container.notify.refreshHealth()
        override fun openNotificationSettings() = container.notify.openNotificationSettings()
        override fun openBatterySettings() = container.notify.openBatterySettings()
        override fun openExactAlarmSettings() = container.notify.openExactAlarmSettings()
        override fun openBackgroundPowerSettings() = container.notify.openBackgroundPowerSettings()

        override fun setEduRefreshOn(on: Boolean) = container.refresh.setEduOn(on)
        override fun setEduRefreshMinutes(minutes: Int) = container.refresh.setEduMinutes(minutes)
        override fun setCardRefreshOn(on: Boolean) = container.refresh.setCardOn(on)
        override fun setCardRefreshMinutes(minutes: Int) = container.refresh.setCardMinutes(minutes)

        override fun moveOverviewSection(section: OverviewSection, up: Boolean) =
            overviewWriter.moveOverviewSection(section, up)

        override fun setOverviewSectionVisible(section: OverviewSection, visible: Boolean) =
            overviewWriter.setOverviewSectionVisible(section, visible)

        override fun resetOverview() = overviewWriter.resetOverview()

        override fun setPageVisible(page: NavPage, visible: Boolean) =
            pageWriter.setPageVisible(page, visible)

        override fun resetPages() = pageWriter.resetPages()

        override fun openDiagnosticLog() = Unit
        override fun copyDiagnosticLog() = container.diagnostic.copyToClipboard()
        override fun clearDiagnosticLog() = container.diagnostic.clear()
        override fun refreshDiagnostics() = container.diagnostic.refresh()

        override fun setDavPreset(preset: DavPreset) = container.dav.applyPreset(preset)
        override fun openDavEditor() = Unit
        override fun setDavServer(value: String) = container.dav.setServer(value)
        override fun setDavDirectory(value: String) = container.dav.setDirectory(value)
        override fun setDavUser(value: String) = container.dav.setUser(value)
        override fun setDavPassword(value: String) = container.dav.setPassword(value)
        override fun setDavAutoUpload(on: Boolean) = container.dav.setAutoSync(on)
        override fun inspectRemote() = container.dav.inspectRemote()
        override fun dismissRemoteStats() = container.dav.dismissRemoteStats()
        override fun davTest() = container.dav.test()
        override fun davSync() = container.dav.sync()

        override fun checkUpdate() = container.update.check(versionName)
        override fun setAutoUpdateCheck(on: Boolean) = container.update.setAutoCheck(on)
        override fun downloadUpdate() = container.update.openDownload()
        override fun startUpdateDownload() = container.update.startDownload()
        override fun cancelUpdateDownload() = container.update.cancelDownload()
        override fun backgroundUpdateDownload() = container.update.backgroundDownload()
        override fun retryUpdateDownload() = container.update.retryDownload()
        override fun installUpdate() = container.update.installDownloaded()
        override fun openRepository() = container.update.openRepository()
        override fun openDevelopers() = Unit
        override fun openLicenses() = Unit
        override fun openAnnouncement() = Unit
        override fun dismissUpdate() = container.update.dismiss()

        override fun requestLogin() = onRequestLogin()
        override fun bindCard() = onBindCard()
        override fun retrySsoAutoLogin() = container.campus.retryAutoLogin()

        override fun logoutEdu() = onLogoutEdu()
        override fun logoutSso() = onLogoutSso()
        override fun fullLogout() = onFullLogout()
    }

    companion object {

        fun versionOf(container: AppContainer): String = runCatching {
            val pm = container.store.appContext.packageManager
            pm.getPackageInfo(container.store.appContext.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")

        fun factory(
            container: AppContainer,
            overviewLayout: StateFlow<OverviewLayout>,
            overviewWriter: OverviewLayoutWriter,
            pageLayout: StateFlow<PageLayout>,
            pageWriter: PageLayoutWriter,
            onRequestLogin: () -> Unit,
            onBindCard: () -> Unit,
            onLogoutEdu: () -> Unit,
            onLogoutSso: () -> Unit,
            onFullLogout: () -> Unit,
        ) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
                container = container,
                versionName = versionOf(container),
                onRequestLogin = onRequestLogin,
                onBindCard = onBindCard,
                onLogoutEdu = onLogoutEdu,
                onLogoutSso = onLogoutSso,
                onFullLogout = onFullLogout,
                overviewLayout = overviewLayout,
                overviewWriter = overviewWriter,
                pageLayout = pageLayout,
                pageWriter = pageWriter,
            ) as T
        }
    }
}
