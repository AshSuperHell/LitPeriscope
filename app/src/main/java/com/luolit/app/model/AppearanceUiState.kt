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
 */
data class AppearanceUiState(
    val dark: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.Light,
    val fontScale: FontScale = FontScale.Large,
    /** 竖屏 dock 的外观：经典通栏 / 悬浮胶囊。 */
    val dockStyle: DockStyle = DockStyle.Classic,
    /** 是否跟随 Android 12+ 壁纸动态取色（Material You）。 */
    val dynamicColor: Boolean = true,
    /** 纯黑 AMOLED 深色模式。 */
    val amoled: Boolean = false,
    /** 竖屏课表默认视图：week / day。 */
    val scheduleViewMode: String = "week",
    /** 整周网格无课周末自动收起。 */
    val hideEmptyWeekend: Boolean = false,
    /** 课表每周显示天数：5（周一至周五）或 7（含周末）。 */
    val scheduleDays: Int = 5,
    /** 触感反馈开关，默认开。关掉后所有点击、长按都不震。 */
    val haptics: Boolean = true,
    val nameMode: NameMode = NameMode.Real,
    /** 昵称；空串时概览回落成「同学」。 */
    val nickname: String = "",
)
