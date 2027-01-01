package com.openlit.litkoi.feature.exams

import com.openlit.litkoi.core.data.jw.ManualExam
import com.openlit.litkoi.core.model.Exam

enum class AcademicSection(val index: Int) {
    Homework(0),
    Exams(1),
    ;

    companion object {
        fun fromIndex(index: Int): AcademicSection =
            entries.firstOrNull { it.index == index } ?: Homework

        fun fromRoute(route: String?): AcademicSection? = when (route?.trim()?.lowercase()) {
            "exam", "exams" -> Exams
            "homework" -> Homework
            else -> null
        }
    }
}

data class ExamsUiState(
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val readOnly: Boolean = false,
    val selectedTerm: String = "",
    val termOptions: List<ExamTermOptionUi> = emptyList(),
    val groups: List<ExamTermUi> = emptyList(),
    val total: Int = 0,
    val currentTerm: String = "",
    val weeks: List<ExamWeekUi> = emptyList(),
    val currentTermCourses: List<String> = emptyList(),
    val error: String? = null,
)

data class ExamWeekUi(
    val no: Int,
    val label: String,
    val monday: String,
)

data class ExamTermOptionUi(
    val key: String,
    val title: String,
    val count: Int,
)

data class ExamTermUi(
    val key: String,
    val title: String,
    val exams: List<ExamItemUi>,
)

data class ExamItemUi(
    val id: String,
    val course: String,
    val dateLabel: String,
    val timeLabel: String,
    val place: String,
    val seat: String,
    val note: String,
    val relative: String,
    val manual: Boolean,
    val isPast: Boolean,
    val rawDate: String,
    val rawStartTime: String,
    val rawEndTime: String,
    val rawTerm: String,
)

data class ExamDraft(
    val id: String = "",
    val course: String = "",
    val date: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val place: String = "",
    val seat: String = "",
    val term: String = "",
    val note: String = "",
) {
    val isNew: Boolean get() = id.isBlank()

    fun validate(): String? = ManualExam.validate(course, date, startTime, endTime, term)

    fun toExam(): Exam = ManualExam.toExam(
        course = course,
        date = date,
        startTime = startTime,
        endTime = endTime,
        place = place,
        seat = seat,
        term = term,
        id = id,
        note = note,
    )

    companion object {
        fun of(item: ExamItemUi): ExamDraft = ExamDraft(
            id = item.id,
            course = item.course,
            date = item.rawDate,
            startTime = item.rawStartTime,
            endTime = item.rawEndTime,
            place = item.place,
            seat = item.seat.removePrefix("座位").trim(),
            term = item.rawTerm,
            note = item.note,
        )
    }
}
