package com.luolit.app.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.luolit.app.MainActivity
import com.luolit.app.R

/**
 * 本地通知发送与渠道管理（课前 15 分钟提醒、寝室低电费提醒）。
 */
object AppNotifier {

    const val CHANNEL_CLASS = "class_reminder"
    const val CHANNEL_POWER = "power_alert"
    const val CHANNEL_CHECKIN = "checkin_reminder"
    private const val POWER_NOTIFICATION_ID = 2001
    private const val CHECKIN_NOTIFICATION_ID = 2002

    fun canPostNotifications(context: Context): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!nm.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val channels = listOf(
            NotificationChannel(
                CHANNEL_CLASS,
                "课前提醒",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "每节课开始前 15 分钟提醒课程名称与上课地点"
            },
            NotificationChannel(
                CHANNEL_POWER,
                "电费不足提醒",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "寝室剩余电量低于 10 度时提醒及时充值"
            },
            NotificationChannel(
                CHANNEL_CHECKIN,
                "智能查寝提醒",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "考勤日晚间 20:35 提醒查寝定位签到"
            },
        )
        channels.forEach { nm.createNotificationChannel(it) }
    }

    fun notifyClass(
        context: Context,
        course: String,
        place: String,
        startTime: String,
        endTime: String,
        date: String,
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val location = place.ifBlank { "地点待定" }
        val timeRange = if (endTime.isNotBlank()) "$startTime–$endTime" else startTime
        val notification = NotificationCompat.Builder(context, CHANNEL_CLASS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("15 分钟后上课 · $course")
            .setContentText("$timeRange · $location")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$timeRange · $location"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context, "overview", 1001))
            .build()
        val id = ("$date|$startTime|$course".hashCode() and 0x7FFFFFFF) + 3000
        nm.notify(id, notification)
    }

    fun notifyLowPower(context: Context, kwhText: String, room: String) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val roomPrefix = if (room.isNotBlank()) "$room " else ""
        val text = "${roomPrefix}当前剩余 $kwhText 度，低于 10 度，请及时充值"
        val notification = NotificationCompat.Builder(context, CHANNEL_POWER)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("寝室电费不足 10 度")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context, "overview", 1002))
            .build()
        nm.notify(POWER_NOTIFICATION_ID, notification)
    }

    fun notifyCheckin(context: Context, title: String, text: String) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val notification = NotificationCompat.Builder(context, CHANNEL_CHECKIN)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            // 查寝没有独立页面，查寝卡在概览首页上 —— 点通知落到概览，
            // 那里能直接看到签到状态。写 "checkin" 的话新界面没有这个目的地，
            // 会被静默丢掉，用户点了通知什么也不会发生。
            .setContentIntent(openAppIntent(context, "overview", 1003))
            .build()
        nm.notify(CHECKIN_NOTIFICATION_ID, notification)
    }

    private fun openAppIntent(context: Context, route: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_ROUTE, route)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
