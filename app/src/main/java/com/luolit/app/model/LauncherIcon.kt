package com.luolit.app.model

/**
 * 桌面图标样式。
 *
 * Android 没有「换图标」的 API，只能预先声明多个 `activity-alias`，同一时刻只启用一个。
 * [alias] 必须与 `AndroidManifest.xml` 里的别名同名 —— 拼错时
 * `setComponentEnabledSetting` 会抛 `NameNotFoundException`，而且是在用户点下选项时才炸。
 *
 * 值会落盘，**追加可以、改名不行**：老用户存的是 [name] 字符串，改名会回落成默认图标。
 */
enum class LauncherIcon(val label: String, val alias: String) {
    Default("新版徽记", "IconDefault"),
    Legacy("旧版校园", "IconLegacy"),
    ;

    companion object {
        fun of(value: String?): LauncherIcon =
            entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) } ?: Default
    }
}
