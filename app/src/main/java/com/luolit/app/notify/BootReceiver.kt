package com.luolit.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.data.Store

/**
 * 开机、时间/时区变更或应用更新后，恢复课前提醒与统一身份后台保活任务。
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext ?: context
        AuthLog.attach(appContext)
        val store = Store(appContext)
        AuthLog.record(
            "KeepAlive",
            "boot-resync action=${intent.action} keepAlive=${store.preference.keepAliveOn} " +
                "classReminder=${store.preference.classReminderOn} checkinReminder=${store.preference.checkinReminderOn}",
        )
        ClassReminderScheduler.sync(appContext, store)
        KeepAliveScheduler.sync(appContext, store)
        // 开机/时区变更/覆盖安装后闹钟可能已被系统清理，即使 PendingIntent 句柄仍在也要强制重排。
        CheckinReminderScheduler.sync(appContext, store, forceReschedule = true)
    }
}
