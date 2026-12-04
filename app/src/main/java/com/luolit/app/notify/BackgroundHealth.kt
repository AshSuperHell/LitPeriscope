package com.luolit.app.notify

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.luolit.app.core.model.Snapshot

/**
 * 通知权限、忽略电池优化、精确闹钟与 JobScheduler 保活任务状态自检及系统设置快捷跳转。
 */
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            appDetailsIntent(context)
        }

    fun ignoreBatteryOptimizationIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }

    fun batteryOptimizationListIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    fun exactAlarmSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        } else {
            appDetailsIntent(context)
        }

    fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
}
