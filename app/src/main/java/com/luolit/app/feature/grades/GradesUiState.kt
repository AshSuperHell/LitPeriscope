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

data class GradeStatsUi(
    val courses: Int,
    val credit: Double,
    val average: String,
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
    val credit: Double,
    val score: String,
    val gradePoint: String,
)
