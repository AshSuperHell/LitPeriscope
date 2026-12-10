package com.luolit.app.feature.tasks

import com.luolit.app.model.ScheduledTask
import java.time.LocalTime

internal const val MinimumTimelineZoom = .5f
internal const val MaximumTimelineZoom = 18f

internal data class TimelineTask(val task: ScheduledTask, val minute: Int?) {
    constructor(task: ScheduledTask) : this(
        task,
        runCatching { LocalTime.parse(task.time) }.getOrNull()?.let { it.hour * 60 + it.minute },
    )
}

internal data class TimelineGroup(val name: String, val tasks: List<TimelineTask>)

internal data class TimelineBar(val task: TimelineTask, val top: Float)

internal data class TimelineLane(
    val name: String,
    val top: Float,
    val bottom: Float,
    val timedTop: Float,
    val timedHeight: Float,
    val bars: List<TimelineBar>,
) {
    fun timeAt(minute: Int): Float = timedTop + timedHeight * minute / 1440
}

internal fun timelineGroups(tasks: List<ScheduledTask>): List<TimelineGroup> =
    tasks.groupBy { it.category }.entries
        .sortedWith(compareBy({ it.key.isEmpty() }, { it.key }))
        .map { (name, group) ->
            TimelineGroup(name, group.map(::TimelineTask).sortedWith(compareBy({ it.minute ?: -1 }, { it.task.startDay })))
        }

internal fun layoutTimeline(groups: List<TimelineGroup>, zoom: Float): List<TimelineLane> {
    val barHeight = timelineBarHeight(zoom)
    val barSpacing = barHeight + 4f
    var top = 0f
    return groups.map { group ->
        val bars = mutableListOf<TimelineBar>()
        fun place(task: TimelineTask, preferredTop: Float) {
            var y = preferredTop
            for (bar in bars.sortedBy { it.top }) {
                if (task.task.overlaps(bar.task.task.startDay, bar.task.task.endDay) &&
                    y + barSpacing > bar.top && y < bar.top + barSpacing
                ) {
                    y = bar.top + barSpacing
                }
            }
            bars += TimelineBar(task, y)
        }

        group.tasks.filter { it.minute == null }.forEach { place(it, top + 7) }
        val timedTop = (bars.maxOfOrNull { it.top + barSpacing } ?: (top + 7)) + barHeight / 2
        val hasTimedTasks = group.tasks.any { it.minute != null }
        val timedHeight = if (hasTimedTasks) 28f * zoom else 0f
        group.tasks.forEach { task ->
            task.minute?.let { minute -> place(task, timedTop + timedHeight * minute / 1440 - barHeight / 2) }
        }
        val bottom = maxOf(
            top + 38f * zoom.coerceIn(.8f, 2.5f),
            timedTop + timedHeight + if (hasTimedTasks) barSpacing else 0f,
            (bars.maxOfOrNull { it.top } ?: top) + barSpacing + 5,
        )
        TimelineLane(group.name, top, bottom, timedTop, timedHeight, bars).also { top = bottom }
    }
}

internal fun timelineBarHeight(zoom: Float): Float = 13f + zoom.coerceIn(1f, 5f)

internal fun timelineDayWidth(width: Float, zoom: Float): Float = width / 7 * zoom.coerceAtMost(5f)

internal fun timelineTimeStep(height: Float): Int? =
    listOf(60, 120, 180, 360, 720).firstOrNull { minutes -> height * minutes / 1440 >= 17 }

internal fun timelineAnchorY(old: List<TimelineLane>, new: List<TimelineLane>, y: Float): Float {
    val index = old.indexOfFirst { y >= it.top && y < it.bottom }
    if (index < 0) return y
    val before = old[index]
    val after = new[index]
    val within = (y - before.top) / (before.bottom - before.top)
    return after.top + within * (after.bottom - after.top)
}
