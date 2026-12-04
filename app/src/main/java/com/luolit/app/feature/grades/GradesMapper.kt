package com.luolit.app.feature.grades

import com.luolit.app.core.data.GradesRepositoryState
import com.luolit.app.core.model.GradeItem
import com.luolit.app.core.model.GradeStat
import com.luolit.app.core.model.GradeStats
import com.luolit.app.core.model.TermCode
import com.luolit.app.core.model.activeGradeTerm
import com.luolit.app.core.model.gradeStatFor
import com.luolit.app.core.model.visibleGradeTerms
import java.util.Locale

/** Repository 状态 + 页面选择 → 成绩页 UI 状态；不依赖 TaskViewModel / UiState。 */
fun GradesRepositoryState.toGradesUiState(
    query: String,
    selectedTerm: String,
): GradesUiState {
    val grades = this.grades
    val isLoading = this.isLoading
    if (grades == null) {
        return GradesUiState(
            isLoading = isLoading,
            isRefreshing = isRefreshing,
            requiresLogin = requiresLogin,
            readOnly = readOnly,
            query = query,
            error = error,
        )
    }

    val keys = TermCode.merge(emptyList(), grades.terms.map { it.name })
    val active = activeGradeTerm(keys, selectedTerm)
    val visible = visibleGradeTerms(grades.terms, active, query.trim())

    return GradesUiState(
        isLoading = false,
        isRefreshing = isRefreshing,
        requiresLogin = false,
        readOnly = readOnly,
        query = query,
        selectedTerm = active,
        termOptions = keys.map { key ->
            val term = grades.terms.firstOrNull { TermCode.key(it.name) == key }
            GradeTermOptionUi(
                key = key,
                title = term?.label?.ifBlank { term.name } ?: key,
                courseCount = term?.items?.size ?: 0,
            )
        },
        stats = gradeStatFor(visible, active, query.trim(), grades.stat)?.toUi(),
        terms = visible.map { term ->
            GradeTermUi(
                key = TermCode.key(term.name),
                title = term.label.ifBlank { term.name },
                courses = term.items.map { it.toUi() },
            )
        },
        error = error,
    )
}

private fun GradeStat.toUi() = GradeStatsUi(
    courses = courses,
    credit = credit,
    average = avg.toDisplay(),
    gpa = gpa.toDisplay(),
)

private fun GradeItem.toUi() = GradeCourseUi(
    course = GradeStats.displayCourse(course),
    credit = credit,
    score = scoreText.ifBlank { score.toDisplay() },
    gradePoint = gp.toDisplay(),
)

private fun Double?.toDisplay(): String = when {
    this == null -> "—"
    this.isNaN() || this.isInfinite() -> "—"
    this % 1.0 == 0.0 -> String.format(Locale.CHINA, "%.0f", this)
    else -> String.format(Locale.CHINA, "%.2f", this).trimEnd('0').trimEnd('.')
}
