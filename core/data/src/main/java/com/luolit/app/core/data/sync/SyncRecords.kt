package com.luolit.app.core.data.sync

import com.luolit.app.core.model.Exam
import com.luolit.app.core.model.Lesson
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.Week
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** 空值是显式删除。缺少键表示这台设备没见过这条记录。 */
@Serializable
data class SyncRecord(val changedAt: Long, val value: JsonElement? = null)

typealias SyncRecords = Map<String, SyncRecord>

@Serializable
private data class RecordFile(val version: Int, val records: SyncRecords)

object RecordSync {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(records: SyncRecords): String =
        json.encodeToString(RecordFile.serializer(), RecordFile(2, records.toSortedMap()))

    fun decode(body: String): SyncRecords? = runCatching {
        json.decodeFromString(RecordFile.serializer(), body).takeIf { it.version == 2 }?.records
    }.getOrNull()

    fun seed(values: Map<String, JsonElement>, changedAt: Long): SyncRecords =
        values.mapValues { SyncRecord(changedAt.coerceAtLeast(0), it.value) }

    fun values(records: SyncRecords): Map<String, JsonElement> =
        records.mapNotNull { (key, record) -> record.value?.let { key to it } }.toMap()

    fun update(before: SyncRecords, values: Map<String, JsonElement>, now: Long): SyncRecords {
        val time = maxOf(now, ((before.values.maxOfOrNull { it.changedAt } ?: 0L).coerceAtMost(Long.MAX_VALUE - 1)) + 1)
        return (before.keys + values.keys).associateWith { key ->
            val old = before[key]
            val value = values[key]
            if (old != null && old.value == value) old else SyncRecord(time, value)
        }
    }

    fun merge(first: SyncRecords, second: SyncRecords): SyncRecords =
        (first.keys + second.keys).associateWith { key ->
            val a = first[key]
            val b = second[key]
            when {
                a == null -> second.getValue(key)
                b == null -> a
                a.changedAt != b.changedAt -> if (a.changedAt > b.changedAt) a else b
                a.value == null -> a
                b.value == null -> b
                a.value.toString() >= b.value.toString() -> a
                else -> b
            }
        }
}

fun legacyPrefRecords(prefs: SyncPrefs, at: Long): SyncRecords {
    val values = Json.encodeToJsonElement(SyncPrefs.serializer(), prefs).jsonObject.toMutableMap()
    values.remove("hasOverviewHidden")
    values.remove("hasNavHidden")
    values.remove("hasNickname")
    if (prefs.hasOverviewHidden) values.putIfAbsent("overviewHidden", JsonPrimitive(""))
    if (prefs.hasNavHidden) values.putIfAbsent("navHidden", JsonPrimitive(""))
    if (prefs.hasNickname) values.putIfAbsent("nickname", JsonPrimitive(""))
    return RecordSync.seed(values, at)
}

object ExamRecords {
    private val json = Json { ignoreUnknownKeys = true }

    fun values(exams: List<Exam>): Map<String, JsonElement> = exams.associate { exam ->
        val id = exam.id.ifBlank { "m" + SyncCodec.sha256(SyncMerge.contentKey(exam)).take(20) }
        SyncMerge.examKey(exam.copy(id = id)) to json.encodeToJsonElement(
            Exam.serializer(), exam.copy(id = id, manual = true),
        )
    }

    private fun decode(value: JsonElement): Exam = json.decodeFromJsonElement(Exam.serializer(), value)

    fun exams(records: SyncRecords): List<Exam> = records.entries
        .sortedWith(compareByDescending<Map.Entry<String, SyncRecord>> { it.value.changedAt }.thenBy { it.key })
        .mapNotNull { it.value.value?.let(::decode) }
        .distinctBy(SyncMerge::contentKey)
        .sortedWith(compareBy({ it.date }, { it.startMinute }, { it.course }, { it.id }))

