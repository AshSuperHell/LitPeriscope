package com.luolit.app.model

import com.luolit.app.core.model.Exam

/**
 * 考试页的界面状态。
 *
 * [manual] 是用户手敲的期末考试（教务只发公共课），[term] 是当前筛选的学期代码，
 * 空串表示「全部学期」。
 *
 * 两者放在同一个对象里：筛选条件变了、列表变了，页面都要整体重算一次分组，
 * 拆成两条流只会让页面收到两次半成品状态。
 */
data class ExamsUiState(
    val manual: List<Exam> = emptyList(),
    val term: String = "",
) {
    /** 按学期筛选后的手动考试；`term` 为空时返回全部。 */
    val visible: List<Exam>
        get() = if (term.isBlank()) manual else manual.filter { it.term == term }
}
