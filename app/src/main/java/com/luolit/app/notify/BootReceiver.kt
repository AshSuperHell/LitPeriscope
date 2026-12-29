package com.luolit.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.data.Store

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
        CheckinReminderScheduler.sync(appContext, store, forceReschedule = true)
        BathAutoCancelScheduler.sync(appContext, store, forceReschedule = true)
    }
}
