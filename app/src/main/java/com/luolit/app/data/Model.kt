package com.luolit.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import java.time.LocalDate

/** 课程表里的一节课。 */
@Serializable
data class Lesson(
    val date: String,
    val weekday: Int,
    val startTime: String,
    val endTime: String,
    val startSection: Int,
    val endSection: Int,
    val periods: Int,
    val course: String,
    val teacher: String,
    val place: String,
    /** 教务给出的教学周序号，0 表示未知。 */
    val week: Int = 0,
) {
    val startMinute: Int get() = minutesOf(startTime)
    val endMinute: Int get() = minutesOf(endTime)
    val dateLocal: LocalDate get() = LocalDate.parse(date)
    val weekNumber: Int get() = week
    val sectionLabel: String get() = "${startSection.toString().padStart(2, '0')}-${endSection.toString().padStart(2, '0')} 节"

    val meta: String get() = listOf(teacher, place).filter { it.isNotBlank() }.joinToString(" · ")

    companion object {
        fun minutesOf(hhmm: String): Int {
            val parts = hhmm.split(':')
            if (parts.size < 2) return 0
            val h = parts[0].toIntOrNull() ?: return 0
            val m = parts[1].toIntOrNull() ?: return 0
            return h * 60 + m
        }
    }
}

@Serializable
data class WeekDay(
    val date: String,
    val weekday: Int,
)

@Serializable
data class Week(
    val no: Int,
    val monday: String,
    val sunday: String,
    val days: List<WeekDay>,
    val lessons: List<Lesson>,
) {
    fun lessonsOn(date: String): List<Lesson> = lessons.filter { it.date == date }.sortedBy { it.startMinute }
}

@Serializable
data class Term(
    val code: String = "",
    val label: String = "",
)

@Serializable
data class Span(
    val start: String = "",
    val end: String = "",
)

// 成绩模型已移至 core:model。保留别名，避免本次重构扩散到所有业务文件。
typealias GradeItem = com.luolit.app.core.model.GradeItem
typealias Stat = com.luolit.app.core.model.GradeStat
typealias GradeTerm = com.luolit.app.core.model.GradeTerm

/** 一条考试安排。教务 lx=ks 事件，或者用户手动添加（见 [ManualExam]）。 */
@Serializable
data class Exam(
    val date: String,
    val startTime: String,
    val endTime: String,
    val course: String,
    val place: String,
    val seat: String = "",
    val week: String = "",
    val teacher: String = "",
    val term: String = "",
    /** 手动添加的记录：教务只发布公共课考试，专业课的期末只能自己记。 */
    val manual: Boolean = false,
    /** 手动记录在本地的标识；教务来的考试为空串。 */
    val id: String = "",
    /** 手动记录的备注（期中 / 期末 / 补考）：同一门课有多场考试时用来区分。 */
    val note: String = "",
) {
    val startMinute: Int get() = Lesson.minutesOf(startTime)
    val endMinute: Int get() = Lesson.minutesOf(endTime)
    val dateLocal: LocalDate get() = LocalDate.parse(date)
}

typealias Grades = com.luolit.app.core.model.Grades

@Serializable
data class TimetableData(
    val term: Term = Term(),
    val currentWeek: Int = 0,
    val today: String = "",
    val span: Span = Span(),
    val weeks: List<Week> = emptyList(),
    val grades: Grades = Grades(),
    val exams: List<Exam> = emptyList(),
    val fetchedAt: String = "",
    val source: String = "",
)

@Serializable
data class User(
    val name: String = "",
    val id: String = "",
)

/** 一次成功拉取的结果。 */
@Serializable
data class Snapshot(
    val data: TimetableData,
    val user: User = User(),
)

/** 接口错误：auth=true 表示登录态失效。 */
class ApiException(
    val auth: Boolean,
    message: String,
    val raw: JsonElement? = null,
    /** 统一身份认证进入了企业微信动态码步骤：后台静默登录必须停手，改由用户手动完成。 */
    val codeRequired: Boolean = false,
) : Exception(message)
