package com.luolit.app.ui.settings

import android.content.pm.PackageManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.data.AppContainer
import com.luolit.app.feature.settings.SettingsActions
import com.luolit.app.feature.settings.SettingsUiState
import com.luolit.app.model.DavPreset
import com.luolit.app.model.NameMode
import com.luolit.app.model.ThemeMode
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
 * 那是 `MainActivity` 的事。这里都不复制一份，而是由外面注进来 ——
 * 等 M8 外壳拆掉、界面入口统一时再收拾。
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
    private val onLogout: () -> Unit,
    private val onFullLogout: () -> Unit,
) : ViewModel() {

    // `combine` 的重载最多 5 条流，而这里有六路（外观 / 提醒 / 网盘 / 更新 /
    // 教务+校园卡 / 统一身份凭证）。后两路都是「账户」这一组的，先并成一对，
    // 免得为了多一条流去用 vararg 版本 —— 那个版本会丢类型。
    private val merged = combine(
        container.appearance.ui,
        container.notify.ui,
        container.dav.ui,
        container.update.ui,
        combine(
            container.edu.ui,
            container.card.ui,
            container.sso.ui,
        ) { edu, card, sso -> Triple(edu, card, sso) },
    ) { appearance, notify, dav, update, accounts ->
        val (edu, card, sso) = accounts
        val snapshot = edu.snapshot
        SettingsUiState(
            account = SettingsUiState.AccountUi(
                name = snapshot?.user?.name.orEmpty(),
                id = snapshot?.user?.id.orEmpty(),
                eduLoggedIn = container.store.session.loggedIn && !edu.readOnly,
                cardLoggedIn = card.bound,
                expired = edu.everExpired,
                // 有卡号/余额留在盘上但会话已判失效：说的是「数字还在、但是旧的」，
                // 与「从没绑过」的下一步不同（一个是重绑，一个是首次绑定）
                cardExpired = !card.bound && card.hasBalance,
                readOnly = edu.readOnly,
                lastSyncAt = edu.lastSyncAt,
                sso = sso,
            ),
            appearance = appearance,
            notify = notify,
            dav = dav,
            update = update,
            versionName = versionName,
        )
    }

    val ui: StateFlow<SettingsUiState> =
        merged.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState(versionName = versionName))

    /** 页面用这一份当 [SettingsActions]。 */
    val actions: SettingsActions = object : SettingsActions {

        /* 外观 */
        override fun setThemeMode(mode: ThemeMode) = container.appearance.setThemeMode(mode)
        override fun setDynamicColor(on: Boolean) = container.appearance.setDynamicColor(on)
        override fun setNameMode(mode: NameMode) = container.appearance.setNameMode(mode)
        override fun editNickname(current: String) = Unit // 页面自己开 sheet
        override fun setNickname(value: String) = container.appearance.setNickname(value)

        /* 提醒 */
        override fun setClassReminder(on: Boolean) = container.notify.setClassReminder(on)
        override fun setPowerLowAlert(on: Boolean) = container.notify.setPowerLowAlert(on)
        override fun setCheckinReminder(on: Boolean) = container.notify.setCheckinReminder(on)
        override fun setKeepAlive(on: Boolean) = container.notify.setKeepAlive(on)
        override fun runProbeNow() = container.notify.runProbeNow()
        override fun refreshNotifyHealth() = container.notify.refreshHealth()

        /* 网盘 */
        override fun setDavPreset(preset: DavPreset) = container.dav.applyPreset(preset)
        override fun openDavEditor() = Unit // 页面自己开 sheet
        override fun setDavServer(value: String) = container.dav.setServer(value)
        override fun setDavDirectory(value: String) = container.dav.setDirectory(value)
        override fun setDavUser(value: String) = container.dav.setUser(value)
        override fun setDavPassword(value: String) = container.dav.setPassword(value)
        override fun setDavFile(value: String) = container.dav.setFile(value)
        override fun setDavAutoUpload(on: Boolean) = container.dav.setAutoUpload(on)
        override fun setDavAutoDownload(on: Boolean) = container.dav.setAutoDownload(on)
        override fun davTest() = container.dav.test()
        override fun davUpload() = container.dav.upload()
        override fun davDownload() = container.dav.download()
        override fun davConfirmImport() = container.dav.confirmImport()
        override fun davCancelImport() = container.dav.cancelPendingImport()
        override fun davDismissMessage() = container.dav.dismissMessage()

        /* 更新 */
        override fun checkUpdate() = container.update.check(versionName)
        override fun dismissUpdate() = container.update.dismiss()

        /* 账户 */
        override fun requestLogin() = onRequestLogin()
        override fun bindCard() = onBindCard()
        override fun openSsoCredentialEditor() = Unit // 页面自己开 sheet
        override fun saveSsoCredentials(account: String, password: String) =
            container.sso.save(account, password)

        override fun setSsoAutoLogin(on: Boolean) = container.sso.setAutoLogin(on)
        override fun clearSsoCredentials() = container.sso.clearCredentials()
        override fun logout() = onLogout()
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
            onRequestLogin: () -> Unit,
            onBindCard: () -> Unit,
            onLogout: () -> Unit,
            onFullLogout: () -> Unit,
        ) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
                container = container,
                versionName = versionOf(container),
                onRequestLogin = onRequestLogin,
                onBindCard = onBindCard,
                onLogout = onLogout,
                onFullLogout = onFullLogout,
            ) as T
        }
    }
}