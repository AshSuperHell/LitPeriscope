package com.openlit.litkoi.feature.exams

import com.openlit.litkoi.core.data.chaoxing.ChaoxingHomework
import com.openlit.litkoi.core.data.chaoxing.ChaoxingService
import com.openlit.litkoi.core.data.chaoxing.ChaoxingStatus

enum class HomeworkFilter(val label: String) {
    Pending("待完成"),
    Finished("已完成"),
    Ignored("已忽略"),
    ;

    fun matches(item: ChaoxingHomework): Boolean = when (this) {
        Pending -> item.isActivePending
        Finished -> item.status.isHandedIn
        Ignored -> false
    }
}

data class HomeworkUiState(
    val items: List<ChaoxingHomework> = emptyList(),
    val ignoredIds: Set<String> = emptySet(),
    val loaded: Boolean = false,
    val busy: Boolean = false,
    val hasSso: Boolean = true,
    val error: String? = null,
    val fetchedAt: Long = 0L,
) {
    val activePendingCount: Int get() = items.count { it.isActivePending && it.id !in ignoredIds }
    val urgentCount: Int get() = items.count { it.isUrgent && it.id !in ignoredIds }
}

internal fun normalizeCourseName(raw: String): String = ChaoxingService.normalizeCourseName(raw)

internal fun filterCurrentTermHomeworks(
    items: List<ChaoxingHomework>,
    termCourses: List<String>,
): List<ChaoxingHomework> = ChaoxingService.filterByCurrentTerm(items, termCourses)

internal data class HomeworkCourseGroup(
    val course: String,
    val items: List<ChaoxingHomework>,
)

//待完成含未设期限、排除已截止和已忽略；已忽略只含本学期未截止作业。
internal fun visibleHomeworksOf(
    items: List<ChaoxingHomework>,
    termCourses: List<String>,
    filter: HomeworkFilter,
    ignoredIds: Set<String> = emptySet(),
): List<ChaoxingHomework> = when (filter) {
    HomeworkFilter.Pending -> ChaoxingService.activePendingHomeworks(items, termCourses)
        .filter { it.id !in ignoredIds }
    HomeworkFilter.Finished -> ChaoxingService.filterByCurrentTerm(items, termCourses)
        .filter { filter.matches(it) }
        .sortedWith(
            compareBy<ChaoxingHomework> { it.status.finishedSortRank() }
                .thenBy { it.name },
        )
    HomeworkFilter.Ignored -> ChaoxingService.activePendingHomeworks(items, termCourses)
        .filter { it.id in ignoredIds }
}

private fun ChaoxingStatus.finishedSortRank(): Int = when (this) {
    ChaoxingStatus.Reviewing -> 0
    ChaoxingStatus.PeerPending -> 1
    else -> 2
}

internal fun finishedHomeworkGroupsOf(
    items: List<ChaoxingHomework>,
    termCourses: List<String>,
): List<HomeworkCourseGroup> = visibleHomeworksOf(items, termCourses, HomeworkFilter.Finished)
    .groupBy { it.course.trim().ifBlank { "未标注课程" } }
    .map { (course, rows) -> HomeworkCourseGroup(course, rows) }
