package com.luolit.app.notify

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import com.luolit.app.data.AuthLog
import com.luolit.app.data.Store

/**
 * 统一身份定期保活探针调度器（基于系统内置 [JobScheduler]，零三方依赖）。
 *
 * Android 系统限制周期性 Job 最小间隔为 15 分钟，恰好短于校园卡 / 电费子站
 * 约 30 分钟的闲置会话超时。
 */
object KeepAliveScheduler {

    const val JOB_ID = 4101
    const val INTERVAL_MS = 15 * 60_000L

    fun isScheduled(context: Context): Boolean {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return false
        return scheduler.allPendingJobs.any { it.id == JOB_ID }
    }

    fun sync(context: Context, store: Store) {
        val appContext = context.applicationContext ?: context
        AuthLog.attach(appContext)
        val scheduler = appContext.getSystemService(JobScheduler::class.java) ?: return
        val scheduled = isScheduled(appContext)
        if (!store.keepAliveOn) {
            if (scheduled) {
                scheduler.cancel(JOB_ID)
                AuthLog.record("KeepAlive", "schedule cancelled")
            }
            return
        }
        if (scheduled) return

        val component = ComponentName(appContext, KeepAliveProbeJob::class.java)
        val info = JobInfo.Builder(JOB_ID, component)
            .setPeriodic(INTERVAL_MS)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .build()
        val rc = scheduler.schedule(info)
        AuthLog.record(
            "KeepAlive",
            "scheduled ok=${rc == JobScheduler.RESULT_SUCCESS} rc=$rc intervalMin=${INTERVAL_MS / 60_000}",
        )
    }
}
