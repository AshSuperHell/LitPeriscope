package com.openlit.litkoi.data.settings

import com.openlit.litkoi.data.Store
import com.openlit.litkoi.model.AppearanceUiState
import com.openlit.litkoi.model.LauncherIcon
import com.openlit.litkoi.model.NameMode
import com.openlit.litkoi.model.ThemeMode
import com.openlit.litkoi.model.ThemeSeed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class AppearanceController(
    private val store: Store,
    systemDark: Boolean,
) {

    private var systemDark: Boolean = systemDark

    private val _ui = MutableStateFlow(read(store, systemDark))
    val ui: StateFlow<AppearanceUiState> = _ui.asStateFlow()

    var onChanged: () -> Unit = {}

    init {
        publishResolvedDark(_ui.value.dark)

        //这里对齐一次，避免「用户选了旧图标，更新后桌面又变回新图标」。
        LauncherIconSwitcher.sync(store.appContext, _ui.value.launcherIcon)
    }

    fun reload() {
        val next = read(store, systemDark)
        _ui.value = next
        store.preference.resolvedDark = next.dark
    }

    fun onSystemDark(dark: Boolean) {
        if (systemDark == dark) return
        systemDark = dark
        if (_ui.value.themeMode == ThemeMode.System) {
            _ui.update { it.copy(dark = dark) }
            publishResolvedDark(dark)
            refreshWidget()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        store.preference.themeMode = mode.name
        touchPrefs()
        val dark = themeDark(mode)
        _ui.update { it.copy(themeMode = mode, dark = dark) }
        publishResolvedDark(dark)
        refreshWidget()
    }

    //小组件不能自己判断系统深浅，它跑在后台渲染路径上，uiMode 读到的是旧值，「跟随系统 + 系统深色」时桌面卡片会是白的。
    private fun publishResolvedDark(dark: Boolean) {
        store.preference.resolvedDark = dark
    }

    fun setDynamicColor(on: Boolean) {
        store.preference.dynamicColor = on
        touchPrefs()
        _ui.update { it.copy(dynamicColor = on) }
    }

    //选色本身就是「不用壁纸」的表态，所以顺带把动态取色关掉，否则用户点了色块、界面却仍是壁纸配色，会读成「点了没反应」。
    fun setThemeSeed(argb: Long) {
        store.preference.themeSeed = argb
        store.preference.dynamicColor = false
        touchPrefs()
        _ui.update { it.copy(themeSeed = argb, dynamicColor = false) }
        refreshWidget()
    }

    fun setGlass(on: Boolean) {
        store.preference.glassEffect = on
        touchPrefs()
        _ui.update { it.copy(glass = on) }
    }

    fun setLauncherIcon(icon: LauncherIcon) {
        store.preference.launcherIcon = icon.name
        LauncherIconSwitcher.apply(store.appContext, icon)
        _ui.update { it.copy(launcherIcon = icon) }
    }

    fun setNameMode(mode: NameMode) {
        store.preference.nameMode = mode.name
        touchPrefs()
        _ui.update { it.copy(nameMode = mode) }
    }

    //空串是合法值（等于「不设昵称」，概览回落成「同学」），所以这里不做 ifBlank 兜底，只在写盘时 trim。
    fun setNickname(value: String) {
        val name = value.trim()
        store.preference.nickname = name
        touchPrefs()
        _ui.update { it.copy(nickname = name) }
    }

    private fun themeDark(mode: ThemeMode): Boolean = when (mode) {
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
        ThemeMode.System -> systemDark
    }

    private fun touchPrefs() {
        store.preference.prefAt = System.currentTimeMillis()
        onChanged()
    }

    private fun refreshWidget() {
        com.openlit.litkoi.widget.ScheduleWidgets.refresh(store.appContext)
    }

    companion object {

        fun read(store: Store, systemDark: Boolean): AppearanceUiState {
            val mode = loadThemeMode(store)
            return AppearanceUiState(
                dark = when (mode) {
                    ThemeMode.Light -> false
                    ThemeMode.Dark -> true
                    ThemeMode.System -> systemDark
                },
                themeMode = mode,
                dynamicColor = store.preference.dynamicColor,
                themeSeed = store.preference.themeSeed.takeIf { it != 0L } ?: ThemeSeed.LitBlue.argb,
                glass = store.preference.glassEffect,
                nameMode = NameMode.of(store.preference.nameMode),
                nickname = store.preference.nickname,
                launcherIcon = LauncherIcon.of(store.preference.launcherIcon),
            )
        }

        //迁移规则：当时屏幕是深色就保留深色，其余回落亮色。
        private fun loadThemeMode(store: Store): ThemeMode {
            val raw = store.preference.themeMode.trim()
            if (raw.isEmpty()) {
                val legacy = store.preference.legacyTheme
                val mode = if (legacyDark(legacy)) ThemeMode.Dark else ThemeMode.Light
                if (legacy != null) store.preference.migrateLegacyTheme(mode.name)
                return mode
            }
            return when (raw.lowercase()) {
                "dark" -> ThemeMode.Dark
                "light" -> ThemeMode.Light
                "system" -> ThemeMode.System
                else -> if (legacyDark(raw)) ThemeMode.Dark else ThemeMode.Light
            }
        }

        private fun legacyDark(name: String?): Boolean = when (name?.trim()?.lowercase()) {
            "frappe", "macchiato", "mocha", "dracula", "dark" -> true
            else -> false
        }
    }
}
