package com.openlit.litkoi.notify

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
import com.openlit.litkoi.MainActivity
import com.openlit.litkoi.R

object AppNotifier {

    const val CHANNEL_CLASS = "class_reminder"
    const val CHANNEL_POWER = "power_alert"
    const val CHANNEL_CHECKIN = "checkin_reminder"
    const val CHANNEL_BATH = "bath_order"
    const val CHANNEL_UPDATE = "app_update"
    private const val POWER_NOTIFICATION_ID = 2001
    private const val CHECKIN_NOTIFICATION_ID = 2002
    private const val BATH_NOTIFICATION_ID = 2003
    private const val UPDATE_NOTIFICATION_ID = 2004
    private const val BATH_AUTO_CANCEL_NOTIFICATION_ID = 2005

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
            NotificationChannel(
                CHANNEL_BATH,
                "澡堂预约码",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "预约澡堂后在通知栏常驻显示 6 位用水码与取消按钮"
            },
            NotificationChannel(
                CHANNEL_UPDATE,
                "应用更新",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "后台下载新版本时显示进度与取消按钮"
                setShowBadge(false)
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

    fun showBath(
        context: Context,
        code: String,
        roomName: String,
        timeRange: String,
        orderNo: String,
    ): Boolean {
        val cleanCode = code.trim()
        if (cleanCode.isEmpty() || !canPostNotifications(context)) return false
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        val detail = listOf(roomName.trim(), timeRange.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
            .ifEmpty { "点击查看预约详情" }
        val notification = NotificationCompat.Builder(context, CHANNEL_BATH)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("澡堂预约码 · $cleanCode")
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openAppIntent(context, "overview", 1004))
            .addAction(0, "取消预约", revokeBathIntent(context, orderNo))
            .build()
        nm.notify(BATH_NOTIFICATION_ID, notification)
        return true
    }

    fun cancelBath(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.cancel(BATH_NOTIFICATION_ID)
        }
    }

    fun notifyBathAutoCanceled(context: Context, roomName: String) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val label = roomName.trim().ifBlank { "浴室预约" }
        val text = "$label · 吹风机倒计时结束已自动取消"
        val notification = NotificationCompat.Builder(context, CHANNEL_BATH)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("已自动取消浴室预约码")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(false)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openAppIntent(context, "bath", 1009))
            .build()
        nm.notify(BATH_AUTO_CANCEL_NOTIFICATION_ID, notification)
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
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context, "overview", 1003))
            .build()
        nm.notify(CHECKIN_NOTIFICATION_ID, notification)
    }

    fun cancelCheckin(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.cancel(CHECKIN_NOTIFICATION_ID)
        }
    }

    fun showUpdateProgress(
        context: Context,
        version: String,
        percent: Int?,
        detail: String,
    ): Boolean {
        if (!canPostNotifications(context)) return false
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("正在下载更新 $version")
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(100, (percent ?: 0).coerceIn(0, 100), percent == null)
            .setContentIntent(openUpdateDialogIntent(context, 1006))
            .addAction(0, "取消下载", cancelUpdateIntent(context))
            .build()
        nm.notify(UPDATE_NOTIFICATION_ID, notification)
        return true
    }

    fun showUpdateDownloaded(context: Context, version: String) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("新版本 $version 下载完成")
            .setContentText("点击安装（覆盖安装不会丢登录态）")
            .setOngoing(false)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openUpdateDialogIntent(context, 1008))
            .build()
        nm.notify(UPDATE_NOTIFICATION_ID, notification)
    }

    fun cancelUpdate(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.cancel(UPDATE_NOTIFICATION_ID)
        }
    }

    private fun cancelUpdateIntent(context: Context): PendingIntent {
        val intent = Intent(context, UpdateNotificationActionReceiver::class.java).apply {
            action = UpdateNotificationActionReceiver.ACTION_CANCEL
        }
        return PendingIntent.getBroadcast(
            context,
            1007,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openUpdateDialogIntent(context: Context, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_UPDATE_DIALOG, true)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun revokeBathIntent(context: Context, orderNo: String): PendingIntent {
        val intent = Intent(context, BathNotificationActionReceiver::class.java).apply {
            action = BathNotificationActionReceiver.ACTION_REVOKE
            putExtra(BathNotificationActionReceiver.EXTRA_ORDER_NO, orderNo)
        }
        return PendingIntent.getBroadcast(
            context,
            1005,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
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
