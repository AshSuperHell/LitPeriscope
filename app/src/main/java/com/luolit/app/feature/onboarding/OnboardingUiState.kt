package com.luolit.app.feature.onboarding

import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.DavPreset
import com.luolit.app.model.DavUiState
import com.luolit.app.model.ThemeMode

/** 首次使用引导的四页顺序。 */
enum class OnboardingStep(val index: Int) {
    Welcome(0),
    Privacy(1),
    Accounts(2),
    Appearance(3),
    ;

    companion object {
        fun of(index: Int): OnboardingStep = entries.getOrElse(index.coerceIn(0, entries.lastIndex)) { Welcome }
    }
}

/** 坚果云连接卡片在引导页中的状态。 */
enum class OnboardingCloudStatus {
    NotConnected,
    Connected,
    Skipped,
}

/**
 * 首次使用引导页的完整界面状态。
 *
 * 与其他 feature 一样，只放界面可渲染的数据，不持有任何 controller（由 `FeatureBoundaryTest` 守）。
 */
data class OnboardingUiState(
    val completed: Boolean = true,
    val step: OnboardingStep = OnboardingStep.Welcome,
    val eduLoggedIn: Boolean = false,
    val ssoLoggedIn: Boolean = false,
    val cloudStatus: OnboardingCloudStatus = OnboardingCloudStatus.NotConnected,
    val dav: DavUiState = DavUiState(),
    val appearance: AppearanceUiState = AppearanceUiState(),
) {
    /** 第 3 页必须两个学校账号都已登录、且坚果云已连接或已跳过，才允许进入下一步。 */
    val canProceed: Boolean
        get() = when (step) {
            OnboardingStep.Accounts -> eduLoggedIn && ssoLoggedIn && cloudStatus != OnboardingCloudStatus.NotConnected
            else -> true
        }
}

/** 首次使用引导页的全部用户意图。 */
interface OnboardingActions {
    fun next()
    fun back()
    fun complete()

    /* 连接账号页：复用到现有教务、统一身份与坚果云流程 */
    fun loginEdu()
    fun loginSso()
    fun skipCloud()

    /* 坚果云配置与连接测试（复用 DavController） */
    fun setDavPreset(preset: DavPreset)
    fun setDavServer(value: String)
    fun setDavDirectory(value: String)
    fun setDavUser(value: String)
    fun setDavPassword(value: String)
    fun setDavFile(value: String)
    fun testDav()

    /* 外观预览页（直接作用于全局 AppearanceController / LitTheme） */
    fun setThemeMode(mode: ThemeMode)
    fun setDynamicColor(on: Boolean)
    fun setThemeSeed(argb: Long)
    fun setGlass(on: Boolean)
}
