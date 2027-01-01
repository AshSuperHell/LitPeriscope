package com.openlit.litkoi.feature.grades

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
