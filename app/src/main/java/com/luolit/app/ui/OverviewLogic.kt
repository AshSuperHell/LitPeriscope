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

// ---------------------------------------------------------------------------
// 课表时间轴范围
// ---------------------------------------------------------------------------

/**
 * 课表纵向时间范围（分钟）。
 *
 * 不写死 8:00–18:00：教务完全可能排早于 8 点或晚于 18 点的课，
 * 硬裁剪会把课直接吃掉。这里取「课程实际最早开始 / 最晚结束」再留出余量。
 */
data class DayBounds(
    val startMinute: Int,
    val endMinute: Int,
) {
    val totalMinutes: Int get() = (endMinute - startMinute).coerceAtLeast(0)

    fun fractionOf(minute: Int): Float =
        if (totalMinutes <= 0) 0f
        else ((minute - startMinute).toFloat() / totalMinutes).coerceIn(0f, 1f)

    /** 整点刻度：只列出真正落在范围内的整点。 */
    fun hourMarks(): List<Int> {
        if (endMinute <= startMinute) return emptyList()
        val first = ((startMinute + 59) / 60) * 60
        val out = ArrayList<Int>()
        var m = first
        while (m <= endMinute) {
            out.add(m)
            m += 60
        }
        return out
    }
}

/** 课表里的一段占位：要么是真实时长的区间，要么是被折叠的空白。 */
data class TimeSlot(
    val from: Int,
    val to: Int,
    /** 被折叠的空白段：高度固定为一小截，不按真实时长铺开。 */
    val collapsed: Boolean,
)

/** 折叠空档的判定阈值：超过 40 分钟没课就压缩。 */
private const val COLLAPSE_MIN_GAP = 40

/**
 * 把时间轴切成「课程区间」与「空白区间」，并标出哪些空白要被压缩。
 *
 * 午休 11:30–14:30 这种大空档如果按真实比例铺开，会把整张课表撑成两大片空白。
 * 压缩后只留一小截，视觉上仍然看得出「这里有一段空」，但不占地方。
 */
fun timeSlotsOf(bounds: DayBounds, lessons: List<Lesson>): List<TimeSlot> {
    if (bounds.totalMinutes <= 0) return emptyList()

    // 课程占用区间，裁到范围内并合并重叠
    val busy = lessons.mapNotNull { l ->
        val from = l.startMinute.coerceIn(bounds.startMinute, bounds.endMinute)
        val to = l.endMinute.coerceIn(bounds.startMinute, bounds.endMinute)
        if (to > from) from to to else null
    }.sortedBy { it.first }.fold(mutableListOf<Pair<Int, Int>>()) { acc, (from, to) ->
        val last = acc.lastOrNull()
        if (last != null && from <= last.second) {
            // 与上一段重叠或相接：合并
            acc[acc.lastIndex] = last.first to maxOf(last.second, to)
        } else {
            acc.add(from to to)
        }
        acc
    }

    val out = ArrayList<TimeSlot>()
    var cursor = bounds.startMinute
    for ((from, to) in busy) {
        if (from > cursor) out.add(gapSlot(cursor, from))
        out.add(TimeSlot(from, to, collapsed = false))
        cursor = to
    }
    if (cursor < bounds.endMinute) out.add(gapSlot(cursor, bounds.endMinute))
    return out
}

private fun gapSlot(from: Int, to: Int): TimeSlot {
    val span = to - from
    return TimeSlot(from, to, collapsed = span >= COLLAPSE_MIN_GAP)
}

/**
 * 折叠空档固定占多少分钟的高度当量（仅用于换算，不是真实时间）。
 *
 * 取 22 而不是极小值：午休那一段要留出可见的间距，
 * 否则上午最后一节的结束时间和下午第一节的开始时间会挤在一起。
 */
private const val COLLAPSED_GAP_HEIGHT_MINUTES = 22

/**
 * 时间轴布局：把分钟映射成纵向位置。
 *
 * 真实区间按真实时长走，被折叠的空档按固定高度当量计算，
 * 这样午休那一段只占一点点，课程之间不会出现大片空白。
 */
class TimelineLayout(
    private val slots: List<TimeSlot>,
) {
    /** 每段在「有效分钟坐标」里的起点。 */
    private val starts: IntArray = IntArray(slots.size)
    /** 整条时间轴的有效分钟总长。 */
    val effectiveMinutes: Int

    init {
        var acc = 0
        slots.forEachIndexed { i, slot ->
            starts[i] = acc
            acc += effectiveSpan(slot)
        }
        effectiveMinutes = acc.coerceAtLeast(1)
    }

    private fun effectiveSpan(slot: TimeSlot): Int =
        if (slot.collapsed) COLLAPSED_GAP_HEIGHT_MINUTES else (slot.to - slot.from)

    /** 某个时刻在整条轴上的 0..1 位置。 */
    fun fractionOf(minute: Int): Float {
        if (slots.isEmpty()) return 0f
        val idx = slots.indexOfFirst { minute >= it.from && minute <= it.to }
            .let { if (it >= 0) it else slots.lastIndex }
        val slot = slots[idx]
        val span = effectiveSpan(slot)
        val ratio = if (slot.to <= slot.from) 0f
        else ((minute - slot.from).toFloat() / (slot.to - slot.from)).coerceIn(0f, 1f)
        val pos = starts[idx] + span * ratio
        return (pos.toFloat() / effectiveMinutes).coerceIn(0f, 1f)
    }

    /** 某段区间的上下边界（0..1），用于摆课程卡。 */
    fun rangeOf(fromMinute: Int, toMinute: Int): Pair<Float, Float> =
        fractionOf(fromMinute) to fractionOf(toMinute)

    /** 刻度是否落在折叠区里——折叠区不画刻度，避免刻度挤在一起。 */
    fun isCollapsedAt(minute: Int): Boolean =
        slots.any { it.collapsed && minute > it.from && minute < it.to }
}

