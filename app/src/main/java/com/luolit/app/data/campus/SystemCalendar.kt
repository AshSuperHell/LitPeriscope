package com.luolit.app.data.campus

import android.content.ContentResolver
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import com.luolit.app.model.DayTime
import com.luolit.app.model.ScheduledTask
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** 在后台线程读取系统日历的可见实例。前后各多查一天，覆盖按 UTC 存储的全天事件。 */
internal fun readCalendarTasks(resolver: ContentResolver, days: Long): List<ScheduledTask> {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val limit = today.plusDays(days)
    val columns = arrayOf(
        Instances.EVENT_ID, Instances.BEGIN, Instances.END, Events.TITLE,
        Events.ALL_DAY, Events.DESCRIPTION, Events.EVENT_LOCATION, Events.STATUS,
    )
    val cursor = checkNotNull(Instances.query(
        resolver, columns,
        today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        limit.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
    ))
    return cursor.use {
        buildList {
            while (it.moveToNext()) {
                if (it.getInt(7) == Events.STATUS_CANCELED) continue
                val note = listOfNotNull(
                    it.getString(5)?.trim()?.takeIf(String::isNotEmpty),
                    it.getString(6)?.trim()?.takeIf(String::isNotEmpty)?.let { location -> "地点：$location" },
                ).joinToString("\n")
                val task = calendarOccurrence(
                    it.getLong(0), it.getLong(1), it.getLong(2),
                    it.getString(3)?.trim().orEmpty(), it.getInt(4) != 0, note, zone,
                )
                if (task.endDay >= today.toEpochDay() && task.startDay < limit.toEpochDay()) add(task)
            }
        }.distinctBy { it.id }.sortedWith(compareBy({ it.startDay }, { it.startTime }, { it.name }))
    }
}

internal fun calendarOccurrence(
    eventId: Long,
    beginMillis: Long,
    endMillis: Long,
    title: String,
    allDay: Boolean,
    note: String,
    deviceZone: ZoneId,
): ScheduledTask {
    val zone = if (allDay) ZoneOffset.UTC else deviceZone
    val begin = Instant.ofEpochMilli(beginMillis).atZone(zone)
    val end = Instant.ofEpochMilli(endMillis.coerceAtLeast(beginMillis)).atZone(zone)
    val first = begin.toLocalDate().toEpochDay()
    // Android 的结束时间是开区间；午夜结束的日程不占第二天。
    val last = if (endMillis > beginMillis) end.minusNanos(1).toLocalDate().toEpochDay() else first
    val startTime = ScheduledTask.formatMinute(begin.hour * 60 + begin.minute)
    val endTime = ScheduledTask.formatMinute(end.hour * 60 + end.minute)
    val imported = ScheduledTask(
        id = "calendar:$eventId:$beginMillis",
        name = title.ifBlank { "未命名日程" },
        category = "系统日历",
        startDay = first,
        endDay = last,
        note = note,
    )
    if (allDay) return imported
    if (first == last && begin.toLocalDate() == end.toLocalDate()) {
        return imported.copy(startTime = startTime, endTime = endTime.takeIf { it > startTime }.orEmpty())
    }

    // 任务以日为单位排期，跨午夜的首尾保留各自的时间，中间完整日期沿用全天。
    val firstDay = DayTime(first, startTime, "23:59".takeIf { it > startTime }.orEmpty())
    val lastDay = if (last > first && last == end.toLocalDate().toEpochDay() && endTime > "00:00") {
        DayTime(last, "00:00", endTime)
    } else null
    return imported.copy(dayTimes = listOfNotNull(firstDay, lastDay))
}
