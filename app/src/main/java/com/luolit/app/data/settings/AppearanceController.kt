package com.luolit.app.data.settings

import com.luolit.app.data.Store
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.DockStyle
import com.luolit.app.model.FontScale
import com.luolit.app.model.NameMode
import com.luolit.app.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 外观与称呼：深浅模式、字号、dock 形态、动态取色、课表显示、触感、昵称。
 *
 * 这些全是**设备偏好**：一次写盘就完事，不需要协程，也不该随账号退出而重置。
 * 所以这里没有 `scope`、没有 `busy`、没有 `reset()`。
 *
 * 唯一有点绕的是 [dark]：用户选的是模式（浅 / 深 / 跟随系统），而界面要的是
 * 「这一刻到底深不深」。后者要把模式和系统当前深浅合起来算，所以 [onSystemDark]
 * 由外壳在系统切换时喂进来。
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

    /** 兼容旧入口：深色开关等价于显式选 Dark / Light。 */
    fun setDark(dark: Boolean) = setThemeMode(if (dark) ThemeMode.Dark else ThemeMode.Light)

    fun toggleDark() = setDark(!_ui.value.dark)

    fun setFontScale(value: FontScale) {
        store.preference.fontScale = value.name
        touchPrefs()
        _ui.update { it.copy(fontScale = value) }
    }

    /** dock 外观是设备偏好，切换后立即落盘，不必等退出。 */
    fun setDockStyle(style: DockStyle) {
        store.preference.dockStyle = style.name
        touchPrefs()
        _ui.update { it.copy(dockStyle = style) }
    }

    fun setDynamicColor(on: Boolean) {
        store.preference.dynamicColor = on
        touchPrefs()
        _ui.update { it.copy(dynamicColor = on) }
    }

    fun setAmoled(on: Boolean) {
        store.preference.amoled = on
        touchPrefs()
        _ui.update { it.copy(amoled = on) }
    }

    fun setScheduleViewMode(mode: String) {
        val clean = if (mode == "day") "day" else "week"
        store.preference.scheduleViewMode = clean
        touchPrefs()
        _ui.update { it.copy(scheduleViewMode = clean) }
    }

    fun setHideEmptyWeekend(on: Boolean) {
        store.preference.hideEmptyWeekend = on
        touchPrefs()
        _ui.update { it.copy(hideEmptyWeekend = on) }
    }

    fun setScheduleDays(days: Int) {
        val clean = if (days == 7) 7 else 5
        store.preference.scheduleDays = clean
        touchPrefs()
        _ui.update { it.copy(scheduleDays = clean) }
    }

    /** 触感反馈同样是设备偏好：开关一拨，下一次点击就生效。 */
    fun setHaptics(on: Boolean) {
        store.preference.haptics = on
        touchPrefs()
        _ui.update { it.copy(haptics = on) }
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
     * 每次改主题 / 字号 / dock / 触感 / 排布都调一次，给同步包标 `prefAt`。它不参与自动合并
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
                fontScale = FontScale.of(store.preference.fontScale),
                dockStyle = DockStyle.of(store.preference.dockStyle),
                dynamicColor = store.preference.dynamicColor,
                amoled = store.preference.amoled,
                scheduleViewMode = if (store.preference.scheduleViewMode == "day") "day" else "week",
                hideEmptyWeekend = store.preference.hideEmptyWeekend,
                scheduleDays = store.preference.scheduleDays,
                haptics = store.preference.haptics,
                nameMode = NameMode.of(store.preference.nameMode),
                nickname = store.preference.nickname,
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
