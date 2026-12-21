package com.luolit.app.model

/**
 * 底部标签栏能放的页面。
 *
 * 顺序即显示顺序。**这一份是接通的**：`NativeApp` 按 [PageLayout.visible] 生成
 * `MochiTabItem`，设置里的「页面设置」按它列出开关 —— 与当年那个没人读的
 * `NavLayout` 不同（见 `docs/HISTORY.md` 的教训）。
 *
 * [key] 会写进偏好文件，**改名等于丢掉用户的显隐选择**；[label] 同时用作标签文字、
 * 设置页的标题和页面标题，避免三处写法走散。图标属于画法，留在 `NativeApp` 里映射，
 * 这个文件因此不依赖 `core:designsystem`。
 *
 * [Overview] 与 [Schedule] 是 [Required]：标签栏最少要留两个能点的页面，
 * 否则「页面设置」自己都会没处进。
 */
enum class NavPage(
    val key: String,
    val label: String,
) {
    Overview("overview", "概览"),
    Schedule("schedule", "课表"),
    Exams("exams", "学业"),
    Grades("grades", "成绩"),
    Campus("campus", "校园生活"),
    ;

    /** 能不能在「页面设置」里关掉。概览与课表固定显示。 */
    val canHide: Boolean get() = this !in Required

    companion object {

        /** 不可关闭的页面。 */
        val Required: Set<NavPage> = setOf(Overview, Schedule)

        fun of(key: String?): NavPage? =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) }

        /**
         * 外部跳转意图（通知、桌面小组件、概览卡）落到哪个页面。
         *
         * 兼容旧写法：`week` 是课表、`exam` / `grade` 是旧路由名。`life` 是上一版
         * 「校园生活」推入页的提示值，现在它已经是标签页。
         */
        fun fromRoute(route: String?): NavPage? = when (route?.trim()?.lowercase()) {
            "overview" -> Overview
            "week", "schedule" -> Schedule
            "exam", "exams", "homework" -> Exams
            "grades", "grade" -> Grades
            "campus", "life" -> Campus
            else -> null
        }
    }
}
