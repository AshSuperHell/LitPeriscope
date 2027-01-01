package com.openlit.litkoi.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.os.Build

//minSdk 已经固定为 26，< M 那一支永远走不到，合并成两档，避免三处各自漂移。
internal fun scheduleExactAlarm(
    am: AlarmManager,
    triggerAt: Long,
    pi: PendingIntent,
): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        "exact"
    } else {
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        "inexact-idle"
    }
