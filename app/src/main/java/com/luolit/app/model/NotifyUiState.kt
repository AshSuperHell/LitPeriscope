package com.luolit.app.model

/**
 * 提醒（课前 15 分钟 / 电费不足 10 度 / 晚间查寝）与统一身份后台保活探针的状态。
 *
 * 前半段是**设备偏好**：开关存在 SharedPreferences 里，与账号无关，退出登录后照样生效。
 * 后半段是**系统此刻允不允许**：通知权限、电池优化白名单、精确闹钟、保活任务是否排上。
 * 两件事放在一起，是因为设置页那一屏要同时告诉用户「你开了」和「但系统没让你发」——
 * 只显示开关打开、实际一条通知都发不出去，是最难排查的那种「看起来正常」。
 */
data class NotifyUiState(
    val classReminderOn: Boolean = false,
    val powerLowAlertOn: Boolean = false,
    val checkinReminderOn: Boolean = false,
    /** 统一身份后台保活默认开启；用户确认关闭后才为 false。 */
    val keepAliveOn: Boolean = true,
    /** 上一次探针成功的时刻与结论，0 / 空串表示还没跑过。 */
    val keepAliveLastAt: Long = 0L,
    val keepAliveLastSummary: String = "",
    val notificationsAllowed: Boolean = false,
    val ignoringBatteryOptimizations: Boolean = false,
    val exactAlarmAllowed: Boolean = true,
    val keepAliveScheduled: Boolean = false,
    val watchdogScheduled: Boolean = false,
    /** 手动探针正在跑。只挡重复点击，不影响任何开关。 */
    val probeBusy: Boolean = false,
)
