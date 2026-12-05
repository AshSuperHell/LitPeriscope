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
        add(
            SettingsRowUi.Toggle(
                key = "notify-keepalive",
                title = "统一身份后台保活",
                subtitle = "每 15 分钟续一次会话，避免校园卡与电费掉线",
                checked = notify.keepAliveOn,
                onChange = actions::setKeepAlive,
            ),
        )
        // 探针：手动跑一次，比等定时任务直观
        add(
            SettingsRowUi.Action(
                key = "notify-probe",
                title = if (notify.probeBusy) "正在检查…" else "立刻检查一次会话",
                subtitle = if (notify.keepAliveLastAt > 0L) {
                    "上次：${notify.keepAliveLastSummary.ifBlank { "已完成" }}"
                } else {
                    null
                },
                onClick = actions::runProbeNow,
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
                        subtitle = "没有它，提醒一条都发不出来",
                        onClick = actions::openNotificationSettings,
                    ),
                )
            }
            if (notify.needsBatteryExemption() && !notify.ignoringBatteryOptimizations) {
                add(
                    SettingsRowUi.Action(
                        key = "notify-perm-battery",
                        title = "加入电池优化白名单",
                        subtitle = "不然系统会在后台把提醒清掉",
                        onClick = actions::openBatterySettings,
                    ),
                )
            }
            if (notify.needsExactAlarm() && !notify.exactAlarmAllowed) {
                add(
                    SettingsRowUi.Action(
                        key = "notify-perm-alarm",
                        title = "允许精确闹钟",
                        subtitle = "没有它，提醒可能晚几分钟到几十分钟",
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
        footer = notifyHealthFooter(notify),
    )
}

/** 有没有真的开着提醒。没开时「去开权限」的行与页脚的诊断都不出现。 */
internal fun NotifyUiState.anyReminderOn(): Boolean =
    classReminderOn || powerLowAlertOn || checkinReminderOn || keepAliveOn

/** 会真正发通知的提醒。保活探针只续会话，不发任何通知。 */
internal fun NotifyUiState.needsNotifications(): Boolean =
    classReminderOn || powerLowAlertOn || checkinReminderOn

/** 依赖 AlarmManager 准点触发的那几项。电费提醒只在刷新时判断，不用闹钟。 */
internal fun NotifyUiState.needsExactAlarm(): Boolean =
    classReminderOn || checkinReminderOn

/** 需要后台唤醒的能力：提醒闹钟与被系统冻结后会断链的保活任务。 */
internal fun NotifyUiState.needsBatteryExemption(): Boolean =
    classReminderOn || checkinReminderOn || keepAliveOn

/**
 * 「你开了」与「系统让不让」是两件事，必须分开说。
 *
 * 只显示开关打开、实际一条通知都发不出去，是最难排查的那种「看起来正常」——
 * 所以这里把缺的权限逐条写出来，而不是笼统一句「可能无法提醒」。
 */
internal fun notifyHealthFooter(notify: NotifyUiState): String? {
    if (!notify.anyReminderOn()) return null
    val missing = buildList {
        if (notify.needsNotifications() && !notify.notificationsAllowed) add("通知权限")
        if (notify.needsBatteryExemption() && !notify.ignoringBatteryOptimizations) add("电池优化白名单")
        if (notify.needsExactAlarm() && !notify.exactAlarmAllowed) add("精确闹钟")
    }
    if (missing.isEmpty()) {
        return if (notify.needsNotifications()) {
            "系统限制都已放开，提醒能按时响。"
        } else {
            "后台保活已开启，系统限制都已放开。"
        }
    }
    val tail = "点上面的行可以直接去改。"
    return if (notify.needsNotifications()) {
        "还差${missing.joinToString("、")}，提醒可能不响。$tail"
    } else {
        "还差${missing.joinToString("、")}，后台保活可能被系统清掉。$tail"
    }
}
