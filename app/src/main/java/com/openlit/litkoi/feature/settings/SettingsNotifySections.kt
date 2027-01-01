package com.openlit.litkoi.feature.settings

import com.openlit.litkoi.model.NotifyUiState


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
        //只有真开了提醒才出现：没开提醒时去开权限是白费功夫。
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

internal fun clockOf(millis: Long): String {
val c = java.util.Calendar.getInstance().apply { timeInMillis = millis }
return "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
}

internal fun NotifyUiState.anyReminderOn(): Boolean =
    classReminderOn || powerLowAlertOn || checkinReminderOn

internal fun NotifyUiState.needsNotifications(): Boolean =
    classReminderOn || powerLowAlertOn || checkinReminderOn

internal fun NotifyUiState.needsExactAlarm(): Boolean =
    classReminderOn || checkinReminderOn

internal fun NotifyUiState.needsBatteryExemption(): Boolean =
    classReminderOn || checkinReminderOn