/** 默认作息参考范围，但会被实际课程撑开。 */
private const val DEFAULT_DAY_START = 8 * 60
private const val DEFAULT_DAY_END = 18 * 60 + 10

/** 上下各留一点边距，避免顶部/底部刻度贴边被裁。 */
private const val TOP_PADDING_MINUTES = 15
private const val BOTTOM_PADDING_MINUTES = 25

/**
 * 按当周课程算出纵向时间范围。
 *
 * 有课时以课程实际时间向外留余量；没课时退回默认作息。
 */
fun dayBoundsOf(lessons: List<Lesson>): DayBounds {
    if (lessons.isEmpty()) {
        return DayBounds(DEFAULT_DAY_START, DEFAULT_DAY_END)
    }
    val earliest = lessons.minOf { it.startMinute }
    val latest = lessons.maxOf { it.endMinute }
    val start = (minOf(DEFAULT_DAY_START, earliest) - TOP_PADDING_MINUTES)
        .let { if (it < 0) 0 else it }
    val end = maxOf(DEFAULT_DAY_END, latest) + BOTTOM_PADDING_MINUTES
    return DayBounds(start, end)
}

/**
 * 把教室地点拆成固定的两行：校区 / 教室号。
 *
 * 不能依赖 Text 自动换行——「开元校区 XA1」字数少能挤进一行，
 * 「开元校区 XD415」挤不进就折成两行，结果同样大小的卡片
 * 有的地点显示一行、有的显示两行，整体参差不齐。
 *
 * 这里统一按最后一个空格拆开：第一行校区，第二行教室号，
 * 所有卡片的地点文字块高度一致。
 */
fun placeLines(place: String): List<String> {
    val text = place.trim()
    if (text.isEmpty()) return emptyList()
    val idx = text.lastIndexOf(' ')
    // 只有一段（如「地点待定」）：原样一行
    if (idx <= 0 || idx == text.lastIndex) return listOf(text)
    val campus = text.substring(0, idx).trim()
    val room = text.substring(idx + 1).trim()
    if (campus.isEmpty() || room.isEmpty()) return listOf(text)
    return listOf(campus, room)
}

/** 刻度文案：8:00 → "08:00"。 */
fun hourLabel(minute: Int): String = "%02d:00".format(minute / 60)

// ---------------------------------------------------------------------------
// 课表纵向缩放：按文字行数自动决定每分钟占多少 dp
// ---------------------------------------------------------------------------

/** 课程卡里一行文字的高度估算（labelSmall 行高约 17dp，留一点余量）。 */
private const val LINE_HEIGHT_DP = 18f

/** 课程卡上下内边距合计。 */
private const val CARD_PADDING_DP = 8f

/**
 * 一节课的卡片最少需要多高。
 *
 * 课程名 1 行 + 地点固定 2 行（校区 / 教室号），保证所有卡片文字块同样高。
 */
fun cardHeightFor(lesson: Lesson): Float {
    val placeLineCount = placeLines(lesson.place).size
    val lines = 1f + placeLineCount
    return lines * LINE_HEIGHT_DP + CARD_PADDING_DP
}

/**
 * 按文字行数反推「有效分钟 → dp」的缩放系数。
 *
 * 思路：每节课的纵向高度 = 课程时长 × 缩放系数，这个高度必须装得下它的文字。
 * 于是对每节课算出 `需要的高度 / 时长`，取最大值作为缩放系数——
 * 这样最短的那节课也不会把文字挤掉，长的课自然更宽松。
 *
 * [minScale] 是最紧凑时的基准，[maxScale] 防止课特别短时把整张表拉得过长。
 */
fun autoScale(
    lessons: List<Lesson>,
    minScale: Float = 1.0f,
    maxScale: Float = 2.6f,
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

// ---------------------------------------------------------------------------
// 今日课程导航轴（时间轴）的显示模型
// ---------------------------------------------------------------------------

/**
 * 时间轴上的一个节点。
 *
 * 只有两种节点：课程、此刻。**空档不占节点**——没课就是没课，
 * 不需要画一行东西占住位置。
 */
sealed interface AxisNode {
    data class LessonNode(val entry: TimelineEntry) : AxisNode

    /**
     * 此刻。[free] 表示此刻没课（课间 / 饭点 / 今天课上完了）。
     * FREE 是「此刻空闲」这个状态，永远跟着此刻走，不单独成行。
     */
    data class NowNode(val atMinute: Int, val free: Boolean) : AxisNode
}

/** 此刻是否空闲：不在任何一节课的时间区间内。 */
fun isFreeNow(lessons: List<Lesson>, now: Int): Boolean =
    lessons.none { now >= it.startMinute && now <= it.endMinute }

/**
 * 生成今日课程导航轴。
 *
 * 规则：
 *  1. 课程按开始时间升序排列，每节课一个节点；
 *  2. 全轴只有一个「此刻」节点，按时间顺序插入：
 *     - 现在早于某节课 → 插在那节课之前；
 *     - 现在在所有课之后 → 插在最后；
 *  3. 「此刻」是否显示 FREE 由 [isFreeNow] 决定，与空档长度无关。
 */
fun todayAxis(lessons: List<Lesson>, now: Int): List<AxisNode> {
    val entries = timelineOf(lessons, now)
    if (entries.isEmpty()) {
        // 今天没课：也只有一个「此刻」节点，且标记为空闲
        return listOf(AxisNode.NowNode(now, free = true))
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

