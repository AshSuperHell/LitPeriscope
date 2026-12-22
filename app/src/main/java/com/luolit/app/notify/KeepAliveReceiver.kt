package com.luolit.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 接收 AlarmManager 定期保活唤醒广播，先链式排定下一次 15 分钟闹钟，再异步执行轻量探活。
 */
class KeepAliveReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext ?: context
        AuthLog.attach(appContext)
        val store = Store(appContext)
        if (!store.preference.keepAliveOn) {
            AuthLog.record("KeepAlive", "alarm skipped (disabled)")
            KeepAliveScheduler.sync(appContext, store)
            return
        }

        // 先排定下一轮，避免探活超时或被中断导致链式调度断裂
        KeepAliveScheduler.scheduleNext(appContext, store)

        // 与 JobScheduler watchdog 统一去重：另一路 5 分钟内刚跑完就不再双倍打接口
        val now = System.currentTimeMillis()
        if (KeepAliveProbeJob.shouldSkipRecentProbe(now, store.preference.keepAliveLastAt)) {
            val sinceLastMin = (now - store.preference.keepAliveLastAt) / 60_000
            AuthLog.record("KeepAlive", "alarm skipped (recent probe ${sinceLastMin}m ago)")
            return
        }

        // 持有短时 PARTIAL_WAKE_LOCK，避免 goAsync() 期间系统重新进入深睡冻结协程/WebView 定时器
        val wakeLock = runCatching {
            appContext.getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "litkb:KeepAlive")
                ?.apply {
                    setReferenceCounted(false)
                    acquire(PROBE_TIMEOUT_MS + 1_500L)
                }
        }.getOrNull()

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val done = withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                    KeepAliveProbeJob.runProbe(appContext, store, source = "alarm", autoTimeoutMs = AUTO_LOGIN_TIMEOUT_MS)
                }
                if (done == null) {
                    AuthLog.record("KeepAlive", "alarm probe timeout after ${PROBE_TIMEOUT_MS}ms")
                    KeepAliveScheduler.scheduleExpeditedWatchdog(appContext)
                } else if (needsExpeditedFollowUp(done)) {
                    KeepAliveScheduler.scheduleExpeditedWatchdog(appContext)
                }
            } finally {
                try {
                    runCatching {
                        if (wakeLock?.isHeld == true) wakeLock.release()
                    }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    private fun needsExpeditedFollowUp(result: KeepAliveProbeJob.Companion.ProbeResult): Boolean {
        val retryable = setOf("auto-failed", "expired")
        return result.cardState in retryable ||
            result.zhydState in retryable ||
            result.xsfwState in retryable ||
            result.eduState in retryable
    }

    private companion object {
        const val PROBE_TIMEOUT_MS = 9_200L
        const val AUTO_LOGIN_TIMEOUT_MS = 8_800L
    }
}
