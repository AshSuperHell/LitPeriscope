package com.luolit.app.ui

import com.luolit.app.data.GradeTerm
import com.luolit.app.data.Stat

/**
 * 成绩页的显示范围与统计口径，纯逻辑，新旧界面共用。
 *
 * 页面可以重写，但这三条规则不能变：
 *  - 空串等价于「全部」，不能变成「一个学期都没选中」；
 *  - 存下来的学期被新数据淘汰后回到全部，而不是空白页；
 *  - 四宫格统计必须跟着显示范围走，不能上面写单学期、下面写累计。
 */
fun activeGradeTerm(termKeys: List<String>, picked: String): String =
    if (picked in termKeys) picked else ""

/** 按学期与搜索词过滤；搜索命中时只留命中的课程，空学期整块移除。 */
fun visibleGradeTerms(
    terms: List<GradeTerm>,
    activeTerm: String,
    query: String,
): List<GradeTerm> {
    val scoped = if (activeTerm.isBlank()) {
        terms
    } else {
        terms.filter { termKey(it.name) == activeTerm }
    }
    if (query.isBlank()) return scoped
    return scoped.mapNotNull { term ->
        val items = term.items.filter { it.course.contains(query, ignoreCase = true) }
        if (items.isEmpty()) null else term.copy(items = items)
    }
}

/** 全部学期用累计口径；单学期用该学期口径；学期已失效时返回空。 */
fun gradeStatFor(terms: List<GradeTerm>, activeTerm: String, overall: Stat): Stat? =
    if (activeTerm.isBlank()) {
        overall
    } else {
        terms.firstOrNull { termKey(it.name) == activeTerm }?.stat
    }
