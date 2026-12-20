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
    /**
     * 闹钟过期宽限（2 小时，覆盖 20:35 ~ 22:35 整个晚间查寝窗口）：
     * 无精确闹钟权限退化到 `setAndAllowWhileIdle` 或 Doze 息屏时，20:35 闹钟可能被系统
     * 推迟十几分钟甚至更久。若 60 秒后就判 stale 并用同一个 PendingIntent 重排到明天 20:35，
     * 会亲手取消掉今晚延迟但尚未送达的提醒；等晚间窗口彻底结束后再重排，既不误杀迟到闹钟，
     * 又能修复确实断链的闹钟。
     */
    internal const val STALE_GRACE_MS = 2 * 60 * 60_000L
    private val PRIORITY_WINDOW_START: LocalTime = LocalTime.of(20, 0)
    private val CATCH_UP_START: LocalTime = LocalTime.of(REMIND_HOUR, REMIND_MINUTE)
    private val FALLBACK_CATCH_UP_START: LocalTime = LocalTime.of(20, 50)
    private val CATCH_UP_END: LocalTime = LocalTime.of(22, 30)
    private val WINDOW_PROTECT_END: LocalTime = CATCH_UP_START.plusHours(2)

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

    /** 纯函数判定闹钟是否已过期，覆盖延迟送达保护与升级兼容边界。 */
    internal fun isAlarmStale(
        scheduled: Boolean,
        nextAt: Long,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (!scheduled) return true
        if (nextAt <= 0L) {
            // 老版本升级上来尚未记录 nextAt 但旧 PendingIntent 仍在：
            // 若此刻正好处于 20:35 ~ 22:35 保护窗内，不覆写，给旧闹钟延迟送达的机会。
            val nowTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone).toLocalTime()
            return nowTime.isBefore(CATCH_UP_START) || !nowTime.isBefore(WINDOW_PROTECT_END)
        }
        return nextAt <= nowMillis - STALE_GRACE_MS
    }

    /** 闹钟句柄丢失、从未记录目标时间（保护窗外），或已超出晚间查寝宽限期仍未触发，才视为需要重排。 */
    fun isAlarmStale(
        context: Context,
        store: Store,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean = isAlarmStale(
        scheduled = isScheduled(context),
        nextAt = store.preference.checkinReminderNextAt,
        nowMillis = nowMillis,
        zone = zone,
    )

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

    /**
     * 晚间查寝窗口（20:00 ~ 22:35）内保活探针优先探测 `xsfw`，
     * 避免前序校园卡/电费续签耗光闹钟 9.2 秒预算导致查寝探针被截断。
     */
    fun shouldPrioritizeXsfw(
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        val time = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone).toLocalTime()
        return !time.isBefore(PRIORITY_WINDOW_START) && !time.isAfter(WINDOW_PROTECT_END)
    }

    /**
     * 判定在拿到最新查寝状态后，是否应撤回已发出的查寝通知：
     *  - 已无需提醒（已签/正常归宿/晚归/请假/非考勤日/不在名单）→ 立即撤回；
     *  - 仍需提醒但尚未进入签到时段（`!inTime`）：若今晚提醒已发（`lastNotifiedDate == today`），
     *    必须保留通知直到时段开始并完成签到，避免 20:35 发出的提醒在 21:00 前被自己误撤；
     *    跨过零点后 `lastNotifiedDate != today`，再清掉昨晚残留的常驻通知。
     */
    fun shouldCancelNotification(
        status: XsfwService.CheckinStatus,
        nowMillis: Long,
        lastNotifiedDate: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (!status.needsReminderTonight) return true
        if (!status.inTime) {
            val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate().toString()
            return lastNotifiedDate != today
        }
        return false
    }

    /**
     * 20:35 闹钟未触发、且保活探针在晚间窗口内也未能拉到查寝状态时，
     * 延后至 20:50 ~ 22:30 允许补发一次兜底提醒，既不抢跑延迟闹钟，也不静默漏提醒。
     */
    fun shouldFallbackCatchUp(
        nowMillis: Long,
        reminderOn: Boolean,
        lastNotifiedDate: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (!reminderOn) return false
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone)
        if (lastNotifiedDate == now.toLocalDate().toString()) return false
        val time = now.toLocalTime()
        return !time.isBefore(FALLBACK_CATCH_UP_START) && !time.isAfter(CATCH_UP_END)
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
        val day = Instant.ofEpochMilli(triggerAt).atZone(ZoneId.systemDefault()).toLocalDate()
        AuthLog.record("Checkin", "reminder scheduled mode=$mode day=$day at=20:35")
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
        val day = Instant.ofEpochMilli(triggerAt).atZone(ZoneId.systemDefault()).toLocalDate()
        AuthLog.record("Checkin", "reminder next-day scheduled mode=$mode day=$day at=20:35")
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
