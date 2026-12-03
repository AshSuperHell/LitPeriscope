package com.luolit.app.core.model

/** 空串等价于全部；失效的学期选择回退到全部。 */
fun activeGradeTerm(termKeys: List<String>, picked: String): String =
    if (picked in termKeys) picked else ""

/** 按学期与搜索词过滤；搜索命中时只保留命中的课程。 */
fun visibleGradeTerms(
    terms: List<GradeTerm>,
    activeTerm: String,
    query: String,
): List<GradeTerm> {
    val scoped = if (activeTerm.isBlank()) {
        terms
    } else {
        terms.filter { TermCode.key(it.name) == activeTerm }
    }
    if (query.isBlank()) return scoped
    return scoped.mapNotNull { term ->
        val items = term.items.filter { it.course.contains(query, ignoreCase = true) }
        if (items.isEmpty()) null else term.copy(items = items)
    }
}

/** 全部学期使用累计统计，单学期使用该学期统计。 */
fun gradeStatFor(terms: List<GradeTerm>, activeTerm: String, overall: GradeStat): GradeStat? =
    if (activeTerm.isBlank()) {
        overall
    } else {
        terms.firstOrNull { TermCode.key(it.name) == activeTerm }?.stat
    }
