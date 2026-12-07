package com.luolit.app.model

/**
 * 外观与称呼的界面状态。
 *
 * [dark] 是**算出来的结果**，不是用户选的：用户选的是 [themeMode]（浅 / 深 / 跟随系统），
 * 跟随系统时还要叠上系统当前深浅。把两者都留着，是因为界面上要同时显示
 * 「当前是深色」和「你选的是跟随系统」。
 *
 * 这一块**不随账号变化**：退出登录、导入同步包之后仍然生效，因为它描述的是这台设备
 * 怎么显示，不是某个人的数据。
 *
 * ## 只剩四项，因为其余的都删了
 *
 * 曾经这里有 `fontScale` / `dockStyle` / `amoled` / `scheduleViewMode` / `scheduleDays` /
 * `hideEmptyWeekend` / `haptics` 七个字段，它们的共同点是**界面从来不读**：
 * 读写通、进同步包、但渲染层零命中。按「没有消费方的偏好不许做成开关」的约定
 * 在 2026-12-04 一次清完。
 *
 * 留下的四项都真的在屏幕上生效：`dark`/`themeMode` 决定配色（`MainActivity` 传给
 * `LitTheme`）、`dynamicColor` 决定是否走壁纸取色、`nameMode`/`nickname` 决定概览首行
 * 怎么称呼用户。
 *
 * ## [glass] 是 2026-12-05 加的第五项，有实测支撑
 *
 * 液态玻璃在 1440×3200 / 120Hz 上确实有代价：滚动时 p50 从 9ms 涨到 14ms。
 * 它不是「好看的装饰」而是「用户能感知的流畅度」，所以做成开关，由用户自己选。
 * 消费方是 `LitTheme` 的 `materials` —— 拨了立刻生效，不是假开关。
 */
data class AppearanceUiState(
    val dark: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.Light,
    /** 是否跟随 Android 12+ 壁纸动态取色（Material You）。 */
    val dynamicColor: Boolean = true,
    /** 不跟壁纸时使用的主题色（ARGB）。见 [ThemeSeed]。 */
    val themeSeed: Long = ThemeSeed.LitBlue.argb,
    /** 液态玻璃（栏、控件、菜单、面板的模糊与折射）。关掉省 UI 线程时间。 */
    val glass: Boolean = true,
    val nameMode: NameMode = NameMode.Real,
    /** 昵称；空串时概览回落成「同学」。 */
    val nickname: String = "",
    /**
     * 桌面图标样式。
     *
     * 它是**这台设备**的选择，跟账号无关，也不进同步包；真正的生效方式是切换
     * manifest 里的 activity-alias（见 `LauncherIconSwitcher`）。
     */
    val launcherIcon: LauncherIcon = LauncherIcon.Default,
)

/**
 * 主题色预设：几个色相拉开、饱和度够的色系。
 *
 * 值会落到偏好文件与同步包里，**只追加、不改已有色号**，否则老用户存的颜色会变成另一个。
 */
enum class ThemeSeed(val label: String, val argb: Long) {
    LitBlue("洛理蓝", 0xFF4659C7),
    Lake("湖蓝", 0xFF0B84C9),
    Jade("翠绿", 0xFF0E9F6E),
    Violet("紫罗兰", 0xFF7C4DFF),
    Rose("玫红", 0xFFE0427A),
    Amber("橙", 0xFFF57C00),
    ;

    companion object {
        fun of(argb: Long): ThemeSeed = entries.firstOrNull { it.argb == argb } ?: LitBlue
    }
}
