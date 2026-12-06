package com.luolit.app.feature.schedule

import kotlin.math.max
import kotlin.math.min

/**
 * 整周课表网格的纵向时间轴排版算法（纯 Kotlin，不依赖 Android 框架，可直接 JVM 单测）。
 *
 * 沿用 master 分支的时间轴思路，不是死板的 12 个等高节次格子，而是按有效分钟定位：
 * 1. 先算出这一周实际的时间范围（最早开课前留 15 分钟余量，最晚下课后留 25 分钟余量）；
 * 2. 把时间轴切成「有课段 / 空档段」，超过 40 分钟的空档（如午休 11:40–14:30）压缩成固定当量；
 * 3. 每节课按有效分钟比例落位，短课也不会挤掉课程名和教室号，中午也不会留出一整块大空白。
 */

/** 超过这么久没课，就把这段空档压缩。 */
private const val COLLAPSE_MIN_GAP = 40

/** 被压缩的空档在纵向高度上等价于多少分钟。 */
private const val COLLAPSED_GAP_HEIGHT_MINUTES = 22

private const val DEFAULT_DAY_START = 8 * 60
private const val DEFAULT_DAY_END = 18 * 60 + 10
private const val TOP_PADDING_MINUTES = 15
private const val BOTTOM_PADDING_MINUTES = 25

/** 竖屏紧凑课程块的最低目标高度（dp）：保证课程名 2-3 行 + 精简教室号能装下。 */
private const val COMPACT_CARD_MIN_HEIGHT_DP = 82f

/** 一周的纵向时间边界（分钟）。 */
data class ScheduleDayBounds(
    val startMinute: Int,
    val endMinute: Int,
)

/** 时间轴上的一段区间：[collapsed] 为 true 时按固定当量压缩显示。 */
data class ScheduleTimeSlot(
    val fromMinute: Int,
    val toMinute: Int,
    val collapsed: Boolean,
)

/** 左侧时间刻度项。 */
data class ScheduleTimeMark(
    val startMinute: Int,
    val sectionLabel: String,
    val startTime: String,
    val endTime: String,
    val topFraction: Float,
)

/** 分钟 → 纵向位置（0f..1f）。压扁的空档按固定当量算，其余按真实时长。 */
class ScheduleGridTimeline(val slots: List<ScheduleTimeSlot>) {
    private val starts: IntArray = IntArray(slots.size)
    val effectiveMinutes: Int

    init {
        var acc = 0
        for (i in slots.indices) {
            starts[i] = acc
            acc += spanOf(slots[i])
        }
        effectiveMinutes = max(1, acc)
    }

    fun fractionOf(minute: Int): Float {
        if (slots.isEmpty()) return 0f
        var idx = slots.indexOfFirst { minute in it.fromMinute..it.toMinute }
        if (idx < 0) {
            idx = if (minute < slots.first().fromMinute) 0 else slots.lastIndex
        }
        val slot = slots[idx]
        val span = spanOf(slot)
        val ratio = if (slot.toMinute <= slot.fromMinute) {
            0f
        } else {
            ((minute - slot.fromMinute).toFloat() / (slot.toMinute - slot.fromMinute)).coerceIn(0f, 1f)
        }
        return ((starts[idx] + span * ratio) / effectiveMinutes).coerceIn(0f, 1f)
    }

    fun rangeOf(fromMinute: Int, toMinute: Int): Pair<Float, Float> =
        fractionOf(fromMinute) to fractionOf(toMinute)

    private fun spanOf(slot: ScheduleTimeSlot): Int =
        if (slot.collapsed) COLLAPSED_GAP_HEIGHT_MINUTES else (slot.toMinute - slot.fromMinute).coerceAtLeast(1)
}

/** 算出这一周的纵向起止分钟。有课时按真实课程向外留余量，没课时退回默认作息。 */
fun dayBoundsOf(lessons: List<ScheduleLessonUi>): ScheduleDayBounds {
    val valid = lessons.filter { it.endMinute > it.startMinute }
    if (valid.isEmpty()) return ScheduleDayBounds(DEFAULT_DAY_START, DEFAULT_DAY_END)
    val earliest = valid.minOf { it.startMinute }
    val latest = valid.maxOf { it.endMinute }
    val start = max(0, min(DEFAULT_DAY_START, earliest) - TOP_PADDING_MINUTES)
    val end = min(24 * 60, max(DEFAULT_DAY_END, latest) + BOTTOM_PADDING_MINUTES)
    return ScheduleDayBounds(start, end)
}

