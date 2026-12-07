package com.luolit.app.data.settings

import com.luolit.app.data.Store
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.LauncherIcon
import com.luolit.app.model.NameMode
import com.luolit.app.model.ThemeMode
import com.luolit.app.model.ThemeSeed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 外观与称呼：深浅模式、动态取色、昵称。
 *
 * 这些全是**设备偏好**：一次写盘就完事，不需要协程，也不该随账号退出而重置。
 * 所以这里没有 `scope`、没有 `busy`、没有 `reset()`。
 *
 * 唯一有点绕的是 [dark]：用户选的是模式（浅 / 深 / 跟随系统），而界面要的是
 * 「这一刻到底深不深」。后者要把模式和系统当前深浅合起来算，所以 [onSystemDark]
 * 由外壳在系统切换时喂进来。
 *
 * ## 只留四个 setter，其余全删了
 *
 * 这里曾经还有 `setFontScale` / `setDockStyle` / `setAmoled` / `setScheduleViewMode` /
 * `setHideEmptyWeekend` / `setScheduleDays` / `setHaptics`。它们的共同点是**写进去以后
 * 界面没有任何地方读**，属于「拨了不会变」的假开关。按项目约定一次清完，
 * 详见 `AppearanceUiState` 的类注释。
 */
class AppearanceController(
    private val store: Store,
    systemDark: Boolean,
) {

    private var systemDark: Boolean = systemDark

    private val _ui = MutableStateFlow(read(store, systemDark))
    val ui: StateFlow<AppearanceUiState> = _ui.asStateFlow()

    init {
        // 首帧就把「此刻深不深」落到磁盘上，小组件才有得读。构造时机在进程启动、
        // 界面还没画之前，所以桌面卡片第一次渲染就能拿到正确颜色。
        publishResolvedDark(_ui.value.dark)

        // 应用更新可能把 activity-alias 的启用状态重置回 manifest 默认值。
        // 这里对齐一次，避免「用户选了旧图标，更新后桌面又变回新图标」。
        LauncherIconSwitcher.sync(store.appContext, _ui.value.launcherIcon)
    }

    /** 导入同步包 / 换账号之后从磁盘重读（偏好可能被整体替换）。 */
    fun reload() {
        val next = read(store, systemDark)
        _ui.value = next
        store.preference.resolvedDark = next.dark
    }

    /**
     * 系统深浅变化。只有「跟随系统」时才改当前深浅；显式选了浅/深的用户不受影响。
     */
    fun onSystemDark(dark: Boolean) {
        if (systemDark == dark) return
        systemDark = dark
        if (_ui.value.themeMode == ThemeMode.System) {
            _ui.update { it.copy(dark = dark) }
            publishResolvedDark(dark)
            refreshWidget()
        }
    }

    /** 切外观模式。落盘用旧键 `themeMode`，值扩展出 System；同步包格式不用改。 */
    fun setThemeMode(mode: ThemeMode) {
        store.preference.themeMode = mode.name
        touchPrefs()
        val dark = themeDark(mode)
        _ui.update { it.copy(themeMode = mode, dark = dark) }
        publishResolvedDark(dark)
        refreshWidget()
    }

    /**
     * 把算好的深浅写给小组件。
     *
     * 小组件不能自己判断系统深浅 —— 它跑在后台渲染路径上，`uiMode` 读到的是旧值，
     * 「跟随系统 + 系统深色」时桌面卡片会是白的。所以统一由界面算、写盘、小组件读。
     *
     * 先写盘再 [refreshWidget]：顺序反了的话，小组件可能按旧值画一次再被纠正，
     * 用户就会看到「黑一下又变回来」。
     */
    private fun publishResolvedDark(dark: Boolean) {
        store.preference.resolvedDark = dark
    }

    fun setDynamicColor(on: Boolean) {
        store.preference.dynamicColor = on
        touchPrefs()
        _ui.update { it.copy(dynamicColor = on) }
    }

    /**
     * 选择主题色。
     *
     * 选色本身就是「不用壁纸」的表态，所以顺带把动态取色关掉 ——
     * 否则用户点了色块、界面却仍是壁纸配色，会读成「点了没反应」。
     */
    fun setThemeSeed(argb: Long) {
        store.preference.themeSeed = argb
        store.preference.dynamicColor = false
        touchPrefs()
        _ui.update { it.copy(themeSeed = argb, dynamicColor = false) }
        refreshWidget()
    }

    /**
     * 液态玻璃开关。
     *
     * 与 [setDynamicColor] 不同，这里**不调 [touchPrefs]**：玻璃是这台设备的显示偏好，
     * 跟屏幕性能有关，换台设备多半是另一个答案。所以它不进同步包，
     * 也就不该让云端那份设置的「修改时间」跟着动。
     */
    fun setGlass(on: Boolean) {
        store.preference.glassEffect = on
        _ui.update { it.copy(glass = on) }
    }

    /**
     * 换桌面图标。
     *
     * 先落盘、再切别名：若切换时进程被杀（`DONT_KILL_APP` 一般不会），下次启动的
     * [LauncherIconSwitcher.sync] 还能按盘上的选择补齐。
     * 图标是设备偏好，不调 [touchPrefs]：换台设备可能有不同选择，也不该进同步包。
     */
    fun setLauncherIcon(icon: LauncherIcon) {
        store.preference.launcherIcon = icon.name
        LauncherIconSwitcher.apply(store.appContext, icon)
        _ui.update { it.copy(launcherIcon = icon) }
    }

    /** 概览称呼在「真实姓名 / 昵称」之间切换。 */
    fun setNameMode(mode: NameMode) {
        store.preference.nameMode = mode.name
        touchPrefs()
        _ui.update { it.copy(nameMode = mode) }
    }

    /**
     * 改昵称。空串是合法值（等于「不设昵称」，概览回落成「同学」），
     * 所以这里不做 ifBlank 兜底，只在写盘时 trim。
     */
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

    /**
     * 记录「设备偏好变过」。
     *
     * 每次改主题 / 动态取色 / 称呼都调一次，给同步包标 `prefAt`。它不参与自动合并
     * （偏好没有可靠的合并规则），只让界面能说清「云端那份设置是什么时候的」。
     */
    private fun touchPrefs() {
        store.preference.prefAt = System.currentTimeMillis()
    }

    /**
     * 主题变了要让桌面重画。
     *
     * 小组件的颜色是**渲染时**从外观偏好算出来的（见 `WidgetColors`），不是资源里的
     * `values-night`。所以换了深浅不动一下它，桌面会一直停在旧配色上，直到下次
     * 课表数据刷新 —— 用户会觉得「主题切换在桌面没生效」。
     */
    private fun refreshWidget() {
        com.luolit.app.widget.ScheduleWidgets.refresh(store.appContext)
    }

    companion object {

        /** 从磁盘读一份外观状态。[systemDark] 只在「跟随系统」时才用得上。 */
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

        /**
         * 读取外观模式。
         *
         * 旧版存的是「模式 + 亮色主题 + 暗色主题」三件套，还更早存过一个主题名。
         * 迁移规则只有一句：**当时屏幕上是深色，现在还深色；其余一律落到亮色**。
         * 空串表示还没迁移过，用旧主题名翻译一次后写回。
         */
        private fun loadThemeMode(store: Store): ThemeMode {
            val raw = store.preference.themeMode.trim()
            if (raw.isEmpty()) {
                val mode = if (legacyDark(store.preference.legacyTheme)) ThemeMode.Dark else ThemeMode.Light
                store.preference.themeMode = mode.name
                store.preference.clearLegacyTheme()
                return mode
            }
            return when (raw.lowercase()) {
                "dark" -> ThemeMode.Dark
                "light" -> ThemeMode.Light
                "system" -> ThemeMode.System
                // 旧版有一段时间把主题名直接写进了模式字段
                else -> if (legacyDark(raw)) ThemeMode.Dark else ThemeMode.Light
            }.also { store.preference.themeMode = it.name }
        }

        private fun legacyDark(name: String?): Boolean = when (name?.trim()?.lowercase()) {
            "frappe", "macchiato", "mocha", "dracula", "dark" -> true
            else -> false
        }
    }
}
