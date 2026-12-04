package com.luolit.app.model

/** 字号档位：设置里可切换，默认「大」。 */
enum class FontScale(val label: String, val scale: Float) {
    Normal("标准", 1.0f),
    Large("大", 1.15f),
    Larger("特大", 1.3f),
    ;

    companion object {
        fun of(name: String?): FontScale =
            entries.firstOrNull { it.name == name } ?: Large
    }
}

/**
 * 外观的三种选择。
 *
 * [System] 跟着系统的深色开关走：系统变了只改当前显示的深浅，不改用户选过的模式。
 * 旧版本只存 Light / Dark，读到 System 之外的值一律回落 Light。
 */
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

/**
 * 概览页首行「称呼」的来源。
 *
 * [Real] 用教务里的真实姓名；[Nick] 用用户自己在设置里写的昵称。
 * 两者都缺时统一回落成「同学」——宁可叫一声同学，也不摆一个空白或半截学号。
 */
enum class NameMode(val label: String) {
    Real("真实姓名"),
    Nick("昵称"),
    ;

    companion object {
        fun of(name: String?): NameMode =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: Real
    }
}
