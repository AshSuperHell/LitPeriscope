package com.luolit.app.feature.grades

/** 成绩页的不可变 UI 状态；不持有 data 层类型。 */
data class GradesUiState(
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val requiresLogin: Boolean = false,
    val readOnly: Boolean = false,
    val query: String = "",
    val selectedTerm: String = "",
    val termOptions: List<GradeTermOptionUi> = emptyList(),
    val stats: GradeStatsUi? = null,
    val terms: List<GradeTermUi> = emptyList(),
    val error: String? = null,
)

/** 学业概况只留门数与绩点：学分与加权均分对「我这学期学得怎样」没有额外信息。 */
data class GradeStatsUi(
    val courses: Int,
    val gpa: String,
)

data class GradeTermOptionUi(
    val key: String,
    val title: String,
    val courseCount: Int,
)

data class GradeTermUi(
    val key: String,
    val title: String,
    val courses: List<GradeCourseUi>,
)

data class GradeCourseUi(
    val course: String,
    val score: String,
    val gradePoint: String,
)
