package com.luolit.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.luolit.app.core.data.campus.XsfwService
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.CasSso
import com.luolit.app.data.Store
import com.luolit.app.data.XsfwWebSession
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 每天 20:35 触发一次：静默核对今晚是否需要查寝签到，需要时发本地通知引导一键定位签到。
 */
class CheckinReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext ?: context
        AuthLog.attach(appContext)
        val store = Store(appContext)
        val gate = (appContext as? com.luolit.app.LitApplication)?.container?.gate
        val generation = gate?.current()
        val isCurrent = { generation == null || gate.isCurrent(generation) }
        if (!store.preference.checkinReminderOn) {
            CheckinReminderScheduler.sync(appContext, store)
            return
        }

        // 先链式排好明天的 20:35
        CheckinReminderScheduler.scheduleNextDay(appContext, store)

        val today = LocalDate.now().toString()
        if (store.preference.checkinReminderLastDate == today) {
            AuthLog.record("Checkin", "20:35 skip already notified today")
            return
        }
        AuthLog.record("Checkin", "20:35 receiver fired")

        val wakeLock = runCatching {
            appContext.getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "litkb:CheckinReminder")
                ?.apply {
                    setReferenceCounted(false)
                    acquire(TIMEOUT_MS + 1_500L)
                }
        }.getOrNull()

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val finished = withTimeoutOrNull(TIMEOUT_MS) {
                    evaluateAndNotify(appContext, store, today, isCurrent)
                    true
                }
                // 超时不能静默吞掉：换票或网络慢时回退到兜底通知，避免考勤日完全漏提醒。
                if (finished == null && isCurrent() && store.preference.checkinReminderLastDate != today) {
                    AuthLog.record("Checkin", "20:35 timeout fallback notify")
                    store.preference.checkinReminderLastDate = today
                    AppNotifier.notifyCheckin(
                        appContext,
                        "晚间查寝提醒",
                        "已到 20:35 查寝时间，网络核对超时，点此确认今晚是否需要定位签到",
                    )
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

    private suspend fun evaluateAndNotify(context: Context, store: Store, today: String, isCurrent: () -> Boolean) {
        var cookie = store.session.xsfwCookie
        var fetched = if (XsfwService.hasSession(cookie)) {
            runCatching { XsfwService.fetchStatusWithCookie(cookie) }.getOrNull()
        } else {
            null
        }
        if (fetched == null) {
            val obtained = CasSso.withXsfwRenewLock {
                if (!isCurrent()) return@withXsfwRenewLock null
                val hasTgc = CasSso.hasTgc(CasSso.readIdsCookie())
                var session = if (hasTgc) XsfwWebSession.obtain(context) else null
                if (session.isNullOrBlank()) {
                    if (CasAutoAuth.tryAutoLoginIfEnabled(context, store, timeoutMs = 8_000L) is CasAutoAuth.Result.Success) {
                        session = XsfwWebSession.obtain(context)
                    }
                }
                session
            }
            if (!obtained.isNullOrBlank()) {
                cookie = obtained
                fetched = runCatching { XsfwService.fetchStatusWithCookie(cookie) }.getOrNull()
            }
        }

        if (!isCurrent()) return
        if (fetched == null) {
            AuthLog.record("Checkin", "20:35 fallback notify (session unavailable)")
            store.preference.checkinReminderLastDate = today
            AppNotifier.notifyCheckin(
                context,
                "晚间查寝提醒",
                "已到 20:35 查寝时间，点此确认今晚是否需要定位签到",
            )
            return
        }

        val (liveCookie, status) = fetched
        store.session.xsfwCookie = liveCookie
        store.saveCheckinStatus(status)

        if (status.needsReminderTonight) {
            AuthLog.record("Checkin", "20:35 notify required date=${status.kqrq} inTime=${status.inTime}")
            store.preference.checkinReminderLastDate = today
            val datePrefix = if (status.kqrq.isNotBlank()) "${status.kqrq} " else "今晚"
            val tail = if (status.inTime) "当前已在签到时段内，点此一键定位签到" else "点此查看查寝状态"
            AppNotifier.notifyCheckin(
                context,
                "今晚需要查寝签到",
                "$datePrefix 在考勤名单内，$tail",
            )
        } else {
            AuthLog.record("Checkin", "20:35 quiet skip status=${status.statusBadge()}")
        }
    }

    private companion object {
        const val TIMEOUT_MS = 9_200L
    }
}
