package com.openlit.litkoi.model

//旧版本只存 Light / Dark，读到 System 之外的值一律回落 Light。
enum class ThemeMode(val label: String) {
    Light("浅色"),
    Dark("深色"),
    System("跟随系统"),
    ;

    companion object {
        fun of(name: String?): ThemeMode = when (name?.trim()?.lowercase()) {
            "dark" -> Dark
            "system" -> System
            "light" -> Light
            else -> entries.firstOrNull { it.name.equals(name?.trim(), ignoreCase = true) } ?: Light
        }
    }
}

enum class NameMode(val label: String) {
    Real("真实姓名"),
    Nick("昵称"),
    ;

    companion object {
        fun of(name: String?): NameMode =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: Real
    }
}
