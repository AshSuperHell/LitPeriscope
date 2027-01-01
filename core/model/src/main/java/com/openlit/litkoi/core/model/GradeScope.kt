package com.openlit.litkoi.core.model

fun activeGradeTerm(termKeys: List<String>, picked: String): String =
    if (picked in termKeys) picked else ""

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

//页面副标题写的是「按当前显示范围统计」，所以三种范围必须一一对应
//有搜索词：只统计命中的课程，否则会出现「列表 2 门、上面写 53 门」的自相矛盾
fun gradeStatFor(
    visibleTerms: List<GradeTerm>,
    activeTerm: String,
    query: String,
    overall: GradeStat,
): GradeStat? = when {
    query.isNotBlank() ->
        visibleTerms.flatMap { it.items }.takeIf { it.isNotEmpty() }?.let(GradeStats::statOf)

    activeTerm.isBlank() -> overall
    else -> visibleTerms.firstOrNull()?.stat
}
