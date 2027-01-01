package com.openlit.litkoi.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.openlit.litkoi.core.data.campus.BathAutoCancelPolicy
import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.data.Store
import com.openlit.litkoi.data.campus.BathController

object BathAutoCancelScheduler {

    const val REQUEST_CODE = 3103

    internal fun computeNextTriggerMillis(
        autoCancelOn: Boolean,
        mode: BathAutoCancelPolicy.Mode,
        hasActiveOrder: Boolean,
        anchorAtMillis: Long,
        detectedAtMillis: Long,
        countdownMinutes: Int,
        nowMillis: Long,
        stoppedTimeout: Boolean = false,
        hasPendingRetry: Boolean = false,
    ): Long? {
        if (!autoCancelOn || !hasActiveOrder || stoppedTimeout) return null
        if (hasPendingRetry) {
            return nowMillis + BathAutoCancelPolicy.POLL_INTERVAL_MS
        }
        return when (mode) {
            BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN -> {
                val anchor = if (anchorAtMillis > 0L) anchorAtMillis else nowMillis
                val deadline = BathAutoCancelPolicy.deadlineMillis(anchor, countdownMinutes, mode)
                maxOf(nowMillis + 1_000L, deadline)
            }

            BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN -> {
                if (detectedAtMillis > 0L) {
                    val deadline = BathAutoCancelPolicy.deadlineMillis(detectedAtMillis, countdownMinutes, mode)
                    maxOf(nowMillis + 1_000L, deadline)
                } else {
                    nowMillis + BathAutoCancelPolicy.POLL_INTERVAL_MS
                }
            }
        }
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
        val sameOrderRuntime = orderKey.isNotBlank() && orderKey == store.bathAutoCancelOrderKey
        val status = if (sameOrderRuntime) store.bathAutoCancelStatus else ""
        val mode = BathAutoCancelPolicy.Mode.fromKey(store.preference.bathAutoCancelMode)
        val minutes = BathController.configuredMinutesFor(store, mode)
        val now = System.currentTimeMillis()
        val triggerAt = computeNextTriggerMillis(
            autoCancelOn = store.preference.bathAutoCancelOn,
            mode = mode,
            hasActiveOrder = hasActive,
            anchorAtMillis = if (sameOrderRuntime) store.bathActiveOrderAt else 0L,
            detectedAtMillis = if (sameOrderRuntime) store.bathAutoCancelDetectedAt else 0L,
            countdownMinutes = minutes,
            nowMillis = now,
            stoppedTimeout = status == "stopped-timeout",
            hasPendingRetry = status in RETRY_STATUSES,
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

    private val RETRY_STATUSES = setOf("network-gate", "auth-expired", "net-err")
}
