package com.luolit.app.model

import androidx.compose.ui.graphics.Color
import com.luolit.app.core.designsystem.theme.LitSeedColor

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
 *
 * ## [seedColor] 是 2026-12-06 加的第六项
 *
 * 与「跟随壁纸取色」互斥地生效：选色块即关闭动态取色，否则种子色根本不参与计算，
 * 点下去看起来像没反应。消费方同样是 `LitTheme`，外加桌面小组件（它一直用固定种子色）。
 */
data class AppearanceUiState(
    val dark: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.Light,
    /** 是否跟随 Android 12+ 壁纸动态取色（Material You）。 */
    val dynamicColor: Boolean = true,
    /** 液态玻璃（栏、控件、菜单、面板的模糊与折射）。关掉省 UI 线程时间。 */
    val glass: Boolean = true,
    /**
     * 固定配色时的种子色；动态取色开着时不参与计算（选择颜色会顺手关掉动态取色）。
     *
     * 消费方是 `LitTheme` 的 `keyColor` 与桌面小组件的配色，所以换了它界面和桌面一起变。
     */
    val seedColor: Color = LitSeedColor,
    val nameMode: NameMode = NameMode.Real,
    /** 昵称；空串时概览回落成「同学」。 */
    val nickname: String = "",
)
