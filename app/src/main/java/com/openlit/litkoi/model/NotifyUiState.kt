package com.openlit.litkoi.model

//两件事放在一起，是因为设置页那一屏要同时告诉用户「你开了」和「但系统没让你发」，只显示开关打开、实际一条通知都发不出去，是最难排查的那种「看起来正常」。
data class NotifyUiState(
    val classReminderOn: Boolean = false,
    val powerLowAlertOn: Boolean = false,
    val checkinReminderOn: Boolean = false,
    val keepAliveOn: Boolean = true,
    val keepAliveLastAt: Long = 0L,
    val keepAliveLastSummary: String = "",
    val notificationsAllowed: Boolean = false,
    val ignoringBatteryOptimizations: Boolean = false,
    val exactAlarmAllowed: Boolean = true,
    val keepAliveScheduled: Boolean = false,
    val watchdogScheduled: Boolean = false,
    val probeBusy: Boolean = false,
)
