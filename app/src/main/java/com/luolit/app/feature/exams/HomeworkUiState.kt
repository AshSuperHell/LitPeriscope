package com.luolit.app.feature.exams

import com.luolit.app.core.data.chaoxing.ChaoxingHomework
import com.luolit.app.core.data.chaoxing.ChaoxingStatus

/** 作业列表筛选标签。 */
enum class HomeworkFilter(val label: String) {
    Pending("待交"),
    Reviewing("待批阅"),
    Finished("已完成"),
    All("全部"),
    ;

    fun matches(item: ChaoxingHomework): Boolean = when (this) {
        Pending -> item.status == ChaoxingStatus.Pending
        Reviewing -> item.status == ChaoxingStatus.Reviewing
        Finished -> item.status == ChaoxingStatus.Finished
        All -> true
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
    /** 无倒计时 / 已截止的往期未提交作业数量。 */
    val pastPendingCount: Int get() = items.count { it.isPastOrNoDeadline }
    val urgentCount: Int get() = items.count { it.isUrgent }
}
