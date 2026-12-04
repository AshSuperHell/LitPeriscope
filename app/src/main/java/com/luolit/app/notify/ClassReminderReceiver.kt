package com.luolit.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.luolit.app.data.Store

/**
 * 接收课前 15 分钟闹钟并发送通知，同时排定下一节课的提醒。
 */
class ClassReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val store = Store(appContext)
        if (!store.preference.classReminderOn) return

        val key = intent.getStringExtra(EXTRA_KEY).orEmpty()
        val startAt = intent.getLongExtra(EXTRA_START_AT, 0L)
        val date = intent.getStringExtra(EXTRA_DATE).orEmpty()
        val startTime = intent.getStringExtra(EXTRA_START_TIME).orEmpty()
        val endTime = intent.getStringExtra(EXTRA_END_TIME).orEmpty()
        val course = intent.getStringExtra(EXTRA_COURSE).orEmpty()
        val place = intent.getStringExtra(EXTRA_PLACE).orEmpty()

        val now = System.currentTimeMillis()
        if (key.isNotBlank() &&
            key != store.preference.lastClassReminderKey &&
            course.isNotBlank() &&
            (startAt <= 0L || now < startAt + 5 * 60_000L)
        ) {
            store.preference.lastClassReminderKey = key
            AppNotifier.notifyClass(
                context = appContext,
                course = course,
                place = place,
                startTime = startTime,
                endTime = endTime,
                date = date,
            )
        }
        ClassReminderScheduler.sync(appContext, store)
    }

    companion object {
        const val EXTRA_KEY = "key"
        const val EXTRA_START_AT = "start_at"
        const val EXTRA_DATE = "date"
        const val EXTRA_START_TIME = "start_time"
        const val EXTRA_END_TIME = "end_time"
        const val EXTRA_COURSE = "course"
        const val EXTRA_PLACE = "place"
    }
}
