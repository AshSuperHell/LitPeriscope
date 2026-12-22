package com.luolit.app.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.data.Store

/**
 * `JobScheduler.setPeriodic` 在国产 ROM 息屏下可能被合并延迟，故用 AlarmManager 每 15 分钟
 * 链式唤醒；同时保留一条 15 分钟周期 Job 作为独立第二路，链断了也能继续探。
 */
object KeepAliveScheduler {

    const val REQUEST_CODE = 4102
    const val WATCHDOG_JOB_ID = 4101
    const val WATCHDOG_EXPEDITED_JOB_ID = 4103
    const val INTERVAL_MS = 15 * 60_000L
    const val WATCHDOG_INTERVAL_MS = 15 * 60_000L
    private const val STALE_GRACE_MS = 60_000L

    fun isScheduled(context: Context): Boolean {
        val intent = Intent(context, KeepAliveReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) != null
    }

    fun isWatchdogScheduled(context: Context): Boolean {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return false
        return scheduler.allPendingJobs.any { it.id == WATCHDOG_JOB_ID }
    }

    fun isAlarmStale(context: Context, store: Store, now: Long = System.currentTimeMillis()): Boolean {
        if (!isScheduled(context)) return true
        val nextAt = store.preference.keepAliveNextAt
        return nextAt <= now - STALE_GRACE_MS
    }

    fun sync(context: Context, store: Store, forceReschedule: Boolean = false) {
        val appContext = context.applicationContext ?: context
        AuthLog.attach(appContext)

        val am = appContext.getSystemService(AlarmManager::class.java)
        val scheduled = isScheduled(appContext)
        val watchdogScheduled = isWatchdogScheduled(appContext)
        if (!store.preference.keepAliveOn) {
            if (scheduled && am != null) {
                cancelAlarm(appContext, am)
            }
            if (watchdogScheduled) {
                cancelWatchdogJob(appContext)
            }
            if (scheduled || watchdogScheduled || store.preference.keepAliveNextAt != 0L) {
                store.preference.keepAliveNextAt = 0L
                AuthLog.record("KeepAlive", "schedule cancelled")
            }
            return
        }

        if (!watchdogScheduled) {
            scheduleWatchdog(appContext)
        }
        if (am == null) return
        val now = System.currentTimeMillis()
        if (!forceReschedule && !isAlarmStale(appContext, store, now)) {
            return
        }

        scheduleAt(appContext, am, store, now + INTERVAL_MS)
    }

    fun scheduleNext(context: Context, store: Store) {
        sync(context, store, forceReschedule = true)
    }

    /**
     * `alarm`（goAsync 10s 上限）超时或遇到需滑块重登时，排一个一次性短延迟 Job 接力完成，
     * 避免把 10–13s 的正常自动过滑块重登拦腰掐断。
     */
    fun scheduleExpeditedWatchdog(context: Context) {
        val appContext = context.applicationContext ?: context
        val scheduler = appContext.getSystemService(JobScheduler::class.java) ?: return
        val info = JobInfo.Builder(
            WATCHDOG_EXPEDITED_JOB_ID,
            ComponentName(appContext, KeepAliveProbeJob::class.java),
        )
            .setMinimumLatency(1_500L)
            .setOverrideDeadline(5_000L)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .build()
        val ok = runCatching { scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS }.getOrDefault(false)
        AuthLog.record("KeepAlive", "expedited watchdog scheduled ok=$ok")
    }

    private fun scheduleWatchdog(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        val info = JobInfo.Builder(
            WATCHDOG_JOB_ID,
            ComponentName(context, KeepAliveProbeJob::class.java),
        )
            .setPeriodic(WATCHDOG_INTERVAL_MS)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .build()
        val ok = runCatching { scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS }.getOrDefault(false)
        AuthLog.record(
            "KeepAlive",
            "watchdog scheduled intervalMin=${WATCHDOG_INTERVAL_MS / 60_000} ok=$ok",
        )
    }

    private fun cancelWatchdogJob(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        runCatching { scheduler.cancel(WATCHDOG_JOB_ID) }
    }

    private fun scheduleAt(context: Context, am: AlarmManager, store: Store, triggerAt: Long) {
        val pi = buildPendingIntent(context)
        val mode = scheduleExactAlarm(am, triggerAt, pi)
        store.preference.keepAliveNextAt = triggerAt
        AuthLog.record(
            "KeepAlive",
            "scheduled ok=true mode=$mode intervalMin=${INTERVAL_MS / 60_000}",
        )
    }

    private fun cancelAlarm(context: Context, am: AlarmManager) {
        val intent = Intent(context, KeepAliveReceiver::class.java)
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
        val intent = Intent(context, KeepAliveReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
