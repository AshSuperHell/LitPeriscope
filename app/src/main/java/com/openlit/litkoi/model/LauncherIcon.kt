package com.openlit.litkoi.model

//Android 没有「换图标」的 API，只能预先声明多个 activity-alias，同一时刻只启用一个。
//alias 必须与 AndroidManifest.xml 里的别名同名，拼错时 setComponentEnabledSetting 会抛 NameNotFoundException，而且是在用户点下选项时才炸。
enum class LauncherIcon(val label: String, val alias: String) {
    Default("新版徽记", "IconDefault"),
    Legacy("旧版校园", "IconLegacy"),
    ;

    companion object {
        fun of(value: String?): LauncherIcon =
            entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) } ?: Default
    }
}
