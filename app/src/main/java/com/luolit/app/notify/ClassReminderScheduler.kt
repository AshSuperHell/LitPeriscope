package com.luolit.app.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.luolit.app.core.model.Snapshot
import com.luolit.app.data.Store
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 课前 15 分钟通知调度器：每次仅注册最近即将触发的一堂课，触发后再链式排下一堂。
 */
object ClassReminderScheduler {

    private const val REQUEST_CODE = 3101
    const val LEAD_MINUTES = 15L
    private const val RECHECK_INTERVAL_MS = 24 * 60 * 60_000L
    private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm")

    data class ClassReminder(
        val key: String,
        val triggerAt: Long,
        val startAt: Long,
        val date: String,
        val startTime: String,
        val endTime: String,
        val course: String,
        val place: String,
    )

    fun findNextReminder(
        snapshot: Snapshot?,
        nowMillis: Long,
        lastNotifiedKey: String = "",
        zone: ZoneId = ZoneId.systemDefault(),
        leadMinutes: Long = LEAD_MINUTES,
        windowDays: Long = 14L,
    ): ClassReminder? {
        val weeks = snapshot?.data?.weeks.orEmpty()
        if (weeks.isEmpty()) return null
        val maxTriggerAt = nowMillis + windowDays * 86_400_000L
        val seenKeys = HashSet<String>()
        var best: ClassReminder? = null

        for (week in weeks) {
            for (lesson in week.lessons) {
                val date = runCatching { LocalDate.parse(lesson.date) }.getOrNull() ?: continue
                val startTime = parseTime(lesson.startTime) ?: continue
                val key = "${lesson.date}|${lesson.startTime}|${lesson.course}"
                if (!seenKeys.add(key) || key == lastNotifiedKey) continue

                val startAt = LocalDateTime.of(date, startTime).atZone(zone).toInstant().toEpochMilli()
                val triggerAt = startAt - leadMinutes * 60_000L
                if (triggerAt <= nowMillis || triggerAt > maxTriggerAt) continue

                val candidate = ClassReminder(
                    key = key,
                    triggerAt = triggerAt,
                    startAt = startAt,
                    date = lesson.date,
                    startTime = lesson.startTime,
                    endTime = lesson.endTime,
                    course = lesson.course,
                    place = lesson.place,
                )
                if (best == null || candidate.triggerAt < best.triggerAt) {
                    best = candidate
                }
            }
        }
        return best
    }

    private fun parseTime(raw: String): LocalTime? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        return runCatching { LocalTime.parse(s, TIME_FMT) }.getOrNull()
    }

    fun sync(context: Context, store: Store) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        cancel(context, am)
        if (!store.preference.classReminderOn) return

        val now = System.currentTimeMillis()
        val next = findNextReminder(
            snapshot = store.readSnapshot(),
            nowMillis = now,
            lastNotifiedKey = store.preference.lastClassReminderKey,
        )
        val pi = buildPendingIntent(context, next)
        if (next == null) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, now + RECHECK_INTERVAL_MS, pi)
        } else {
            scheduleExactAlarm(am, next.triggerAt, pi)
        }
    }

    private fun cancel(context: Context, am: AlarmManager) {
        val intent = Intent(context, ClassReminderReceiver::class.java)
        val existing = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (existing != null) {
            am.cancel(existing)
            existing.cancel()
        }
    }

    private fun buildPendingIntent(context: Context, reminder: ClassReminder?): PendingIntent {
        val intent = Intent(context, ClassReminderReceiver::class.java).apply {
            if (reminder != null) {
                putExtra(ClassReminderReceiver.EXTRA_KEY, reminder.key)
                putExtra(ClassReminderReceiver.EXTRA_START_AT, reminder.startAt)
                putExtra(ClassReminderReceiver.EXTRA_DATE, reminder.date)
                putExtra(ClassReminderReceiver.EXTRA_START_TIME, reminder.startTime)
                putExtra(ClassReminderReceiver.EXTRA_END_TIME, reminder.endTime)
                putExtra(ClassReminderReceiver.EXTRA_COURSE, reminder.course)
                putExtra(ClassReminderReceiver.EXTRA_PLACE, reminder.place)
            }
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
