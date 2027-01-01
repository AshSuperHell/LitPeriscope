package com.openlit.litkoi.notify

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.net.toUri
import com.openlit.litkoi.core.model.Snapshot

object BackgroundHealth {

    data class Snapshot(
        val notificationsAllowed: Boolean = false,
        val ignoringBatteryOptimizations: Boolean = false,
        val exactAlarmAllowed: Boolean = true,
        val keepAliveScheduled: Boolean = false,
        val watchdogScheduled: Boolean = false,
    )

    fun check(context: Context): Snapshot {
        val pm = context.getSystemService(PowerManager::class.java)
        val ignoringBattery = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        val exactAlarm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
        } else {
            true
        }
        return Snapshot(
            notificationsAllowed = AppNotifier.canPostNotifications(context),
            ignoringBatteryOptimizations = ignoringBattery,
            exactAlarmAllowed = exactAlarm,
            keepAliveScheduled = KeepAliveScheduler.isScheduled(context),
            watchdogScheduled = KeepAliveScheduler.isWatchdogScheduled(context),
        )
    }

    fun notificationSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }

    fun ignoreBatteryOptimizationIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = "package:${context.packageName}".toUri()
        }

    fun batteryOptimizationListIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    fun backgroundPowerSettingsIntents(context: Context): List<Intent> = listOf(
        Intent("com.iqoo.powersaving.battery.high.power.jump")
            .setPackage("com.iqoo.powersaving"),
        batteryOptimizationListIntent(),
        appDetailsIntent(context),
    )

    fun exactAlarmSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = "package:${context.packageName}".toUri()
            }
        } else {
            appDetailsIntent(context)
        }

    fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = "package:${context.packageName}".toUri()
        }
}
