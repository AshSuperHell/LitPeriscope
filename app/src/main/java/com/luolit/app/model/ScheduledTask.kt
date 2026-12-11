package com.luolit.app.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URI
import java.time.LocalTime

/**
 * 一条任务。
 *
 * 日期由基础范围与增减日期组成，完成状态按实际发生日记录。时间用起止两个点：
 * 排期图要把一段时长画成有高度的卡片，单点画不出时长。
 */
@Serializable
data class ScheduledTask(
    val id: String = "",
    val name: String = "",
    val startDay: Long,
    val endDay: Long = startDay,
    /**
     * 开始时间 `HH:mm`；空 = 全天。
     *
     * JSON 键沿用 `time`：旧的调试数据里就是这个键，改名会让已有任务悄悄变成全天。
     */
    @SerialName("time") val startTime: String = "",
    /** 结束时间 `HH:mm`；空 = 只有开始点，画成固定高度的卡片。 */
    val endTime: String = "",
    val category: String = "",
    val note: String = "",
    val target: String = "",
    val targetIsApp: Boolean = false,
    /** 选应用时记下的显示名，只用于界面回显；包名仍是 [target]。 */
    val targetLabel: String = "",
    /** 单独改过时段的那些天；没出现的天用上面的统一时段。 */
    val dayTimes: List<DayTime> = emptyList(),
    val completedDays: Set<Long> = emptySet(),
    val excludedDays: Set<Long> = emptySet(),
    val extraDays: Set<Long> = emptySet(),
    val dayPositions: Map<Long, DayPosition> = emptyMap(),
    /** ARGB 色值。空值使用排期图的默认色板。 */
    val colorArgb: Int? = null,
    val repeatRule: TaskRepeatRule? = null,
) {
    fun occursOn(day: Long): Boolean = day in extraDays || (day in startDay..endDay && day !in excludedDays)

    val occurrenceCount: Long
        get() {
            val base = startDay..endDay
            return (endDay - startDay + 1).coerceAtLeast(0) - excludedDays.count { it in base } +
                extraDays.count { it !in base || it in excludedDays }
        }

    val hasOccurrences: Boolean get() = occurrenceCount > 0

    val completedOccurrenceCount: Long get() = completedDays.count(::occursOn).toLong()

    val scheduleDurationDays: Long
        get() {
            val firstBase = (startDay..endDay).firstOrNull { it !in excludedDays }
            val lastBase = (endDay downTo startDay).firstOrNull { it !in excludedDays }
            val first = listOfNotNull(firstBase, extraDays.minOrNull()).minOrNull() ?: return 0
            val last = listOfNotNull(lastBase, extraDays.maxOrNull()).maxOrNull() ?: return 0
            return last - first + 1
        }

    val isFullyCompleted: Boolean
        get() = hasOccurrences && completedOccurrenceCount == occurrenceCount

    fun occurrenceDays(from: Long = minOf(startDay, extraDays.minOrNull() ?: startDay),
                       to: Long = maxOf(endDay, extraDays.maxOrNull() ?: endDay)): Sequence<Long> =
        ((maxOf(startDay, from)..minOf(endDay, to)).asSequence().filterNot { it in excludedDays } +
            extraDays.asSequence().filter { it in from..to }).distinct().sorted()

    /** 用实际选中的日期更新排期，连续段沿用已有的范围存储。 */
    fun withSelectedDays(days: Set<Long>): ScheduledTask {
        if (days.isEmpty()) {
            return copy(endDay = startDay, excludedDays = setOf(startDay), extraDays = emptySet())
        }
        val ordered = days.sorted()
        var runStart = ordered.first()
        var runEnd = runStart
        var base = runStart..runEnd
        for (day in ordered.drop(1)) {
            if (day != runEnd + 1) runStart = day
            runEnd = day
            if (runEnd - runStart > base.last - base.first) base = runStart..runEnd
        }
        return copy(
            startDay = base.first,
            endDay = base.last,
            excludedDays = emptySet(),
            extraDays = days.filterNot { it in base }.toSet(),
        )
    }

    fun withRepeatRule(rule: TaskRepeatRule): ScheduledTask {
        if (rule == repeatRule) return this
        val generated = rule.days()
        val previous = repeatRule
        val selected = if (previous == null || previous.kind == TaskRepeatKind.Once || rule.kind == TaskRepeatKind.Once) {
            generated
        } else {
            val original = previous.days()
            val current = occurrenceDays().toSet()
            val removed = original - current
            val added = current - original
            (generated - removed) + added.filter { it in rule.fromDay..rule.lastDay }
        }
        return if (selected.isEmpty()) {
            copy(startDay = rule.fromDay).withSelectedDays(emptySet()).copy(repeatRule = rule)
        } else {
            withSelectedDays(selected).copy(repeatRule = rule)
        }
    }

    /** 仅移除这一天及其完成、时段和排序记录。 */
    fun withoutOccurrence(day: Long): ScheduledTask = copy(
        excludedDays = if (day in startDay..endDay) excludedDays + day else excludedDays,
        extraDays = extraDays - day,
        dayTimes = dayTimes.filterNot { it.day == day },
        completedDays = completedDays - day,
        dayPositions = dayPositions - day,
    )

    fun hasSameSchedule(other: ScheduledTask): Boolean =
        startDay == other.startDay && endDay == other.endDay &&
            excludedDays == other.excludedDays && extraDays == other.extraDays && repeatRule == other.repeatRule

    /** 移动一次发生记录，保留该天的独立时段与打卡。 */
    fun moveDay(from: Long, to: Long, position: Float, revision: Long): ScheduledTask {
        if (!occursOn(from) || !position.isFinite()) return this
        val rank = DayPosition(position.coerceIn(0f, 1f), revision)
        if (from == to) return copy(dayPositions = dayPositions + (to to rank))
        if (occursOn(to)) return this
        val movedTimes = dayTimes.map { if (it.day == from) it.copy(day = to) else it }
        val movedDone = if (from in completedDays) completedDays - from + to else completedDays
        val positions = dayPositions - from + (to to rank)
        if (startDay == endDay && extraDays.isEmpty()) {
            val movedRule = repeatRule?.let {
                if (it.kind == TaskRepeatKind.Once) it.copy(fromDay = to, untilDay = maxOf(to, it.untilDay)) else it
            }
            return copy(startDay = to, endDay = to, dayTimes = movedTimes, completedDays = movedDone,
                excludedDays = emptySet(), dayPositions = positions, repeatRule = movedRule)
        }
        return copy(
            excludedDays = (if (from in startDay..endDay) excludedDays + from else excludedDays) - to,
            extraDays = if (to in startDay..endDay) extraDays - from else extraDays - from + to,
            dayTimes = movedTimes,
            completedDays = movedDone,
            dayPositions = positions,
        )
    }

    fun withCompletion(day: Long, done: Boolean): ScheduledTask {
        if (!occursOn(day)) return this
        return copy(completedDays = if (done) completedDays + day else completedDays - day)
    }

    /** 某一天实际生效的时段：单日覆盖优先，否则用统一时段。 */
    fun slotOn(day: Long): TimeSlot {
        val override = dayTimes.firstOrNull { it.day == day }
        return if (override != null) {
            TimeSlot(override.startTime, override.endTime)
        } else {
            TimeSlot(startTime, endTime)
        }
    }

    /** 只改某一天的时段；同一天已有记录就替换。 */
    fun withDayTime(day: Long, start: String, end: String): ScheduledTask =
        copy(dayTimes = dayTimes.filterNot { it.day == day } + DayTime(day, start, end))

    /** 让指定日期恢复成统一时段。 */
    fun withoutDayTime(day: Long): ScheduledTask = copy(dayTimes = dayTimes.filterNot { it.day == day })

    val startMinute: Int get() = minutesOf(startTime) ?: 0

    val endMinute: Int get() = minutesOf(endTime) ?: startMinute

    /** 起止都填了、且结束晚于开始：排期图按真实时长画。 */
    val hasTimeRange: Boolean
        get() = startTime.isNotBlank() && endTime.isNotBlank() && endMinute > startMinute

    fun validationError(): String? = when {
        name.isBlank() -> "请填写任务名称"
        endDay < startDay -> "结束日期须晚于或等于开始日期"
        else -> TimeSlot(startTime, endTime).validationError() ?: when {
            target.isBlank() -> null
            targetIsApp && !PACKAGE_NAME.matches(target.trim()) -> "请输入有效的应用包名"
            !targetIsApp && !isWebUrl(target.trim()) -> "请输入以 https:// 或 http:// 开头的完整网址"
            else -> null
        }
    }

    companion object {
        private val PACKAGE_NAME = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)*")

        /** 统一的 `HH:mm` 解析；格式不对返回 null，不抛。 */
        fun minutesOf(hhmm: String): Int? {
            if (hhmm.isBlank()) return null
            return runCatching {
                val time = LocalTime.parse(hhmm)
                time.hour * 60 + time.minute
            }.getOrNull()
        }

        fun formatMinute(minute: Int): String =
            String.format(java.util.Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)

        private fun isWebUrl(text: String): Boolean = runCatching {
            val uri = URI(text)
            (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) &&
                !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }
}

