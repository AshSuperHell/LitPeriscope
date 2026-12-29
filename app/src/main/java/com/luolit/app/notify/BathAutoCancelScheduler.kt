package com.luolit.app.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.luolit.app.core.data.campus.BathAutoCancelPolicy
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.data.Store
import com.luolit.app.data.campus.BathController

object BathAutoCancelScheduler {

    const val REQUEST_CODE = 3103

    internal fun computeNextTriggerMillis(
        autoCancelOn: Boolean,
        hasActiveOrder: Boolean,
        orderKey: String,
        runtimeOrderKey: String,
        detectedAtMillis: Long,
        countdownMinutes: Int,
        nowMillis: Long,
    ): Long? {
        if (!autoCancelOn || !hasActiveOrder) return null
        if (orderKey.isNotBlank() && orderKey == runtimeOrderKey && detectedAtMillis > 0L) {
            val deadline = BathAutoCancelPolicy.deadlineMillis(detectedAtMillis, countdownMinutes)
            return maxOf(nowMillis + 1_000L, deadline)
        }
        return nowMillis + BathAutoCancelPolicy.POLL_INTERVAL_MS
    }

    fun isScheduled(context: Context): Boolean {
        val intent = Intent(context, BathAutoCancelReceiver::class.java)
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
        val hasActive = store.bathActiveCode.isNotBlank()
        val orderKey = BathController.orderKeyOf(store.bathActiveOrderNo, store.bathActiveCode)
        val now = System.currentTimeMillis()
        val triggerAt = computeNextTriggerMillis(
            autoCancelOn = store.preference.bathAutoCancelOn,
            hasActiveOrder = hasActive,
            orderKey = orderKey,
            runtimeOrderKey = store.bathAutoCancelOrderKey,
            detectedAtMillis = store.bathAutoCancelDetectedAt,
            countdownMinutes = store.preference.bathAutoCancelMinutes,
            nowMillis = now,
        )
        if (triggerAt == null) {
            if (isScheduled(appContext)) {
                cancel(appContext)
            }
            return
        }
        if (!forceReschedule && isScheduled(appContext)) {
            return
        }
        scheduleAt(appContext, triggerAt)
    }

    fun scheduleAt(context: Context, triggerAt: Long) {
        val appContext = context.applicationContext ?: context
        val am = appContext.getSystemService(AlarmManager::class.java) ?: return
        val pi = buildPendingIntent(appContext)
        val mode = scheduleExactAlarm(am, triggerAt, pi)
        val delaySec = ((triggerAt - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
        AuthLog.record("BathAutoCancel", "scheduled mode=$mode delaySec=$delaySec")
    }

    fun cancel(context: Context) {
        val appContext = context.applicationContext ?: context
        val am = appContext.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(appContext, BathAutoCancelReceiver::class.java)
        val existing = PendingIntent.getBroadcast(
            appContext,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (existing != null) {
            am.cancel(existing)
            existing.cancel()
            AuthLog.record("BathAutoCancel", "schedule cancelled")
        }
    }

    private fun buildPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, BathAutoCancelReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
