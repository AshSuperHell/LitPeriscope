package com.luolit.app.feature.exams

import com.luolit.app.core.data.jw.ManualExam
import com.luolit.app.core.model.Exam

/** 学业页的分段：作业（默认）或考试。 */
enum class AcademicSection(val index: Int) {
    Homework(0),
    Exams(1),
    ;

    companion object {
        fun fromIndex(index: Int): AcademicSection =
            entries.firstOrNull { it.index == index } ?: Homework

        /** 外部路由提示需要自动切到哪个分段；非学业页路由返回 null。 */
        fun fromRoute(route: String?): AcademicSection? = when (route?.trim()?.lowercase()) {
            "exam", "exams" -> Exams
            "homework" -> Homework
            else -> null
        }
    }
}

/**
 * 考试页的不可变 UI 状态；不持有 data 层类型。
 *
 * 教务考试与手动考试在 [ExamsMapper] 里合并后统一成 [ExamItemUi]：页面不需要知道
 * 一条记录是从哪来的，只看 [ExamItemUi.manual] 决定「能不能改」。
 */
data class ExamsUiState(
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    /** 没有可用登录态，正在看缓存。手动考试照常可改 —— 那是纯本地数据。 */
    val readOnly: Boolean = false,
    /** 当前筛选的学期键，空串 = 全部学期。 */
    val selectedTerm: String = "",
    val termOptions: List<ExamTermOptionUi> = emptyList(),
    val groups: List<ExamTermUi> = emptyList(),
    /** 合并后的总场次（含未筛选掉的），给副标题用。 */
    val total: Int = 0,
    /** 新增考试时默认落在的学期（按今天推算）。 */
    val currentTerm: String = "",
    /** 教学周列表，供表单「按周跳转」；没有课表快照时为空。 */
    val weeks: List<ExamWeekUi> = emptyList(),
    /** 当前学期课表里的课程名（去重），供作业列表过滤本学期课程。 */
    val currentTermCourses: List<String> = emptyList(),
    val error: String? = null,
)

/** 表单里的一周：周次 + 该周周一，选中后把日期跳到周一。 */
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

/**
 * 一条考试。
 *
 * 展示用的文案（[dateLabel] / [timeLabel] / [relative]）与编辑要用的原值（[rawDate] 等）
 * 都放在这里：表单回填时要的是 `2026-01-05`，不是 `1月5日 周一`。
 */
data class ExamItemUi(
    /** 手动记录的本机标识；教务来的考试为空串。 */
    val id: String,
    val course: String,
    val dateLabel: String,
    val timeLabel: String,
    val place: String,
    val seat: String,
    val note: String,
    /** 「今天 / 明天 / 3 天后 / 已结束」。日期解析不了时为空串。 */
    val relative: String,
    val manual: Boolean,
    val isPast: Boolean,
    val rawDate: String,
    val rawStartTime: String,
    val rawEndTime: String,
    val rawTerm: String,
)

/**
 * 新增 / 编辑表单的草稿。
 *
 * 校验与归一化都不在这里做判断 —— 全部交给 [ManualExam]：时间格式有几种写法、
 * 座位号要不要加「座位」前缀、学期代码怎么归一，都是它说了算，页面只负责把原因显示出来。
 */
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

    /** 能存就返回 null，否则是直接展示给用户的原因。 */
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
        /** 从一条已有的手动记录回填草稿。 */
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