/** 任务页的两种视图：排期可编辑，执行只打卡。 */
enum class TaskViewMode {
    Schedule,
    Execute,
    ;

    companion object {
        fun of(value: String): TaskViewMode =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: Execute
    }
}

/** 某一天单独的时段。`startTime` 空 = 全天。 */
@Serializable
data class DayTime(
    val day: Long,
    @SerialName("time") val startTime: String = "",
    val endTime: String = "",
)

@Serializable
data class DayPosition(val fraction: Float, val revision: Long)

/** 解析好的一段时段，`startMinute == null` 表示全天。 */
data class TimeSlot(val startTime: String, val endTime: String) {
    val startMinute: Int? = ScheduledTask.minutesOf(startTime)
    private val parsedEnd = ScheduledTask.minutesOf(endTime)
    val endMinute: Int? = parsedEnd ?: startMinute

    val allDay: Boolean get() = startMinute == null

    fun validationError(requireEnd: Boolean = false): String? = when {
        startTime.isNotBlank() && startMinute == null -> "开始时间格式不正确"
        endTime.isNotBlank() && parsedEnd == null -> "结束时间格式不正确"
        startMinute == null && parsedEnd != null -> "结束时间不能单独设置"
        requireEnd && startMinute != null && parsedEnd == null -> "请填写结束时间"
        startMinute != null && parsedEnd != null && parsedEnd <= startMinute -> "结束时间须晚于开始时间"
        else -> null
    }

    val label: String
        get() = when {
            startMinute == null -> "全天"
            parsedEnd != null && parsedEnd > startMinute -> "$startTime–$endTime"
            else -> startTime
        }
}
