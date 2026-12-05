package com.luolit.app.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.os.Build

/**
 * 提醒类闹钟的统一排法（minSdk 26）。
 *
 * 课前提醒、查寝提醒、保活探针原来各抄一份三分支：S+ 且允许精确闹钟时用
 * `setExactAndAllowWhileIdle`，M+ 退化为 `setAndAllowWhileIdle`，更早用 `setExact`。
 * minSdk 已经固定为 26，`< M` 那一支永远走不到 —— 合并成两档，避免三处各自漂移。
 *
 * 返回实际使用的模式，调用方只用于日志。
 */
internal fun scheduleExactAlarm(
    am: AlarmManager,
    triggerAt: Long,
    pi: PendingIntent,
): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        "exact"
    } else {
        // 31 以下默认允许精确闹钟，但这里沿用原有行为（只有 S+ 走精确），
        // 不在清理死分支的同时改动提醒时机。
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        "inexact-idle"
    }
