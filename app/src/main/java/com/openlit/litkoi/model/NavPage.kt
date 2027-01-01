package com.openlit.litkoi.model

//key 会写进偏好文件，改名等于丢掉用户的显隐选择；label 同时用作标签文字、 设置页的标题和页面标题，避免三处写法走散。
//Overview 与 Schedule 是 Required：标签栏最少要留两个能点的页面，否则「页面设置」自己都会没处进。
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

    val canHide: Boolean get() = this !in Required

    companion object {

        val Required: Set<NavPage> = setOf(Overview, Schedule)

        fun of(key: String?): NavPage? =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) }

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
