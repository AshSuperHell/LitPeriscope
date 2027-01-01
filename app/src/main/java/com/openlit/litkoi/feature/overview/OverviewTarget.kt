package com.openlit.litkoi.feature.overview

//加新目标时先确认 NativeApp 的 MochiNavHost 里有同名分支，否则又回到「能点但点了不动」。
enum class OverviewTarget(val route: String) {
    Schedule("schedule"),

    Exams("exams"),

    Homework("homework"),

    Card("setting/account"),

    Bath("bath"),

    Checkin("checkin"),
}