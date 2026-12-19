package com.luolit.app.notify

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.net.toUri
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
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }

    fun ignoreBatteryOptimizationIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = "package:${context.packageName}".toUri()
        }

    fun batteryOptimizationListIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    /**
     * 厂商后台运行限制的快捷入口，按优先级依次尝试。
     *
     * vivo / iQOO（OriginOS）把电池优化之外的另一道限制放在「后台耗电管理」，
     * 页面由 `com.iqoo.powersaving` 提供；直接打开列表后点本应用选「允许后台耗电」。
     * 其他系统回落到标准电池优化列表，再不行回落到应用详情页。
     */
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
