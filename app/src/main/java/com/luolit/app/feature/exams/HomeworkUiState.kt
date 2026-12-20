package com.luolit.app.feature.exams

import com.luolit.app.core.data.chaoxing.ChaoxingHomework
import com.luolit.app.core.data.chaoxing.ChaoxingStatus

/** 作业列表筛选选项（右侧胶囊下拉）：只留未完成与已完成两项。 */
enum class HomeworkFilter(val label: String) {
    Pending("未完成"),
    Finished("已完成"),
    ;

    fun matches(item: ChaoxingHomework): Boolean = when (this) {
        Pending -> item.status == ChaoxingStatus.Pending
        Finished -> item.status == ChaoxingStatus.Reviewing || item.status == ChaoxingStatus.Finished
    }
}

/** 「学业」页内「作业」分段的只读界面状态。 */
data class HomeworkUiState(
    val items: List<ChaoxingHomework> = emptyList(),
    val loaded: Boolean = false,
    val busy: Boolean = false,
    val hasSso: Boolean = true,
    val error: String? = null,
    val fetchedAt: Long = 0L,
) {
    val pendingCount: Int get() = items.count { it.status == ChaoxingStatus.Pending }
    /** 有「剩余xx」倒计时的进行中未提交作业数量。 */
    val activePendingCount: Int get() = items.count { it.isPending && it.hasDeadline }
    val urgentCount: Int get() = items.count { it.isUrgent }
}

private val COURSE_PAREN = Regex("""\([^)]*\)""")
private val COURSE_PREFIX = Regex(
    """^(?:20\d{2}\s*[-–]\s*20\d{2}\s*[-–]?\s*[12秋春]?\s*|20\d{2}[秋春上下学期]*\s*|\d{2}[秋春级]\s*|\d{2}(?=[\u4e00-\u9fa5a-z]))""",
)
private val COURSE_NOISE = Regex("""[\s\-_—·.,，。、:：;；/\\]+""")

/**
 * 归一化课程名用于跨平台比对（教务课表 vs 超星《26概率论与数理统计》）。
 */
internal fun normalizeCourseName(raw: String): String {
    var s = raw.trim()
        .removePrefix("《")
        .removeSuffix("》")
        .replace('（', '(')
        .replace('）', ')')
        .lowercase()
    s = COURSE_PAREN.replace(s, "")
    s = COURSE_PREFIX.replace(s, "")
    s = COURSE_NOISE.replace(s, "")
    return s
}

/**
 * 按教务当前学期课表过滤超星作业：
 * 课表为空（还没拉到快照）时不过滤，避免空白。
 */
internal fun filterCurrentTermHomeworks(
    items: List<ChaoxingHomework>,
    termCourses: List<String>,
): List<ChaoxingHomework> {
    val normalizedRefs = termCourses
        .map(::normalizeCourseName)
        .filter { it.isNotEmpty() }
        .toSet()
    if (normalizedRefs.isEmpty()) return items
    return items.filter { item ->
        val target = normalizeCourseName(item.course)
        if (target.isEmpty()) return@filter false
        if (target in normalizedRefs) return@filter true
        normalizedRefs.any { ref ->
            minOf(target.length, ref.length) >= 3 && (target.contains(ref) || ref.contains(target))
        }
    }
}

/**
 * 按筛选选项与排序规则得出最终展示的作业列表：
 * - 未完成：按截止时间从早到晚排最上面，无倒计时的紧随其后；
 * - 已完成：合并「待批阅」和「已完成」（待批阅放前面方便关注）。
 */
internal fun visibleHomeworksOf(
    items: List<ChaoxingHomework>,
    termCourses: List<String>,
    filter: HomeworkFilter,
): List<ChaoxingHomework> {
    val scoped = filterCurrentTermHomeworks(items, termCourses).filter { filter.matches(it) }
    return when (filter) {
        HomeworkFilter.Pending -> scoped.sortedWith(
            compareBy<ChaoxingHomework> { it.remainMinutes }
                .thenBy { it.name },
        )
        HomeworkFilter.Finished -> scoped.sortedWith(
            compareBy<ChaoxingHomework> { if (it.status == ChaoxingStatus.Reviewing) 0 else 1 }
                .thenBy { it.name },
        )
    }
}
