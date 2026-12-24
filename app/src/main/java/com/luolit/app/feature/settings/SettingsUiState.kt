package com.luolit.app.feature.settings

import com.luolit.app.feature.overview.OverviewLayout
import com.luolit.app.feature.overview.OverviewSection
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.AutoLoginUiState
import com.luolit.app.model.DavPreset
import com.luolit.app.model.DavUiState
import com.luolit.app.model.DiagnosticUiState
import com.luolit.app.model.LauncherIcon
import com.luolit.app.model.NameMode
import com.luolit.app.model.NavPage
import com.luolit.app.model.NotifyUiState
import com.luolit.app.model.RefreshUiState
import com.luolit.app.model.ThemeMode
import com.luolit.app.model.UpdateUiState

data class SettingsUiState(
    val account: AccountUi = AccountUi(),
    val appearance: AppearanceUiState = AppearanceUiState(),
    val overview: OverviewLayout = OverviewLayout.Default,
    val pages: PageLayout = PageLayout.Default,
    val notify: NotifyUiState = NotifyUiState(),
    val refresh: RefreshUiState = RefreshUiState(),
    val dav: DavUiState = DavUiState(),
    val update: UpdateUiState = UpdateUiState.Idle,
    val diagnostic: DiagnosticUiState = DiagnosticUiState(),
    val versionName: String = "",
    val autoUpdateCheck: Boolean = false,
) {
    data class AccountUi(
        val name: String = "",
        val id: String = "",
        val eduLoggedIn: Boolean = false,
        val cardLoggedIn: Boolean = false,
        val expired: Boolean = false,
        //这一项必须单独说，见 cardLoggedIn。
        val cardExpired: Boolean = false,
        val readOnly: Boolean = false,
        val lastSyncAt: Long = 0L,
        //它补的正是保活覆盖不到的那一档：TGC 有 8 小时绝对上限，探针换票延长不了，隔天打开必定失效，那时只有重新输密码。
        val sso: AutoLoginUiState = AutoLoginUiState(),
        val edu: AutoLoginUiState = AutoLoginUiState(),
    ) {
        val anyLoggedIn: Boolean get() = eduLoggedIn || cardLoggedIn
    }
}

//label 同时用作首页入口的标题和分组页的标题栏，避免两处写法走散。
enum class SettingsPage(val key: String, val label: String) {
    Account("account", "账户"),
    Appearance("appearance", "外观"),
    Overview("overview", "概览卡片"),
    //概览与课表不可关，标签栏不会出现「一页都不剩」。
    Pages("pages", "页面设置"),
    Notify("notify", "提醒"),
    Refresh("refresh", "自动刷新"),
    Dav("dav", "WebDAV 配置"),
    About("about", "关于"),
    Diagnostic("diagnostic", "诊断"),
    ;

    companion object {
        fun of(key: String?): SettingsPage? =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) }
    }
}

enum class StatusDot { Ok, Expired, Missing }

sealed interface SettingsRowUi {
    val key: String
    val title: String
    val subtitle: String?

    //onChange 为空表示当前不可改（比如缺系统权限时先置灰）。
    data class Toggle(
        override val key: String,
        override val title: String,
        override val subtitle: String? = null,
        val checked: Boolean,
        val onChange: ((Boolean) -> Unit)? = null,
    ) : SettingsRowUi

    data class Action(
        override val key: String,
        override val title: String,
        override val subtitle: String? = null,
        val value: String? = null,
        val statusDots: List<StatusDot> = emptyList(),
        val destructive: Boolean = false,
        val onClick: () -> Unit,
    ) : SettingsRowUi

    data class Sortable(
        override val key: String,
        override val title: String,
        override val subtitle: String? = null,
        val visible: Boolean,
        //最后一张可见的卡不能藏，界面要说明，不能只是「点了不动」。
        val canHide: Boolean,
        val canUp: Boolean,
        val canDown: Boolean,
        val onToggle: (Boolean) -> Unit,
        val onMove: (Boolean) -> Unit,
    ) : SettingsRowUi

    data class Choice(
        override val key: String,
        override val title: String,
        override val subtitle: String? = null,
        val value: String? = null,
        val options: List<Option>,
    ) : SettingsRowUi {
        data class Option(val label: String, val selected: Boolean, val onSelect: () -> Unit)
    }

    data class Info(
        override val key: String,
        override val title: String,
        override val subtitle: String? = null,
        val value: String? = null,
    ) : SettingsRowUi
}

data class SettingsSectionUi(
    val key: String,
    val header: String?,
    val rows: List<SettingsRowUi>,
    val footer: String? = null,
)

interface SettingsActions {
    fun setThemeMode(mode: ThemeMode)
    fun setDynamicColor(on: Boolean)
    fun setThemeSeed(argb: Long)
    fun setGlass(on: Boolean)
    fun setNameMode(mode: NameMode)
    fun setLauncherIcon(icon: LauncherIcon)

    fun editNickname(current: String)
    fun setNickname(value: String)
    fun setClassReminder(on: Boolean)
    fun setPowerLowAlert(on: Boolean)
    fun setCheckinReminder(on: Boolean)
    fun setKeepAlive(on: Boolean)
    fun runProbeNow()
    fun refreshNotifyHealth()

    fun openNotificationSettings()
    fun openBatterySettings()
    fun openExactAlarmSettings()
    fun openBackgroundPowerSettings()

    fun setEduRefreshOn(on: Boolean)
    fun setEduRefreshMinutes(minutes: Int)
    fun setCardRefreshOn(on: Boolean)
    fun setCardRefreshMinutes(minutes: Int)
    fun setDavPreset(preset: DavPreset)

    fun moveOverviewSection(section: OverviewSection, up: Boolean)
    fun setOverviewSectionVisible(section: OverviewSection, visible: Boolean)
    fun resetOverview()

    fun setPageVisible(page: NavPage, visible: Boolean)
    fun resetPages()

    fun openDiagnosticLog()
    fun copyDiagnosticLog()
    fun clearDiagnosticLog()
    fun refreshDiagnostics()

    fun openDavEditor()
    fun setDavServer(value: String)
    fun setDavDirectory(value: String)
    fun setDavUser(value: String)
    fun setDavPassword(value: String)
    fun setDavAutoUpload(on: Boolean)
    fun inspectRemote()
    fun dismissRemoteStats()
    fun davTest()
    fun davSync()
    fun checkUpdate()
    fun setAutoUpdateCheck(on: Boolean)
    fun downloadUpdate()
    fun startUpdateDownload()
    fun cancelUpdateDownload()
    fun backgroundUpdateDownload()
    fun retryUpdateDownload()
    fun installUpdate()
    fun openRepository()
    fun openDevelopers()
    fun openLicenses()
    fun openAnnouncement()
    fun dismissUpdate()
    fun requestLogin()

    //合成一个「登录」按钮的话，用户会以为登一次两个都有了，而实际上余额卡会不会刷新，取决于这个单独的绑定动作。
    fun bindCard()

    //手动重试自动登录：被动态码熔断后 canAttempt 会一直 false，没按钮用户只能重新存凭证。
    fun retrySsoAutoLogin()

    fun logoutEdu()

    fun logoutSso()

    fun fullLogout()
}

interface OverviewLayoutWriter {
    fun moveOverviewSection(section: OverviewSection, up: Boolean)
    fun setOverviewSectionVisible(section: OverviewSection, visible: Boolean)
    fun resetOverview()
}

interface PageLayoutWriter {
    fun setPageVisible(page: NavPage, visible: Boolean)
    fun resetPages()
}
