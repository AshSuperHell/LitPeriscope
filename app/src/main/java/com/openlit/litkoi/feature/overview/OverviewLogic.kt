package com.openlit.litkoi.feature.overview

import com.openlit.litkoi.core.data.jw.DataService
import com.openlit.litkoi.core.model.Exam
import com.openlit.litkoi.core.model.Lesson
import com.openlit.litkoi.core.model.TermCode
import com.openlit.litkoi.core.model.Week
import com.openlit.litkoi.core.model.mdLabel
import com.openlit.litkoi.core.model.weekdayLabel
import com.openlit.litkoi.model.NameMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit


enum class LessonPhase { Done, Ongoing, Upcoming }

data class TimelineEntry(
    val lesson: Lesson,
    val phase: LessonPhase,
)

data class SemesterProgress(
    val index: Int,
    val total: Int,
    val percent: Int,
    val currentNo: Int,
    val firstDate: String,
    val lastDate: String,
) {
    val elapsedWeeks: Int get() = (index + 1).coerceAtMost(total)
}

data class WeekLoad(
    val lessons: Int,
    val ratio: Float,
)

fun weekLoads(weeks: List<Week>): List<WeekLoad> {
    if (weeks.isEmpty()) return emptyList()
    val counts = weeks.map { it.lessons.size }
    val max = counts.max()
    val min = counts.min()
    if (max == min) return counts.map { WeekLoad(it, 1f) }
    val floor = 0.18f
    val span = (max - min).toFloat()
    return counts.map { WeekLoad(it, floor + (1f - floor) * (it - min) / span) }
}

fun phaseOf(lesson: Lesson, now: Int): LessonPhase = when {
    now > lesson.endMinute -> LessonPhase.Done
    now >= lesson.startMinute -> LessonPhase.Ongoing
    else -> LessonPhase.Upcoming
}

fun timelineOf(lessons: List<Lesson>, now: Int): List<TimelineEntry> =
    lessons.sortedBy { it.startMinute }.map { TimelineEntry(it, phaseOf(it, now)) }

fun ongoingLesson(lessons: List<Lesson>, now: Int): Lesson? =
    lessons.sortedBy { it.startMinute }.firstOrNull { phaseOf(it, now) == LessonPhase.Ongoing }

fun nextLesson(lessons: List<Lesson>, now: Int): Lesson? =
    lessons.sortedBy { it.startMinute }.firstOrNull { it.startMinute > now }

fun deltaLabel(targetMinute: Int, now: Int): String {
    val diff = targetMinute - now
    if (diff <= 0) return "即将开始"
    if (diff < 60) return "$diff 分钟后"
    val h = diff / 60
    val m = diff % 60
    return if (m > 0) "$h 小时 $m 分后" else "$h 小时后"
}

