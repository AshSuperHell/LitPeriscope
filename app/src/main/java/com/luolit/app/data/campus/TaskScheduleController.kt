package com.luolit.app.data.campus

import android.content.Context
import com.luolit.app.model.ScheduledTask
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/** 任务属于设备本身，独立于教务会话和课表同步。 */
class TaskScheduleController(context: Context) {
    private val prefs = context.getSharedPreferences("task_schedule", Context.MODE_PRIVATE)
    private val codec = ListSerializer(ScheduledTask.serializer())
    private val json = Json { ignoreUnknownKeys = true }
    private val _tasks = MutableStateFlow(
        runCatching { json.decodeFromString(codec, prefs.getString(KEY_TASKS, "[]") ?: "[]") }
            .getOrDefault(emptyList()),
    )
    val tasks = _tasks.asStateFlow()

    @Synchronized
    fun save(draft: ScheduledTask) {
        require(draft.validationError() == null)
        val current = _tasks.value
        val index = current.indexOfFirst { it.id == draft.id }
        val previous = current.getOrNull(index)
        val task = draft.copy(
            id = previous?.id ?: UUID.randomUUID().toString(),
            name = draft.name.trim(),
            category = draft.category.trim(),
            note = draft.note.trim(),
            target = draft.target.trim(),
            completedDays = previous?.completedDays?.filter(draft::occursOn)?.toSet().orEmpty(),
        )
        write(if (index < 0) current + task else current.toMutableList().apply { this[index] = task })
    }

    @Synchronized
    fun complete(id: String, day: Long, done: Boolean) {
        write(_tasks.value.map { if (it.id == id) it.withCompletion(day, done) else it })
    }

    @Synchronized
    fun delete(id: String) {
        write(_tasks.value.filterNot { it.id == id })
    }

    private fun write(tasks: List<ScheduledTask>) {
        if (tasks == _tasks.value) return
        prefs.edit().putString(KEY_TASKS, json.encodeToString(codec, tasks)).apply()
        _tasks.value = tasks
    }

    private companion object {
        const val KEY_TASKS = "tasks"
    }
}
