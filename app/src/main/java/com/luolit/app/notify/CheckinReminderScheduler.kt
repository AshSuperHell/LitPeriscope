package com.luolit.app.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.data.Store
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 考勤日晚间查寝提醒调度器：每天 20:35 精确链式唤醒，
 * 静默检查 `xsfw.sec.lit.edu.cn` 状态，仅在「今天要签且未签」或会话不可用时推送通知。
 */
object CheckinReminderScheduler {

    const val REQUEST_CODE = 3102
    const val REMIND_HOUR = 20
    const val REMIND_MINUTE = 35

    fun nextTriggerMillis(
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone)
        var target = now.toLocalDate().atTime(LocalTime.of(REMIND_HOUR, REMIND_MINUTE)).atZone(zone)
        if (!target.toInstant().toEpochMilli().let { it > nowMillis }) {
            target = target.plusDays(1)
        }
        return target.toInstant().toEpochMilli()
    }

    fun isScheduled(context: Context): Boolean {
        val intent = Intent(context, CheckinReminderReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) != null
    }

    fun sync(context: Context, store: Store, forceReschedule: Boolean = false) {
        val appContext = context.applicationContext ?: context
        AuthLog.attach(appContext)
        val am = appContext.getSystemService(AlarmManager::class.java) ?: return
        if (!store.preference.checkinReminderOn) {
            if (isScheduled(appContext)) {
                cancel(appContext, am)
                AuthLog.record("Checkin", "reminder cancelled")
            }
            return
        }
        if (!forceReschedule && isScheduled(appContext)) return
        val triggerAt = nextTriggerMillis()
        val pi = buildPendingIntent(appContext)
        val mode = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms() -> {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                "exact"
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                "inexact-idle"
            }
            else -> {
                am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                "exact-legacy"
            }
        }
        AuthLog.record("Checkin", "reminder scheduled mode=$mode at=20:35")
    }

    fun scheduleNextDay(context: Context, store: Store) {
        val appContext = context.applicationContext ?: context
        if (!store.preference.checkinReminderOn) {
            sync(appContext, store)
            return
        }
        val am = appContext.getSystemService(AlarmManager::class.java) ?: return
        val now = System.currentTimeMillis()
        // 确保从明天开始算（避免 20:35:00.001 时又落回今天）
        val triggerAt = nextTriggerMillis(now + 120_000L)
        val pi = buildPendingIntent(appContext)
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms() ->
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ->
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            else ->
                am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    private fun cancel(context: Context, am: AlarmManager) {
        val intent = Intent(context, CheckinReminderReceiver::class.java)
        val existing = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (existing != null) {
            am.cancel(existing)
            existing.cancel()
        }
    }

    private fun buildPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, CheckinReminderReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