    fun update(before: SyncRecords, exams: List<Exam>, now: Long): SyncRecords {
        val desired = values(exams)
        val unchangedContent = exams.mapTo(hashSetOf(), SyncMerge::contentKey)
        // 别的设备重复录入产生的别名被隐藏。删除或修改这场考试时，也删除已知别名。
        val aliases = RecordSync.values(before).filter { (key, value) ->
            key !in desired && SyncMerge.contentKey(decode(value)) in unchangedContent
        }
        return RecordSync.update(before, desired + aliases, now)
    }
}

object TimetableRecords {
    private val json = Json { ignoreUnknownKeys = true }

    fun of(snapshot: Snapshot): TimetableSync = snapshot.data.let {
        TimetableSync(term = it.term, currentWeek = it.currentWeek, today = it.today,
            span = it.span, weeks = it.weeks, user = snapshot.user)
    }

    private fun semester(table: TimetableSync): String =
        SyncCodec.sha256(table.term.code.ifBlank { table.term.label }).take(16)

    fun values(table: TimetableSync): Map<String, JsonElement> = buildMap {
        if (table.weeks.isEmpty() && (table.span.start.isBlank() || table.span.end.isBlank())) return@buildMap
        val semester = semester(table)
        put("header", json.encodeToJsonElement(TimetableSync.serializer(),
            table.copy(at = 0, from = "", coverNext = "", weeks = emptyList())))
        for (week in table.weeks) {
            put("week:$semester:${week.no}", json.encodeToJsonElement(Week.serializer(), week.copy(lessons = emptyList())))
            val collisions = mutableMapOf<String, Int>()
            for (lesson in week.lessons.sortedWith(compareBy({ it.teacher }, { it.place }))) {
                val slot = "${lesson.date}:${lesson.startSection}:${lesson.endSection}:${lesson.course}"
                val ordinal = collisions.getOrDefault(slot, 0)
                collisions[slot] = ordinal + 1
                put("lesson:$semester:${week.no}:$slot:$ordinal", json.encodeToJsonElement(Lesson.serializer(), lesson))
            }
        }
    }

    /** 教务只证明查询区间里的课程变动，范围外的记录及其他学期的数据继续保留。 */
    fun refresh(before: SyncRecords, table: TimetableSync, now: Long): SyncRecords {
        val values = values(table)
        if (values.isEmpty()) return before
        val start = table.span.start
        val end = table.span.end
        val lessonPrefix = "lesson:${semester(table)}:"
        val known = RecordSync.values(before).filterKeys { key ->
            if (!key.startsWith(lessonPrefix)) true
            else {
                val date = key.removePrefix(lessonPrefix).substringAfter(':').substringBefore(':')
                start.isBlank() || end.isBlank() || date !in start..end
            }
        }
        return RecordSync.update(before, known + values, now)
    }

    fun timetable(records: SyncRecords): TimetableSync? {
        val values = RecordSync.values(records)
        val header = values["header"]?.let { json.decodeFromJsonElement(TimetableSync.serializer(), it) } ?: return null
        val semester = semester(header)
        val weekPrefix = "week:$semester:"
        val lessonPrefix = "lesson:$semester:"
        val lessons = values.entries.filter { it.key.startsWith(lessonPrefix) }.groupBy(
            { it.key.removePrefix(lessonPrefix).substringBefore(':').toIntOrNull() },
            { json.decodeFromJsonElement(Lesson.serializer(), it.value) },
        )
        return header.copy(weeks = values.entries.filter { it.key.startsWith(weekPrefix) }
            .map { json.decodeFromJsonElement(Week.serializer(), it.value) }
            .sortedBy { it.no }
            .map { week ->
                week.copy(lessons = lessons[week.no].orEmpty()
                    .sortedWith(compareBy({ it.date }, { it.startSection }, { it.course }, { it.teacher }, { it.place })))
            })
    }

    fun snapshotRecords(snapshot: Snapshot?, legacyAt: Long): SyncRecords {
        if (snapshot == null) return emptyMap()
        return RecordSync.decode(snapshot.timetableRecordFile) ?: RecordSync.seed(values(of(snapshot)), legacyAt)
    }
}
