package com.luolit.app.ui

import com.luolit.app.data.GradeTerm
import com.luolit.app.data.Stat

/** 成绩显示范围的兼容入口；唯一实现位于 core:model。 */
fun activeGradeTerm(termKeys: List<String>, picked: String): String =
    com.luolit.app.core.model.activeGradeTerm(termKeys, picked)

fun visibleGradeTerms(
    terms: List<GradeTerm>,
    activeTerm: String,
    query: String,
): List<GradeTerm> = com.luolit.app.core.model.visibleGradeTerms(terms, activeTerm, query)

fun gradeStatFor(terms: List<GradeTerm>, activeTerm: String, overall: Stat): Stat? =
    com.luolit.app.core.model.gradeStatFor(terms, activeTerm, overall)
