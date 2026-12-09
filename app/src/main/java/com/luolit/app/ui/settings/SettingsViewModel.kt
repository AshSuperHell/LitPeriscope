package com.luolit.app.ui.settings

import android.content.pm.PackageManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.core.data.sync.SyncItem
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

/**
 * 设置页的 ViewModel：把六条流合成一份 [SettingsUiState]，把页面意图转给各 controller。
 *
 * **不做任何业务判断**，「哪些行该出现」「副标题说什么」全在
 * `SettingsMapper`，那是纯函数，能在 JVM 单测里跑。
 *
 * ## 为什么账户那几项要自己算
 *
 * 「教务还活着吗」「统一身份还活着吗」不在任何一条现成的 UiState 里 ——
 * 它们分别是 `EduUiState` 的派生（phase + readOnly）和 `CardUiState.bound`。
 * 这两件事必须**分开**给界面：它们会各自单独过期，合成一句「已登录」就会掩盖
 * 「余额是三天前的」这个事实（这是本项目踩过最多次的状态坑）。
 *
 * ## 三个动作为什么走回调
 *
 * `logout()` / `fullLogout()` 要同时动所有块（清 cookie、清缓存、重置四五个
 * controller），实现还在外壳 `TaskViewModel` 里。`bindCard()` 要拉起一个 Activity，
 * 那是 `MainActivity` 的事。这里都不复制一份，而是由外面注进来。
 *
 * **登录请求必须和成绩页共用同一个计数器**：外壳曾经也有一份 `loginRequest`，
 * 设置页注的是外壳那份，而界面只监听 `gradesVm` 的 —— 点「重新登录」毫无反应也不报错。
 * 现在登录只有 `GradesViewModel.loginRequest` 一个来源，绑卡同理。
 */