/** 把时间轴切成「有课段 / 空档段」，并标出哪些大空档需要压缩。 */
fun timeSlotsOf(bounds: ScheduleDayBounds, lessons: List<ScheduleLessonUi>): List<ScheduleTimeSlot> {
    if (bounds.endMinute <= bounds.startMinute) return emptyList()

    val raw = lessons.mapNotNull { lesson ->
        val from = lesson.startMinute.coerceIn(bounds.startMinute, bounds.endMinute)
        val to = lesson.endMinute.coerceIn(bounds.startMinute, bounds.endMinute)
        if (to > from) from to to else null
    }.sortedBy { it.first }

    val busy = ArrayList<Pair<Int, Int>>()
    for ((from, to) in raw) {
        val last = busy.lastOrNull()
        if (last != null && from <= last.second) {
            busy[busy.lastIndex] = last.first to max(last.second, to)
        } else {
            busy.add(from to to)
        }
    }

    val out = ArrayList<ScheduleTimeSlot>()
    var cursor = bounds.startMinute
    for ((from, to) in busy) {
        if (from > cursor) {
            out.add(ScheduleTimeSlot(cursor, from, collapsed = (from - cursor) >= COLLAPSE_MIN_GAP))
        }
        out.add(ScheduleTimeSlot(from, to, collapsed = false))
        cursor = to
    }
    if (cursor < bounds.endMinute) {
        out.add(ScheduleTimeSlot(cursor, bounds.endMinute, collapsed = (bounds.endMinute - cursor) >= COLLAPSE_MIN_GAP))
    }
    return out
}

/** 按最短那节课需要的高度反推每分钟占多少 dp，保证再短的课也装得下课程名和教室。 */
fun autoScaleDpPerMin(
    lessons: List<ScheduleLessonUi>,
    minDpPerMin: Float = 0.95f,
    maxDpPerMin: Float = 1.45f,
): Float {
    var scale = minDpPerMin
    for (lesson in lessons) {
        val duration = lesson.endMinute - lesson.startMinute
        if (duration <= 0) continue
        val need = COMPACT_CARD_MIN_HEIGHT_DP / duration
        if (need > scale) scale = need
    }
    return scale.coerceIn(minDpPerMin, maxDpPerMin)
}

/**
 * 左侧时间刻度：按开课分钟去重，并做最小间距碰撞消解，避免相邻刻度文字叠在一起。
 */
fun timeMarksOf(
    lessons: List<ScheduleLessonUi>,
    timeline: ScheduleGridTimeline,
    totalHeightDp: Float,
    markHeightDp: Float = 26f,
    minGapDp: Float = 6f,
): List<ScheduleTimeMark> {
    if (totalHeightDp <= 0f) return emptyList()
    val byStart = lessons
        .filter { it.endMinute > it.startMinute }
        .groupBy { it.startMinute }
        .toSortedMap()
        .values
        .map { group -> group.minBy { it.endMinute } }

    val out = ArrayList<ScheduleTimeMark>()
    var lastBottom = -Float.MAX_VALUE
    for (lesson in byStart) {
        val idealTop = timeline.fractionOf(lesson.startMinute) * totalHeightDp
        val top = max(idealTop, lastBottom + minGapDp)
        if (top + markHeightDp > totalHeightDp) continue
        out.add(
            ScheduleTimeMark(
                startMinute = lesson.startMinute,
                sectionLabel = if (lesson.startSection > 0) lesson.startSection.toString() else "",
                startTime = lesson.startTime,
                endTime = lesson.endTime,
                topFraction = (top / totalHeightDp).coerceIn(0f, 1f),
            ),
        )
        lastBottom = top + markHeightDp
    }
    return out
}

private val CAMPUS_SUFFIXES = listOf("校区", "学院", "教学区", "本部")

/**
 * 把「开元校区 XC207」拆出教室号精简成「@XC207」，在紧凑的周课表网格里一眼就能认出教室。
 * 拆不出来时原样带 `@` 返回，不丢信息；空串返回空串。
 */
fun shortPlaceOf(place: String): String {
    val text = place.trim()
    if (text.isEmpty()) return ""
    val space = text.lastIndexOf(' ')
    if (space in 1 until text.lastIndex) {
        val room = text.substring(space + 1).trim()
        if (room.isNotEmpty()) return "@$room"
    }
    for (suffix in CAMPUS_SUFFIXES) {
        val idx = text.indexOf(suffix)
        if (idx >= 0) {
            val cut = idx + suffix.length
            if (cut < text.length) {
                val room = text.substring(cut).trim()
                if (room.isNotEmpty()) return "@$room"
            }
        }
    }
    return "@$text"
}

/**
 * 从上课地点里拆出校区名，如「开元校区 XC207」→「开元校区」、「王城校区XA101」→「王城校区」。
 * 像「地点待定」或纯教室号没有校区前缀时返回空串，避免横屏卡片重复展示同一行。
 */
fun campusOf(place: String): String {
    val text = place.trim()
    if (text.isEmpty()) return ""
    for (suffix in CAMPUS_SUFFIXES) {
        val idx = text.indexOf(suffix)
        if (idx >= 0) {
            val campus = text.substring(0, idx + suffix.length).trim()
            if (campus.isNotEmpty()) return campus
        }
    }
    val space = text.lastIndexOf(' ')
    if (space in 1 until text.lastIndex) {
        val prefix = text.substring(0, space).trim()
        if (prefix.isNotEmpty()) return prefix
    }
    return ""
}
