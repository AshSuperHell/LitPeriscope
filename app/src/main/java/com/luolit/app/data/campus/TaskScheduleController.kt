package com.luolit.app.data.campus

import android.content.Context
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.model.ScheduledTask
import com.luolit.app.model.TaskViewMode
import com.luolit.app.model.TimeSlot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import java.util.UUID

/**
 * 任务日程的存储与增删改。
 *
 * 数据放在**独立的偏好文件**里（`task_schedule`），不属于教务会话，也不进网盘同步。
 *
 * ## 为什么解析要逐条来
 *
 * 整份 `decodeFromString` 只要有一条记录缺字段就会整份失败。旧实现把异常吞掉、
 * 返回空列表 —— 用户下一步新建任务，空列表被写回文件，**原有任务全没了**。
 * 这里改成逐元素解析：坏一条只跳一条，并记日志。
 */
class TaskScheduleController(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _tasks = MutableStateFlow(readTasks())
    val tasks = _tasks.asStateFlow()

    private val _viewMode = MutableStateFlow(TaskViewMode.of(prefs.getString(KEY_VIEW_MODE, "") ?: ""))
    val viewMode = _viewMode.asStateFlow()

    fun setViewMode(mode: TaskViewMode) {
        if (_viewMode.value == mode) return
        prefs.edit().putString(KEY_VIEW_MODE, mode.name).apply()
        _viewMode.value = mode
    }

    /**
     * 新增或修改。非法内容直接拒绝，不抛异常 —— 界面已经校验过一次，
     * 这里再抛只会让任何一个新调用方崩在保存按钮上。
     */
    @Synchronized
    fun save(draft: ScheduledTask, previousDraft: ScheduledTask? = null) {
        val problem = draft.validationError()
        if (problem != null) {
            AuthLog.record("Tasks", "save rejected: $problem")
            return
        }
        val current = _tasks.value
        val index = current.indexOfFirst { it.id == draft.id }
        val previous = current.getOrNull(index)
        // 即时编辑时，日期字段未改动就沿用排期图最近一次拖动的结果。
        val dateChanged = previousDraft == null || !draft.hasSameSchedule(previousDraft)
        val rule = draft.repeatRule
        val schedule = when {
            previous != null && rule != null && rule != previousDraft?.repeatRule -> previous.withRepeatRule(rule)
            dateChanged -> draft
            else -> previous ?: draft
        }
        val range = schedule.startDay..schedule.endDay
        val recurrence = draft.copy(
            startDay = range.first,
            endDay = range.last,
            excludedDays = schedule.excludedDays.filter { it in range }.toSet(),
            extraDays = schedule.extraDays.filterNot { it in range }.toSet(),
            repeatRule = schedule.repeatRule,
        )
        val task = recurrence.copy(
            id = draft.id.ifBlank { UUID.randomUUID().toString() },
            name = draft.name.trim(),
            category = draft.category.trim(),
            note = draft.note.trim(),
            target = draft.target.trim(),
            // 调整重复规则时，暂时隐藏不在排期内的记录；再次选回日期时可继续使用。
            completedDays = previous?.completedDays?.filter { rule != null || recurrence.occursOn(it) }?.toSet().orEmpty(),
            dayTimes = (previous?.dayTimes ?: draft.dayTimes).filter { rule != null || recurrence.occursOn(it.day) },
            dayPositions = (previous?.dayPositions ?: draft.dayPositions).filterKeys { rule != null || recurrence.occursOn(it) },
        )
        write(if (index < 0) current + task else current.toMutableList().apply { this[index] = task })
    }

    @Synchronized
    fun complete(id: String, day: Long, done: Boolean) {
        write(_tasks.value.map { if (it.id == id) it.withCompletion(day, done) else it })
    }

    /** 把某几天改成同一个时段，跳过这项任务没有排期的日期。 */
    @Synchronized
    fun setTimeRange(id: String, days: LongRange, startTime: String, endTime: String) {
        if (TimeSlot(startTime, endTime).validationError(requireEnd = true) != null) return
        write(
            _tasks.value.map { task ->
                if (task.id != id) return@map task
                task.occurrenceDays(days.first, days.last)
                    .fold(task) { acc, day -> acc.withDayTime(day, startTime, endTime) }
            },
        )
    }

    @Synchronized
    fun moveOccurrence(id: String, from: Long, to: Long, position: Float): Boolean {
        val tasks = _tasks.value
        val task = tasks.firstOrNull { it.id == id } ?: return false
        if (!task.occursOn(from) || (from != to && task.occursOn(to))) return false
        val revision = (tasks.maxOfOrNull { it.dayPositions[to]?.revision ?: 0L } ?: 0L) + 1
        write(tasks.map { if (it.id == id) it.moveDay(from, to, position, revision) else it })
        return true
    }

    /** 清掉指定日期的覆盖，恢复该天的统一时段。 */
    @Synchronized
    fun clearDayTime(id: String, day: Long) {
        write(_tasks.value.map { if (it.id == id) it.withoutDayTime(day) else it })
    }

    @Synchronized
    fun setOccurrenceTime(id: String, day: Long, slot: TimeSlot) {
        if (slot.validationError(requireEnd = !slot.allDay) != null) return
        write(_tasks.value.map { task ->
            if (task.id != id || !task.occursOn(day)) task
            else if (slot == TimeSlot(task.startTime, task.endTime)) task.withoutDayTime(day)
            else task.withDayTime(day, slot.startTime, slot.endTime)
        })
    }

    @Synchronized
    fun removeOccurrence(id: String, day: Long) {
        write(_tasks.value.mapNotNull { task ->
            if (task.id != id || !task.occursOn(day)) task
            else task.withoutOccurrence(day).takeIf { it.hasOccurrences }
        })
    }

    @Synchronized
    fun delete(id: String) {
        write(_tasks.value.filterNot { it.id == id })
    }

    /** 同一个日历实例只加入一次，已编辑过的任务也保留。null 表示写入失败。 */
    @Synchronized
    fun importCalendarTasks(drafts: List<ScheduledTask>): Int? {
        val current = _tasks.value
        val ids = current.mapTo(mutableSetOf()) { it.id }
        val added = drafts.filter { it.id.isNotBlank() && it.validationError() == null && ids.add(it.id) }
        return if (write(current + added)) added.size else null
    }

    private fun write(tasks: List<ScheduledTask>): Boolean {
        if (tasks == _tasks.value) return true
        val text = json.encodeToString(ListSerializer(ScheduledTask.serializer()), tasks)
        // 用 commit 而不是 apply：这是用户手打的内容，写完就该落盘，
        // 别把「刚建的任务」留在内存里等一个可能永远不会来的刷盘时机。
        if (!prefs.edit().putString(KEY_TASKS, text).commit()) return false
        _tasks.value = tasks
        return true
    }

    private fun readTasks(): List<ScheduledTask> {
        val raw = prefs.getString(KEY_TASKS, null) ?: return emptyList()
        val array = runCatching { json.parseToJsonElement(raw) as? JsonArray }.getOrNull()
        if (array == null) {
            AuthLog.record("Tasks", "任务列表解析失败，按空处理（原内容保留在 $FILE/$KEY_TASKS）")
            return emptyList()
        }
        val out = ArrayList<ScheduledTask>(array.size)
        array.forEach { element ->
            val task = runCatching {
                json.decodeFromJsonElement(ScheduledTask.serializer(), element)
            }.getOrNull()
            if (task == null) {
                AuthLog.record("Tasks", "有一条任务读不出来，已跳过")
            } else {
                out += task
            }
        }
        return out
    }

    private companion object {
        const val FILE = "task_schedule"
        const val KEY_TASKS = "tasks"
        const val KEY_VIEW_MODE = "viewMode"
    }
}
