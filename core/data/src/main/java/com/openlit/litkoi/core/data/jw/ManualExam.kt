package com.openlit.litkoi.core.data.jw

import com.openlit.litkoi.core.model.Exam
import com.openlit.litkoi.core.model.Lesson
import com.openlit.litkoi.core.model.TermCode
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.UUID

//专业课的期末考试时间由任课老师在课上或群里通知，教务里永远查不到，于是「考试」页靠教务数据永远显示不全，只能让用户自己补。
object ManualExam {

    const val TIME_HINT = "09:00"

    const val DATE_HINT = "2026-01-05"

    //返回 null 表示可以保存，否则是直接展示给用户的原因，文案要能告诉他 「改哪里」，而不是「格式错误」四个字。
    fun validate(
        course: String,
        date: String,
        startTime: String,
        endTime: String,
        term: String = "",
    ): String? {
        if (course.isBlank()) return "课程名不能为空"
        if (parseDate(date) == null) return "日期格式应为 $DATE_HINT"
        val start = startTime.trim().takeIf { it.isNotEmpty() }?.let {
            normalizeTime(it) ?: return "开始时间格式应为 $TIME_HINT"
        }
        val end = endTime.trim().takeIf { it.isNotEmpty() }?.let {
            normalizeTime(it) ?: return "结束时间格式应为 $TIME_HINT"
        }
        if (start != null && end != null && Lesson.minutesOf(end) <= Lesson.minutesOf(start)) {
            return "结束时间要晚于开始时间"
        }
        if (term.isNotBlank() && term.length > 32) return "学期名称过长"
        return null
    }

    fun parseDate(text: String): LocalDate? = try {
        LocalDate.parse(text.trim())
    } catch (e: DateTimeParseException) {
        null
    }

    fun normalizeTime(text: String): String? {
        val raw = text.trim().replace('：', ':').replace(" ", "")
        if (raw.isEmpty()) return null
        val hour: Int
        val minute: Int
        if (raw.contains(':')) {
            val parts = raw.split(':')
            if (parts.size != 2) return null
            hour = parts[0].toIntOrNull() ?: return null
            minute = parts[1].toIntOrNull() ?: return null
        } else {
            if (!raw.all { it.isDigit() }) return null
            when (raw.length) {
                3 -> {
                    hour = raw.substring(0, 1).toInt()
                    minute = raw.substring(1).toInt()
                }
                4 -> {
                    hour = raw.substring(0, 2).toInt()
                    minute = raw.substring(2).toInt()
                }
                else -> return null
            }
        }
        if (hour !in 0..23 || minute !in 0..59) return null
        return "%02d:%02d".format(hour, minute)
    }

    fun newId(): String = "m" + UUID.randomUUID().toString().replace("-", "").take(10)

    fun toExam(
        course: String,
        date: String,
        startTime: String,
        endTime: String,
        place: String = "",
        seat: String = "",
        term: String = "",
        id: String = "",
        note: String = "",
    ): Exam {
        val seatText = seat.trim().removePrefix("座位").trim()
        return Exam(
            date = parseDate(date)?.toString().orEmpty(),
            startTime = normalizeTime(startTime).orEmpty(),
            endTime = normalizeTime(endTime).orEmpty(),
            course = course.trim(),
            place = place.trim().ifBlank { "待定" },
            seat = if (seatText.isBlank()) "" else "座位 $seatText",
            //否则同一学期的手动记录会因为写法不同而分到两组
            term = TermCode.key(term.trim()),
            manual = true,
            id = id.ifBlank { newId() },
            note = note.trim().take(8),
        )
    }

    fun sameSlot(a: Exam, b: Exam): Boolean =
        a.date == b.date &&
            a.startTime == b.startTime &&
            a.course.trim() == b.course.trim()

    fun Exam.hasTime(): Boolean = startTime.isNotBlank() && endTime.isNotBlank()

    //excludeId 用来排除自己（编辑已有记录时不能和自己比）。
    fun overlaps(candidate: Exam, others: List<Exam>, excludeId: String = candidate.id): List<Exam> {
        if (!candidate.hasTime()) return emptyList()
        val start = candidate.startMinute
        val end = candidate.endMinute
        if (end <= start) return emptyList()
        return others.filter { other ->
            !(excludeId.isNotBlank() && other.id == excludeId) &&
                other.hasTime() &&
                other.date == candidate.date &&
                other.startMinute < end &&
                start < other.endMinute
        }
    }

    fun overlapsIn(exams: List<Exam>): List<Exam> {
        val hit = LinkedHashSet<Exam>()
        exams.forEach { exam ->
            //用索引排除自己：id 可能为空，靠 id 排除会把「两条 id 都为空」误判成同一条
            val others = exams.filter { it !== exam }
            if (overlaps(exam, others, excludeId = exam.id.takeIf { it.isNotBlank() } ?: "").isNotEmpty()) {
                hit += exam
            }
        }
        return hit.sortedWith(compareBy({ it.date }, { it.startMinute }, { it.course }))
    }

    fun merge(fetched: List<Exam>, manual: List<Exam>): List<Exam> {
        val out = ArrayList<Exam>(fetched.size + manual.size)
        out.addAll(fetched)
        manual.forEach { entry ->
            if (fetched.none { sameSlot(it, entry) }) out.add(entry)
        }
        return out.sortedWith(compareBy({ it.date }, { it.startMinute }, { it.course }, { it.note }))
    }
}