class SettingsViewModel(
    private val container: AppContainer,
    private val versionName: String,
    private val onRequestLogin: () -> Unit,
    private val onBindCard: () -> Unit,
    private val onLogoutEdu: () -> Unit,
    private val onLogoutSso: () -> Unit,
    private val onFullLogout: () -> Unit,
    /**
     * 概览卡片排布：读的那条流由外壳 `TaskViewModel` 持有，写的那三个动作也归它。
     *
     * 不搬进 container 是因为概览页直接吃这条流、改完要立刻重组 ——
     * 多一层缓存就多一处不同步的机会（D1 就是这么坏的）。
     */
    private val overviewLayout: StateFlow<OverviewLayout>,
    private val overviewWriter: OverviewLayoutWriter,
    /** 标签栏页面显隐：读的那条流同样归外壳，写的两个动作也归它。 */
    private val pageLayout: StateFlow<PageLayout>,
    private val pageWriter: PageLayoutWriter,
) : ViewModel() {

    // `combine` 的重载最多 5 条流，而这里有九路（外观+排布 / 提醒+自动刷新 /
    // 网盘+更新+诊断 / 教务+校园卡+统一身份+教务凭证）。先各自打包，
    // 免得为了多几条流去用 vararg 版本，那个版本会丢类型。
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
        // 「登没登录」看**盘上还有没有凭证**，不看这次刷新成没成功。
        // 以前用 parts.card.bound / parts.edu.readOnly 推导：刷新失败或正在续期时
        // 这两个瞬态值会翻成 false，设置页就闪一下「统一身份失效」；
        // 其实 Cookie 还在，下一次刷新又好了 —— 正是用户看到的那种「点进点出又好了」。
        val session = container.store.session
        SettingsUiState(
            account = SettingsUiState.AccountUi(
                name = parts.edu.snapshot?.user?.name.orEmpty(),
                id = parts.edu.snapshot?.user?.id.orEmpty(),
                eduLoggedIn = session.loggedIn,
                cardLoggedIn = session.cardBound,
                expired = !session.loggedIn && session.sessionExpired,
                // 有卡号/余额留在盘上但会话已判失效：说的是「数字还在、但是旧的」，
                // 与「从没绑过」的下一步不同（一个是重绑，一个是首次绑定）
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
            // 版本号由这里补：controller 不碰 PackageManager（它跑在数据层，
            // 拿不到也不该拿 Activity 的东西），而诊断页要显示它。
            diagnostic = misc.diagnostic.copy(versionName = versionName),
            versionName = versionName,
            autoUpdateCheck = misc.autoUpdateCheck,
        )
    }

    /** 账户组那四路流的中间结构。`combine` 最多 5 个参数，四路得自己打包。 */
    private data class AccountParts(
        val edu: EduUiState,
        val card: CardUiState,
        val sso: AutoLoginUiState,
        val eduCred: AutoLoginUiState,
    )

    /** 外观与概览排布打包：两者都是「首页长什么样」。 */
    private data class LookParts(
        val appearance: AppearanceUiState,
        val overview: OverviewLayout,
        /** 标签栏显示哪些页 —— 与外观、概览同属「界面长什么样」。 */
        val pages: PageLayout,
    )

    /** 提醒与自动刷新打包，理由同上（外层已经 5 条）。 */
    private data class NotifyParts(
        val notify: NotifyUiState,
        val refresh: RefreshUiState,
    )

    /** 网盘 / 更新 / 诊断：三块互不相干，只为凑够 combine 的参数上限。 */
    private data class MiscParts(
        val dav: DavUiState,
        val update: UpdateUiState,
        val diagnostic: DiagnosticUiState,
        val autoUpdateCheck: Boolean,
    )

    val ui: StateFlow<SettingsUiState> =
        merged.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState(versionName = versionName))

    /** 页面用这一份当 [SettingsActions]。 */
    val actions: SettingsActions = object : SettingsActions {

        /* 外观 */
        override fun setThemeMode(mode: ThemeMode) = container.appearance.setThemeMode(mode)
        override fun setDynamicColor(on: Boolean) = container.appearance.setDynamicColor(on)

        override fun setThemeSeed(argb: Long) = container.appearance.setThemeSeed(argb)
        override fun setGlass(on: Boolean) = container.appearance.setGlass(on)
        override fun setNameMode(mode: NameMode) = container.appearance.setNameMode(mode)
        override fun setLauncherIcon(icon: LauncherIcon) = container.appearance.setLauncherIcon(icon)
        override fun editNickname(current: String) = Unit // 页面自己开 sheet
        override fun setNickname(value: String) = container.appearance.setNickname(value)

        /* 提醒 */
        override fun setClassReminder(on: Boolean) = container.notify.setClassReminder(on)
        override fun setPowerLowAlert(on: Boolean) = container.notify.setPowerLowAlert(on)
        override fun setCheckinReminder(on: Boolean) = container.notify.setCheckinReminder(on)
        override fun setKeepAlive(on: Boolean) = container.notify.setKeepAlive(on)
        override fun runProbeNow() = container.notify.runProbeNow()
        override fun refreshNotifyHealth() = container.notify.refreshHealth()
        override fun openNotificationSettings() = container.notify.openNotificationSettings()
        override fun openBatterySettings() = container.notify.openBatterySettings()
        override fun openExactAlarmSettings() = container.notify.openExactAlarmSettings()

        /* 自动刷新 */
        override fun setEduRefreshOn(on: Boolean) = container.refresh.setEduOn(on)
        override fun setEduRefreshMinutes(minutes: Int) = container.refresh.setEduMinutes(minutes)
        override fun setCardRefreshOn(on: Boolean) = container.refresh.setCardOn(on)
        override fun setCardRefreshMinutes(minutes: Int) = container.refresh.setCardMinutes(minutes)

        /* 概览卡片编排 */
        override fun moveOverviewSection(section: OverviewSection, up: Boolean) =
            overviewWriter.moveOverviewSection(section, up)

        override fun setOverviewSectionVisible(section: OverviewSection, visible: Boolean) =
            overviewWriter.setOverviewSectionVisible(section, visible)

        override fun resetOverview() = overviewWriter.resetOverview()

        /* 页面设置 */
        override fun setPageVisible(page: NavPage, visible: Boolean) =
            pageWriter.setPageVisible(page, visible)

        override fun resetPages() = pageWriter.resetPages()

        /* 诊断 */
        override fun openDiagnosticLog() = Unit // 页面自己开 sheet
        override fun copyDiagnosticLog() = container.diagnostic.copyToClipboard()
        override fun clearDiagnosticLog() = container.diagnostic.clear()
        override fun refreshDiagnostics() = container.diagnostic.refresh()

        /* 网盘 */
        override fun setDavPreset(preset: DavPreset) = container.dav.applyPreset(preset)
        override fun openDavEditor() = Unit // 页面自己开 sheet
        override fun setDavServer(value: String) = container.dav.setServer(value)
        override fun setDavDirectory(value: String) = container.dav.setDirectory(value)
        override fun setDavUser(value: String) = container.dav.setUser(value)
        override fun setDavPassword(value: String) = container.dav.setPassword(value)
        override fun setDavFile(value: String) = container.dav.setFile(value)
        override fun setDavAutoUpload(on: Boolean) = container.dav.setAutoUpload(on)
        override fun setSyncItem(item: com.luolit.app.core.data.sync.SyncItem, on: Boolean) =
            container.dav.setSyncItem(item, on)
        override fun toggleDavScopeExpanded() = container.dav.toggleScopeExpanded()
        override fun inspectRemote() = container.dav.inspectRemote()
        override fun dismissRemoteStats() = container.dav.dismissRemoteStats()
        override fun davTest() = container.dav.test()
        override fun davConfigDone() = container.dav.onConfigDone()
        override fun davUpload() = container.dav.upload()
        override fun davDownload() = container.dav.download()
        override fun davUseLocal() = container.dav.useLocal()
        override fun davUseRemote() = container.dav.useRemote()
        override fun davOpenMerge() = container.dav.openMerge()
        override fun davCancelPending() = container.dav.cancelPending()
        override fun davCloseMerge() = container.dav.closeMerge()
        override fun davMergeWithLocalPrefs() = container.dav.applyMerge(fromRemotePrefs = false)
        override fun davMergeWithRemotePrefs() = container.dav.applyMerge(fromRemotePrefs = true)

        /* 更新 */
        override fun checkUpdate() = container.update.check(versionName)
        override fun setAutoUpdateCheck(on: Boolean) = container.update.setAutoCheck(on)
        override fun downloadUpdate() = container.update.openDownload()
        override fun startUpdateDownload() = container.update.startDownload()
        override fun cancelUpdateDownload() = container.update.cancelDownload()
        override fun backgroundUpdateDownload() = container.update.backgroundDownload()
        override fun retryUpdateDownload() = container.update.retryDownload()
        override fun installUpdate() = container.update.installDownloaded()
        override fun openRepository() = container.update.openRepository()
        // 名单由页面自己弹，ViewModel 不参与
        override fun openDevelopers() = Unit
        override fun openLicenses() = Unit
        override fun dismissUpdate() = container.update.dismiss()

        /* 账户 */
        override fun requestLogin() = onRequestLogin()
        override fun bindCard() = onBindCard()
        override fun retrySsoAutoLogin() = container.campus.retryAutoLogin()

        override fun logoutEdu() = onLogoutEdu()
        override fun logoutSso() = onLogoutSso()
        override fun fullLogout() = onFullLogout()
    }

    companion object {

        /** 从 `PackageManager` 读版本号。读不到不该让整页崩，给空串。 */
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