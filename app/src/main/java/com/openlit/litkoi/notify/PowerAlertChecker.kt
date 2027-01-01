package com.openlit.litkoi.notify

import android.content.Context
import com.openlit.litkoi.data.Store

object PowerAlertChecker {

    const val LOW_POWER_THRESHOLD = 10.0
    const val ALERT_COOLDOWN_MS = 12 * 3_600_000L

    fun isLowPower(kwh: Double?): Boolean =
        kwh != null && kwh.isFinite() && kwh >= 0.0 && kwh < LOW_POWER_THRESHOLD

    fun shouldNotify(
        kwh: Double?,
        enabled: Boolean,
        lastAlertAt: Long,
        nowAt: Long,
        cooldownMs: Long = ALERT_COOLDOWN_MS,
    ): Boolean {
        if (!enabled || !isLowPower(kwh)) return false
        return lastAlertAt <= 0L || nowAt - lastAlertAt >= cooldownMs
    }

    fun evaluateAndNotify(
        context: Context,
        store: Store,
        kwhRaw: String,
        room: String,
        nowAt: Long = System.currentTimeMillis(),
    ) {
        val kwh = kwhRaw.trim().toDoubleOrNull() ?: return
        if (!kwh.isFinite()) return
        if (kwh >= LOW_POWER_THRESHOLD) {
            if (store.preference.powerLowAlertAt != 0L) store.preference.powerLowAlertAt = 0L
            return
        }
        if (shouldNotify(kwh, store.preference.powerLowAlertOn, store.preference.powerLowAlertAt, nowAt)) {
            AppNotifier.notifyLowPower(context, kwhRaw.trim(), room)
            store.preference.powerLowAlertAt = nowAt
        }
    }
}
