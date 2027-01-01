package com.openlit.litkoi.widget

import android.content.Context
import com.openlit.litkoi.core.data.FileSnapshotStorage
import com.openlit.litkoi.core.model.CourseColor
import com.openlit.litkoi.core.model.Lesson
import com.openlit.litkoi.core.model.ScheduleWeeks
import com.openlit.litkoi.core.model.TimetableData
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

object WidgetRows {

    const val TODAY = 0
    const val TOMORROW = 1

    const val SCAN_DAYS = 15

    enum class LessonState {
        ONGOING,
        UPCOMING,
        ENDED,
    }

    data class Row(
        val title: String,
        val time: String,
        val startTime: String,
        val endTime: String,
        val place: String,
        val sectionLabel: String,
        val toneIndex: Int,
        val state: LessonState,
        val isNext: Boolean,
    )

    data class DaySummary(
        val weekNo: Int,
        val totalCount: Int,
        val remainingCount: Int,
        val tomorrowCount: Int,
        val tomorrowFirstStart: String,
    )

    private val CAMPUS_SUFFIXES = listOf("校区本部", "校区", "教学区", "本部")
    private val WEEK_CHARS = "一二三四五六日"


    fun headline(day: LocalDate): String =
        if (LocalDate.now() == day) {
            "${dateLabel(day)}  ${weekLabel(day)}"
        } else {
            upcomingHeadline(day)
        }

    fun subtitleLabel(summary: DaySummary): String {
        val prefix = if (summary.weekNo > 0) "第${summary.weekNo}周 · " else ""
        return when {
            summary.totalCount == 0 -> prefix + "今日无课"
            summary.remainingCount == 0 -> prefix + "今日 ${summary.totalCount} 节已结束"
            summary.remainingCount < summary.totalCount ->
                prefix + "剩 ${summary.remainingCount} 节 / 共 ${summary.totalCount} 节"
            else -> prefix + "共 ${summary.totalCount} 节"
        }
    }

    fun dualSubtitleLabel(summary: DaySummary): String {
        val prefix = if (summary.weekNo > 0) "第${summary.weekNo}周 · " else ""
        return when {
            summary.totalCount == 0 -> prefix + "今日无课"
            summary.remainingCount == 0 -> prefix + "今日 ${summary.totalCount} 节已结束"
            summary.remainingCount < summary.totalCount ->
                prefix + "剩 ${summary.remainingCount}/${summary.totalCount} 节"
            else -> prefix + "共 ${summary.totalCount} 节"
        }
    }

    fun emptyLabel(): String = "接下来两周都没有课"

    fun emptySubLabel(): String = "课表同步后会自动出现"

    fun stripCampus(place: String?): String {
        if (place == null) return ""
        val trimmed = place.trim()
        if (trimmed.isEmpty()) return ""
        for (suffix in CAMPUS_SUFFIXES) {
            val idx = trimmed.indexOf(suffix)
            if (idx < 0) continue
            val rest = trimmed.substring(idx + suffix.length)
            val clean = rest.trimStart(' ', '\t', '-', '·', '—', '/', ':', '：').trim()
            return clean.ifEmpty { trimmed }
        }
        return trimmed
    }

    fun compactMeta(row: Row): String = when {
        row.time.isEmpty() -> row.place
        row.place.isEmpty() -> row.time
        else -> "${row.time} · ${row.place}"
    }

    fun wideMeta(row: Row): String = when {
        row.place.isEmpty() -> row.sectionLabel
        row.sectionLabel.isEmpty() -> row.place
        else -> "${row.place} · ${row.sectionLabel}"
    }

    fun relativeLabel(day: LocalDate): String {
        val today = LocalDate.now()
        val diff = ChronoUnit.DAYS.between(today, day)
        return when {
            diff < 0 -> ""
            diff == 0L -> "今天"
            diff == 1L -> "明天"
            diff == 2L -> "后天"
            sameWeek(today, day) -> "本周" + weekChar(day)
            sameWeek(today.plusWeeks(1), day) -> "下周" + weekChar(day)
            else -> ""
        }
    }

