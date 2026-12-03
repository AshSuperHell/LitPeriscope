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
 * 历史外观偏好。
 *
 * 新原生界面只维护 M3E；保留 [Neo] 只是为了读取旧版本已保存的字符串，
 * 不再提供 Neo 渲染实现。
 */
enum class UiStyle(val id: String, val label: String) {
    M3E("M3E", "Material 3 Expressive"),
    Neo("Neo", "经典拟态"),
    ;

    companion object {
        fun of(raw: String?): UiStyle = when (raw?.trim()?.lowercase()) {
            "neo" -> Neo
            else -> M3E
        }
    }
}

/** 关闭动态取色或低版本设备的品牌种子色。 */
enum class SeedPreset(
    val id: String,
    val label: String,
    val seedHex: String,
) {
    GoogleBlue("GoogleBlue", "Pixel 蓝", "#1A73E8"),
    LitTeal("LitTeal", "洛理青绿", "#006B5B"),
    ExpressiveViolet("ExpressiveViolet", "Expressive 紫", "#6750A4"),
    Coral("Coral", "暖珊瑚", "#C4512D"),
    Amber("Amber", "琥珀金", "#8C5000"),
    ;

    companion object {
        fun of(raw: String?): SeedPreset =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: GoogleBlue
    }
}