//优先按日期定位周次；教务 currentNo 在周末会提前加 1，不能作首选。
fun semesterProgress(
    weeks: List<Week>,
    currentNo: Int,
    today: LocalDate = LocalDate.now(),
): SemesterProgress? {
    if (weeks.isEmpty()) return null
    val iso = today.toString()
    var index = weeks.indexOfFirst { week -> week.days.any { it.date == iso } }
    if (index < 0) index = weeks.indexOfFirst { it.no == currentNo }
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

fun shortTermLabel(termLabel: String): String {
    val text = termLabel.trim()
    if (text.isEmpty()) return ""

    val span = Regex("(\\d{4})\\s*[-–—~至]\\s*(\\d{4})").find(text)
    val schoolYear = when {
        span != null -> "${span.groupValues[1]}-${span.groupValues[2]}"
        else -> Regex("(\\d{4})").find(text)?.groupValues?.get(1) ?: return text
    }

    val half = when {
        text.contains("第一学期") || text.contains("上学期") -> "S1"
        text.contains("第二学期") || text.contains("下学期") -> "S2"
        else -> {
            val tail = Regex("(\\d)\\s*$").find(text)
            when (tail?.groupValues?.get(1)) {
                "1" -> "S1"
                "2" -> "S2"
                else -> return text
            }
        }
    }
    return "$schoolYear-$half"
}

data class StatusHeadline(
    val title: String,
    val detail: String,
    val badge: String,
    val tone: Int,
)

fun remainingLabel(minutes: Int): String {
    val left = minutes.coerceAtLeast(0)
    if (left <= 0) return "即将下课"
    if (left < 60) return "还剩 $left 分"
    val h = left / 60
    val m = left % 60
    return if (m > 0) "还剩 $h 小时 $m 分" else "还剩 $h 小时"
}

fun headlineOf(lessons: List<Lesson>, now: Int): StatusHeadline {
    val ongoing = ongoingLesson(lessons, now)
    if (ongoing != null) {
        return StatusHeadline(
            title = "正在上课 · ${ongoing.course}",
            detail = "${ongoing.startTime}–${ongoing.endTime} · " +
                (if (ongoing.place.isNotBlank()) ongoing.place else "地点待定"),
            badge = remainingLabel(ongoing.endMinute - now),
            tone = 0,
        )
    }
    val next = nextLesson(lessons, now)
    if (next != null) {
        return StatusHeadline(
            title = "下一节 · ${next.course}",
            detail = "${next.startTime}–${next.endTime} · " +
                (if (next.place.isNotBlank()) next.place else "地点待定"),
            badge = deltaLabel(next.startMinute, now),
            tone = 0,
        )
    }
    if (lessons.isNotEmpty()) {
        val last = lessons.maxByOrNull { it.endMinute }!!
        return StatusHeadline(
            title = "今天的课已上完",
            detail = "共 ${lessons.size} 节 · ${last.endTime} 放学",
            badge = "",
            tone = 1,
        )
    }
    return StatusHeadline(
        title = "今天没有课",
        detail = "没有排课，可以看看本周课表",
        badge = "",
        tone = 2,
    )
}


//只在「今天的课上完 / 今天没课」时用得上，但必须扫全学期课表：下一节可能在后天，也可能在下周（周五上完课后的「下次」就是下周一）。
data class NextClassDay(
    val date: LocalDate,
    val lessons: List<Lesson>,
    val daysAhead: Int,
) {
    val first: Lesson get() = lessons.first()
}

fun nextClassDay(
    weeks: List<Week>,
    today: LocalDate = LocalDate.now(),
    now: Int = nowMinuteOf(),
): NextClassDay? {
    if (weeks.isEmpty()) return null
    val todayIso = today.toString()
    val upcoming = weeks.asSequence()
        .flatMap { week -> week.lessons.asSequence() }
        .filter { it.date > todayIso || (it.date == todayIso && it.startMinute > now) }
        .toList()
    if (upcoming.isEmpty()) return null
    val date = upcoming.minOf { it.date }
    val picked = LocalDate.parse(date)
    return NextClassDay(
        date = picked,
        lessons = upcoming.filter { it.date == date }.sortedBy { it.startMinute },
        daysAhead = ChronoUnit.DAYS.between(today, picked).toInt(),
    )
}

fun nextDayLabel(date: LocalDate, today: LocalDate = LocalDate.now()): String {
    val days = ChronoUnit.DAYS.between(today, date).toInt()
    val head = when (days) {
        0 -> "今天"
        1 -> "明天"
        2 -> "后天"
        else -> weekdayLabel(date.dayOfWeek.value - 1)
    }
    return "$head ${date.mdLabel()}"
}

fun clockLabel(now: Int): String =
    "%d:%02d".format(now / 60, now % 60)


data class ExamCountdown(
    val exam: Exam,
    val daysAhead: Int,
) {
    fun running(now: Int): Boolean = daysAhead == 0 && exam.startMinute <= now
}

//只留「还没考完」的：今天已经结束的那场不该继续挂着倒计时，否则考完当天卡片还赖在那儿说「今天」。
fun upcomingExams(
    exams: List<Exam>,
    today: LocalDate = LocalDate.now(),
    now: Int = nowMinuteOf(),
    limit: Int = 3,
): List<ExamCountdown> {
    if (exams.isEmpty() || limit <= 0) return emptyList()
    val todayIso = today.toString()
    return exams.asSequence()
        .mapNotNull { exam ->
            val date = try {
                LocalDate.parse(exam.date)
            } catch (e: DateTimeParseException) {
                null
            } ?: return@mapNotNull null
            if (exam.date < todayIso) return@mapNotNull null
            if (exam.date == todayIso && exam.endMinute <= now) return@mapNotNull null
            ExamCountdown(exam, ChronoUnit.DAYS.between(today, date).toInt())
        }
        .sortedWith(compareBy({ it.exam.date }, { it.exam.startMinute }, { it.exam.course }))
        .take(limit)
        .toList()
}

fun nowMinuteOf(time: LocalTime = LocalTime.now()): Int = time.hour * 60 + time.minute

//返回的 cam 恒为 1 或 2 行，保证所有卡片的文字块高度一致。
data class PlaceParts(
    val campus: String,
    val room: String,
) {
    val lines: List<String> get() = when {
        campus.isBlank() -> if (room.isBlank()) emptyList() else listOf(room)
        room.isBlank() -> listOf(campus)
        else -> listOf(campus, room)
    }
}

private val CAMPUS_SUFFIXES = listOf("校区", "校区本部", "学院", "教学区", "本部")

fun placePartsOf(place: String): PlaceParts {
    val text = place.trim()
    if (text.isEmpty()) return PlaceParts("", "")

    val space = text.indexOf(' ')
    if (space > 0 && space < text.lastIndex) {
        val campus = text.substring(0, space).trim()
        val room = text.substring(space + 1).trim()
        if (campus.isNotEmpty() && room.isNotEmpty()) return PlaceParts(campus, room)
    }

    CAMPUS_SUFFIXES.forEach { suffix ->
        val idx = text.indexOf(suffix)
        if (idx >= 0) {
            val cut = idx + suffix.length
            if (cut < text.length) {
                val campus = text.substring(0, cut).trim()
                val room = text.substring(cut).trim()
                if (campus.isNotEmpty() && room.isNotEmpty()) return PlaceParts(campus, room)
            }
        }
    }

    if (CAMPUS_SUFFIXES.any { text.endsWith(it) }) {
        return PlaceParts(text, "")
    }

    return PlaceParts("", text)
}


fun termKey(code: String): String = TermCode.key(code)

fun termDisplay(code: String): String = TermCode.key(code)

fun mergeTerms(examCodes: List<String>, gradeCodes: List<String>): List<String> =
    TermCode.merge(examCodes, gradeCodes)


private const val LINE_HEIGHT_DP = 18f

private const val CARD_PADDING_DP = 8f

//课程名 1 行 + 地点行数（最多 2 行），保证不把文字挤掉。
fun cardHeightFor(lesson: Lesson): Float {
    val placeLineCount = placePartsOf(lesson.place).lines.size
    val lines = 1f + placeLineCount
    return lines * LINE_HEIGHT_DP + CARD_PADDING_DP
}

//思路：每节课的纵向高度 = 课程时长 × 缩放系数，这个高度必须装得下它的文字。
//minScale 是最紧凑时的基准，maxScale 防止课特别短时把整张表拉得过长。
fun autoScale(
    lessons: List<Lesson>,
    minScale: Float = 1.0f,
    maxScale: Float = 1.5f,
): Float {
    var scale = minScale
    lessons.forEach { lesson ->
        val duration = lesson.endMinute - lesson.startMinute
        if (duration <= 0) return@forEach
        val required = cardHeightFor(lesson) / duration
        if (required > scale) scale = required
    }
    return scale.coerceAtMost(maxScale)
}


sealed interface AxisNode {
    data class LessonNode(val entry: TimelineEntry) : AxisNode

    data class NowNode(val atMinute: Int, val free: Boolean) : AxisNode
}

fun isFreeNow(lessons: List<Lesson>, now: Int): Boolean =
    lessons.none { now >= it.startMinute && now <= it.endMinute }

fun todayAxis(lessons: List<Lesson>, now: Int): List<AxisNode> {
    val entries = timelineOf(lessons, now)
    if (entries.isEmpty()) {
        return listOf(AxisNode.NowNode(now, free = true))
    }
    if (entries.any { it.phase == LessonPhase.Ongoing }) {
        return entries.map { AxisNode.LessonNode(it) }
    }
    val free = isFreeNow(lessons, now)
    val out = ArrayList<AxisNode>(entries.size + 1)
    var placed = false
    entries.forEach { entry ->
        if (!placed && now < entry.lesson.startMinute) {
            out.add(AxisNode.NowNode(now, free))
            placed = true
        }
        out.add(AxisNode.LessonNode(entry))
    }
    if (!placed) out.add(AxisNode.NowNode(now, free))
    return out
}

//一律回落到「同学」，第一行大字是每天第一眼看到的东西，宁可朴素，也不能是空白、半个学号或一个「null」。
internal fun overviewName(mode: NameMode, nickname: String, realName: String?): String {
    val real = realName?.trim().orEmpty()
    val nick = nickname.trim()
    return when (mode) {
        NameMode.Real -> real.ifEmpty { "同学" }
        NameMode.Nick -> nick.ifEmpty { "同学" }
    }
}