    fun upcomingHeadline(day: LocalDate): String {
        val rel = relativeLabel(day)
        val date = dateLabel(day)
        return when {
            rel.isEmpty() -> "$date ${weekLabel(day)}"
            rel.startsWith("本周") || rel.startsWith("下周") -> "$rel $date"
            else -> "$rel $date ${weekLabel(day)}"
        }
    }

    fun upcomingSubtitle(summary: DaySummary): String {
        val prefix = if (summary.weekNo > 0) "第${summary.weekNo}周 · " else ""
        return prefix + "共 ${summary.totalCount} 节"
    }

    fun weekChar(day: LocalDate): String = WEEK_CHARS[day.dayOfWeek.value - 1].toString()

    fun dateLabel(day: LocalDate): String = "${day.monthValue}/${day.dayOfMonth}"

    fun weekLabel(day: LocalDate): String = "周" + WEEK_CHARS[day.dayOfWeek.value - 1]

    fun courseTone(name: String?): Int {
        if (name.isNullOrEmpty()) return 1
        return CourseColor.slotOf(name) + 1
    }


    fun build(context: Context, offset: Int): List<Row> = build(context, offset, LocalTime.now())

    fun build(context: Context, offset: Int, now: LocalTime?): List<Row> =
        buildRowsFromLessons(lessonsOn(context, dayAt(offset)), offset == TODAY, now)

    fun summarize(context: Context, offset: Int): DaySummary =
        summarize(context, offset, LocalTime.now())

    fun summarize(context: Context, offset: Int, now: LocalTime?): DaySummary {
        val isToday = offset == TODAY
        val targetDay = dayAt(offset)
        val data = load(context)

        val weekNo = findWeekNo(data, targetDay)
        val rows = buildRowsFromLessons(lessonsFromData(data, targetDay), isToday, now)
        val remaining = rows.count { it.state != LessonState.ENDED }

        var tomorrowCount = 0
        var tomorrowFirst = ""
        if (isToday) {
            val tomorrowLessons = lessonsFromData(data, dayAt(TOMORROW))
            tomorrowCount = tomorrowLessons.size
            if (tomorrowLessons.isNotEmpty()) {
                tomorrowFirst = tomorrowLessons[0].startTime
            }
        }

        return DaySummary(weekNo, rows.size, remaining, tomorrowCount, tomorrowFirst)
    }

    fun hasLesson(context: Context, offset: Int): Boolean =
        lessonsOn(context, dayAt(offset)).isNotEmpty()

    //任意偏移：今天没课时要往后滚到「下次课程」，所以查询不能再夹在 0/1 两天里

    //一次读盘，后面所有查询都基于它；否则一次渲染要解析四五遍快照。
    fun load(context: Context): TimetableData? = runCatching {
        FileSnapshotStorage(File(context.filesDir, "snapshot.json")).read()?.data
    }.getOrNull()

    fun dayAt(offset: Int): LocalDate = LocalDate.now().plusDays(maxOf(0, offset).toLong())

    fun rowsAt(data: TimetableData?, offset: Int): List<Row> = rowsAt(data, offset, LocalTime.now())

    fun rowsAt(data: TimetableData?, offset: Int, now: LocalTime?): List<Row> =
        buildRowsFromLessons(lessonsFromData(data, dayAt(offset)), offset == TODAY, now)

    fun summaryAt(data: TimetableData?, offset: Int): DaySummary =
        summaryAt(data, offset, LocalTime.now())

    fun summaryAt(data: TimetableData?, offset: Int, now: LocalTime?): DaySummary {
        val rows = rowsAt(data, offset, now)
        val remaining = rows.count { it.state != LessonState.ENDED }
        var tomorrowCount = 0
        var tomorrowFirst = ""
        if (offset == TODAY) {
            val next = lessonsFromData(data, dayAt(TOMORROW))
            tomorrowCount = next.size
            if (next.isNotEmpty()) tomorrowFirst = next[0].startTime
        }
        return DaySummary(
            weekNo = findWeekNo(data, dayAt(offset)),
            totalCount = rows.size,
            remainingCount = remaining,
            tomorrowCount = tomorrowCount,
            tomorrowFirstStart = tomorrowFirst,
        )
    }

