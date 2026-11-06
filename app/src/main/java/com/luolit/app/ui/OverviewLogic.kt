package com.luolit.app.ui

import com.luolit.app.data.Lesson
import com.luolit.app.data.Week
import java.time.LocalDate
import java.time.LocalTime

/**
 * 概览页的纯逻辑：课时状态、学期进度、文案。
 *
 * 这些函数刻意不碰 Compose，方便在 JVM 单测里直接断言，
 * 界面层只负责把结果画出来。
 */

/** 一节课相对「现在」的位置。 */
enum class LessonPhase { Done, Ongoing, Upcoming }

/** 时间轴上的一条：课程 + 它此刻的状态。 */
data class TimelineEntry(
    val lesson: Lesson,
    val phase: LessonPhase,
)

/** 学期进度：当前第几周、总共几周、已过百分比、首尾日期。 */
data class SemesterProgress(
    /** 当前周在 weeks 里的下标（0 起）。 */
    val index: Int,
    val total: Int,
    /** 0..100 */
    val percent: Int,
    /** 当前周的教务周序号。 */
    val currentNo: Int,
    /** 学期第一周的周一。 */
    val firstDate: String,
    /** 学期最后一周的周日。 */
    val lastDate: String,
) {
    val elapsedWeeks: Int get() = (index + 1).coerceAtMost(total)
}

fun phaseOf(lesson: Lesson, now: Int): LessonPhase = when {
    now > lesson.endMinute -> LessonPhase.Done
    now >= lesson.startMinute -> LessonPhase.Ongoing
    else -> LessonPhase.Upcoming
}

/** 当天课程按开始时间排序后，标上各自状态。 */
fun timelineOf(lessons: List<Lesson>, now: Int): List<TimelineEntry> =
    lessons.sortedBy { it.startMinute }.map { TimelineEntry(it, phaseOf(it, now)) }

/** 正在上的那节课。 */
fun ongoingLesson(lessons: List<Lesson>, now: Int): Lesson? =
    lessons.sortedBy { it.startMinute }.firstOrNull { phaseOf(it, now) == LessonPhase.Ongoing }

/** 下一节还没开始的课。 */
fun nextLesson(lessons: List<Lesson>, now: Int): Lesson? =
    lessons.sortedBy { it.startMinute }.firstOrNull { it.startMinute > now }

/** 「25 分钟后」「2 小时 10 分后」，纯函数版本，便于测试。 */
fun deltaLabel(targetMinute: Int, now: Int): String {
    val diff = targetMinute - now
    if (diff <= 0) return "即将开始"
    if (diff < 60) return "$diff 分钟后"
    val h = diff / 60
    val m = diff % 60
    return if (m > 0) "$h 小时 $m 分后" else "$h 小时后"
}

/**
 * 学期进度。
 *
 * 优先按教务给出的 currentWeek 定位；找不到就退回「今天落在哪一周」；再不行取第一周。
 * 空课表返回 null，调用方据此不渲染卡片。
 */
fun semesterProgress(
    weeks: List<Week>,
    currentNo: Int,
    today: LocalDate = LocalDate.now(),
): SemesterProgress? {
    if (weeks.isEmpty()) return null
    var index = weeks.indexOfFirst { it.no == currentNo }
    if (index < 0) {
        val iso = today.toString()
        index = weeks.indexOfFirst { week -> week.days.any { it.date == iso } }
    }
    if (index < 0) index = 0
    val total = weeks.size
    val percent = Math.round((index + 1) * 100f / total)
    return SemesterProgress(
        index = index,
        total = total,
        percent = percent,
        currentNo = weeks[index].no,
        firstDate = weeks.first().monday,
        lastDate = weeks.last().sunday,
    )
}

/** 学期进度卡片右上角的灰字：「2026-2027 学年第一学期 · 已过 43%」。 */
fun progressLabel(termLabel: String, percent: Int): String {
    val term = termLabel.ifBlank { "本学期" }
    return "$term · 已过 $percent%"
}

/** 顶部实时状态：替代原来那行展示「下一节 xxx · 几分钟后」的提示条。 */
data class StatusHeadline(
    val title: String,
    val detail: String,
    /** 0 = 正常/进行中，1 = 已结束，2 = 没课 */
    val tone: Int,
)

fun headlineOf(lessons: List<Lesson>, now: Int): StatusHeadline {
    val ongoing = ongoingLesson(lessons, now)
    if (ongoing != null) {
        val left = (ongoing.endMinute - now).coerceAtLeast(0)
        return StatusHeadline(
            title = "正在上课 · ${ongoing.course}",
            detail = "${ongoing.startTime}–${ongoing.endTime} · " +
                (if (ongoing.place.isNotBlank()) "${ongoing.place} · " else "") +
                "还有 $left 分钟下课",
            tone = 0,
        )
    }
    val next = nextLesson(lessons, now)
    if (next != null) {
        return StatusHeadline(
            title = "下一节 · ${next.course}",
            detail = "${next.startTime} · ${deltaLabel(next.startMinute, now)} · " +
                (if (next.place.isNotBlank()) next.place else "地点待定"),
            tone = 0,
        )
    }
    if (lessons.isNotEmpty()) {
        val last = lessons.maxByOrNull { it.endMinute }!!
        return StatusHeadline(
            title = "今天的课已上完",
            detail = "共 ${lessons.size} 节 · ${last.endTime} 放学",
            tone = 1,
        )
    }
    return StatusHeadline(
        title = "今天没有课",
        detail = "没有排课，可以看看本周课表",
        tone = 2,
    )
}

/** 当前时间 HH:mm。 */
fun clockLabel(now: Int): String =
    "%d:%02d".format(now / 60, now % 60)

/** 便于测试注入时间。 */
fun nowMinuteOf(time: LocalTime = LocalTime.now()): Int = time.hour * 60 + time.minute
