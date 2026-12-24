package com.luolit.app.feature.exams

import com.luolit.app.core.data.chaoxing.ChaoxingHomework
import com.luolit.app.core.data.chaoxing.ChaoxingService
import com.luolit.app.core.data.chaoxing.ChaoxingStatus

/** 作业列表筛选选项（右侧胶囊下拉）：待完成、已完成与已忽略。 */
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

/** 「学业」页内「作业」分段的只读界面状态。 */
data class HomeworkUiState(
    val items: List<ChaoxingHomework> = emptyList(),
    /** 用户手动忽略的待完成作业 id；仅作用于待完成/已忽略列表，不改变超星源数据。 */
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

/** 归一化课程名（转发至单一数据源 [ChaoxingService]）。 */
internal fun normalizeCourseName(raw: String): String = ChaoxingService.normalizeCourseName(raw)

/** 按教务当前学期课表过滤超星作业（转发至 [ChaoxingService]）。 */
internal fun filterCurrentTermHomeworks(
    items: List<ChaoxingHomework>,
    termCourses: List<String>,
): List<ChaoxingHomework> = ChaoxingService.filterByCurrentTerm(items, termCourses)

/** 已完成作业按学科分组；[course] 为空白时归入「未标注课程」。 */
internal data class HomeworkCourseGroup(
    val course: String,
    val items: List<ChaoxingHomework>,
)

/**
 * 按筛选选项与排序规则得出最终展示的作业列表：
 * - 待完成：本学期未提交、未截止（含未设期限）且未被忽略的作业，按截止最早排最上面；
 * - 已完成：合并「待批阅 / 待互评 / 已互评 / 已完成」（待批阅、待互评放前面方便关注）；
 * - 已忽略：被用户忽略、仍在本学期且未截止的作业，按截止最早排序。
 */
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

/** 待批阅 / 待互评都是等别人处理，排在已完成前面；已互评 / 已完成随后。 */
private fun ChaoxingStatus.finishedSortRank(): Int = when (this) {
    ChaoxingStatus.Reviewing -> 0
    ChaoxingStatus.PeerPending -> 1
    else -> 2
}

/**
 * 「已完成」按学科分组：组顺序沿用列表顺序（有待批阅的学科在前），
 * 组内保持待批阅优先、再按作业名排序。
 */
internal fun finishedHomeworkGroupsOf(
    items: List<ChaoxingHomework>,
    termCourses: List<String>,
): List<HomeworkCourseGroup> = visibleHomeworksOf(items, termCourses, HomeworkFilter.Finished)
    .groupBy { it.course.trim().ifBlank { "未标注课程" } }
    .map { (course, rows) -> HomeworkCourseGroup(course, rows) }
