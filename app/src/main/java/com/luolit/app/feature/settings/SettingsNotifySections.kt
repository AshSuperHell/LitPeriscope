package com.luolit.app.feature.settings

import com.luolit.app.model.NotifyUiState

/** 设置页的提醒组，以及首页副标题共用的权限体检文案。 */

internal fun notifySection(
    notify: NotifyUiState,
    actions: SettingsActions,
): SettingsSectionUi {
    val rows = buildList {
        add(
            SettingsRowUi.Toggle(
                key = "notify-class",
                title = "课前提醒",
                subtitle = "上课前 15 分钟",
                checked = notify.classReminderOn,
                onChange = actions::setClassReminder,
            ),
        )
        add(
            SettingsRowUi.Toggle(
                key = "notify-power",
                title = "低电费提醒",
                subtitle = "低于 10 度时提醒一次",
                checked = notify.powerLowAlertOn,
                onChange = actions::setPowerLowAlert,
            ),
        )
        add(
            SettingsRowUi.Toggle(
                key = "notify-checkin",
                title = "晚间查寝提醒",
                subtitle = "每晚 20:35",
                checked = notify.checkinReminderOn,
                onChange = actions::setCheckinReminder,
            ),
        )
        // 缺哪项给哪项的出口。以前页脚只是「说」，用户看到「还差通知权限」之后
        // 只能自己去系统设置里翻 —— 诊断准确、动作缺失（D16）。
        // 只有真开了提醒才出现：没开提醒时去开权限是白费功夫。
        if (notify.anyReminderOn()) {
            if (notify.needsNotifications() && !notify.notificationsAllowed) {
                add(
                    SettingsRowUi.Action(
                        key = "notify-perm-notification",
                        title = "去开通知权限",
                        onClick = actions::openNotificationSettings,
                    ),
                )
            }
            if (notify.needsBatteryExemption() && !notify.ignoringBatteryOptimizations) {
                add(
                    SettingsRowUi.Action(
                        key = "notify-perm-battery",
                        title = "加入电池优化白名单",
                        onClick = actions::openBatterySettings,
                    ),
                )
            }
            if (notify.needsExactAlarm() && !notify.exactAlarmAllowed) {
                add(
                    SettingsRowUi.Action(
                        key = "notify-perm-alarm",
                        title = "允许精确闹钟",
                        onClick = actions::openExactAlarmSettings,
                    ),
                )
            }
        }
    }
    return SettingsSectionUi(
        key = "notify",
        header = "提醒",
        rows = rows,
    )
}

/** 本地时间 HH:mm，只给「上次检查」这种状态用。 */
internal fun clockOf(millis: Long): String {
val c = java.util.Calendar.getInstance().apply { timeInMillis = millis }
return "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
}

internal fun NotifyUiState.anyReminderOn(): Boolean =
    classReminderOn || powerLowAlertOn || checkinReminderOn

/** 会真正发通知的提醒。保活探针只续会话，不发任何通知。 */
internal fun NotifyUiState.needsNotifications(): Boolean =
    classReminderOn || powerLowAlertOn || checkinReminderOn

/** 依赖 AlarmManager 准点触发的那几项。电费提醒只在刷新时判断，不用闹钟。 */
internal fun NotifyUiState.needsExactAlarm(): Boolean =
    classReminderOn || checkinReminderOn

/** 提醒闹钟需要的后台唤醒；保活单独在账户页判断。 */
internal fun NotifyUiState.needsBatteryExemption(): Boolean =
    classReminderOn || checkinReminderOn
