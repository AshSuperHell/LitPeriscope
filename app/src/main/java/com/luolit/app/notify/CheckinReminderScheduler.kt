package com.luolit.app.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.luolit.app.core.data.campus.XsfwService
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
    private const val STALE_GRACE_MS = 60_000L
    private val CATCH_UP_START: LocalTime = LocalTime.of(REMIND_HOUR, REMIND_MINUTE)
    private val CATCH_UP_END: LocalTime = LocalTime.of(22, 30)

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

    /** 闹钟句柄丢失、从未记录目标时间，或目标触发时刻已过宽限期，均视为需要重排。 */
    fun isAlarmStale(
        context: Context,
        store: Store,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!isScheduled(context)) return true
        val nextAt = store.preference.checkinReminderNextAt
        return nextAt <= nowMillis - STALE_GRACE_MS
    }

    /**
     * 后台保活探针在晚间查寝窗口（20:35 ~ 22:30）内拉到最新查寝状态时的补检判定：
     * 若 20:35 精确闹钟被系统冻结/丢弃，且今晚确实在名单内未签到，允许探针补发一次通知。
     */
    fun shouldCatchUpReminder(
        nowMillis: Long,
        reminderOn: Boolean,
        lastNotifiedDate: String,
        status: XsfwService.CheckinStatus,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (!reminderOn || !status.needsReminderTonight) return false
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone)
        if (lastNotifiedDate == now.toLocalDate().toString()) return false
        val time = now.toLocalTime()
        return !time.isBefore(CATCH_UP_START) && !time.isAfter(CATCH_UP_END)
    }

    fun sync(context: Context, store: Store, forceReschedule: Boolean = false) {
        val appContext = context.applicationContext ?: context
        AuthLog.attach(appContext)
        val am = appContext.getSystemService(AlarmManager::class.java) ?: return
        if (!store.preference.checkinReminderOn) {
            if (isScheduled(appContext) || store.preference.checkinReminderNextAt != 0L) {
                cancel(appContext, am)
                store.preference.checkinReminderNextAt = 0L
                AuthLog.record("Checkin", "reminder cancelled")
            }
            return
        }
        val now = System.currentTimeMillis()
        if (!forceReschedule && !isAlarmStale(appContext, store, now)) return
        val triggerAt = nextTriggerMillis(now)
        val pi = buildPendingIntent(appContext)
        val mode = scheduleExactAlarm(am, triggerAt, pi)
        store.preference.checkinReminderNextAt = triggerAt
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
        val mode = scheduleExactAlarm(am, triggerAt, pi)
        store.preference.checkinReminderNextAt = triggerAt
        AuthLog.record("Checkin", "reminder next-day scheduled mode=$mode at=20:35")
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
