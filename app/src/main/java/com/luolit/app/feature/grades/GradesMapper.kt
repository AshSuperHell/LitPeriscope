package com.luolit.app.feature.grades

import com.luolit.app.data.GradeItem
import com.luolit.app.data.Stat
import com.luolit.app.ui.Phase
import com.luolit.app.ui.UiState
import com.luolit.app.ui.activeGradeTerm
import com.luolit.app.ui.gradeStatFor
import com.luolit.app.ui.mergeTerms
import com.luolit.app.ui.termKey
import com.luolit.app.ui.visibleGradeTerms
import java.util.Locale

/** data 层状态 → 成绩页 UI 状态。唯一允许 data 类型进入 feature 的边界。 */
fun UiState.toGradesUiState(): GradesUiState {
    val grades = snapshot?.data?.grades
    val isLoading = phase == Phase.Boot
    if (grades == null) {
        return GradesUiState(
            isLoading = isLoading,
            isRefreshing = refreshing,
            requiresLogin = !isLoading,
            error = error,
        )
    }

    val keys = mergeTerms(emptyList(), grades.terms.map { it.name })
    val active = activeGradeTerm(keys, gradeTerm)
    val visible = visibleGradeTerms(grades.terms, active, gradeQuery.trim())

    return GradesUiState(
        isLoading = false,
        isRefreshing = refreshing,
        requiresLogin = false,
        query = gradeQuery,
        selectedTerm = active,
        termOptions = keys.map { key ->
            val term = grades.terms.firstOrNull { termKey(it.name) == key }
            GradeTermOptionUi(
                key = key,
                title = term?.label?.ifBlank { term.name } ?: key,
                courseCount = term?.items?.size ?: 0,
            )
        },
        stats = gradeStatFor(grades.terms, active, grades.stat)?.toUi(),
        terms = visible.map { term ->
            GradeTermUi(
                key = termKey(term.name),
                title = term.label.ifBlank { term.name },
                courses = term.items.map { it.toUi() },
            )
        },
        error = error,
    )
}

private fun Stat.toUi() = GradeStatsUi(
    courses = courses,
    credit = credit,
    average = avg.toDisplay(),
    gpa = gpa.toDisplay(),
)

private fun GradeItem.toUi() = GradeCourseUi(
    course = course,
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