    //只认快照里真的存在的课程：教务放假、课表为空时不能凭空编一个日子出来。
    fun upcomingLessonOffsets(data: TimetableData?, fromOffset: Int, limit: Int): List<Int> {
        if (data == null) return emptyList()
        val out = ArrayList<Int>()
        var i = maxOf(0, fromOffset)
        while (i < SCAN_DAYS && out.size < limit) {
            if (lessonsFromData(data, dayAt(i)).isNotEmpty()) out.add(i)
            i++
        }
        return out
    }


    private fun sameWeek(a: LocalDate, b: LocalDate): Boolean =
        a.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) ==
            b.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    private fun buildRowsFromLessons(
        lessons: List<Lesson>,
        isToday: Boolean,
        now: LocalTime?,
    ): List<Row> {
        val active = ArrayList<Row>(lessons.size)
        val ended = ArrayList<Row>()
        var nextAssigned = false

        for (lesson in lessons) {
            val course = lesson.course.ifBlank { "课程" }
            val start = lesson.startTime
            val end = lesson.endTime
            val place = stripCampus(lesson.place)
            val sectionLabel = buildSectionLabel(lesson)
            val tone = courseTone(course)

            val time = when {
                start.isEmpty() && end.isEmpty() -> ""
                end.isEmpty() -> start
                else -> "$start–$end"
            }

            val state = resolveState(start, end, isToday, now)
            val isNext = isToday && state == LessonState.UPCOMING && !nextAssigned
            if (isNext) nextAssigned = true

            val row = Row(course, time, start, end, place, sectionLabel, tone, state, isNext)
            if (isToday && state == LessonState.ENDED) ended.add(row) else active.add(row)
        }

        return active + ended
    }

    private fun resolveState(
        startStr: String,
        endStr: String,
        isToday: Boolean,
        now: LocalTime?,
    ): LessonState {
        if (!isToday || now == null) return LessonState.UPCOMING
        val start = parseTime(startStr)
        val end = parseTime(endStr)
        if (start != null && end != null) {
            return when {
                !now.isBefore(start) && now.isBefore(end) -> LessonState.ONGOING
                now.isBefore(start) -> LessonState.UPCOMING
                else -> LessonState.ENDED
            }
        }
        if (start != null) {
            return if (now.isBefore(start)) LessonState.UPCOMING else LessonState.ENDED
        }
        return LessonState.UPCOMING
    }

    private fun parseTime(hhmm: String?): LocalTime? {
        if (hhmm.isNullOrEmpty()) return null
        return runCatching {
            val parts = hhmm.split(":")
            if (parts.size < 2) return null
            LocalTime.of(parts[0].trim().toInt(), parts[1].trim().toInt())
        }.getOrNull()
    }

    private fun buildSectionLabel(lesson: Lesson): String {
        val startSec = lesson.startSection
        val endSec = lesson.endSection
        if (startSec <= 0) return ""
        return if (endSec > startSec) {
            "${pad2(startSec)}-${pad2(endSec)}节"
        } else {
            "${pad2(startSec)}节"
        }
    }

    private fun pad2(value: Int): String = if (value < 10) "0$value" else value.toString()

    private fun findWeekNo(data: TimetableData?, day: LocalDate): Int {
        if (data == null) return 0
        val target = day.toString()
        val weeks = ScheduleWeeks.pad(data.weeks)
        val week = weeks.firstOrNull { week ->
            week.days.any { it.date == target } || week.lessons.any { it.date == target }
        }
        return week?.no ?: data.currentWeek
    }

    private fun lessonsOn(context: Context, day: LocalDate): List<Lesson> =
        lessonsFromData(load(context), day)

    private fun lessonsFromData(data: TimetableData?, day: LocalDate): List<Lesson> {
        if (data == null) return emptyList()
        val target = day.toString()
        return data.weeks
            .flatMap { week -> week.lessonsOn(target) }
            .sortedWith(compareBy({ it.startMinute }, { it.startSection }))
    }
}
