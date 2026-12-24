package com.luolit.app.core.data

import com.luolit.app.core.model.GradeItem
import com.luolit.app.core.model.GradeStat
import com.luolit.app.core.model.GradeTerm
import com.luolit.app.core.model.Grades
import com.luolit.app.core.model.GradeStats
import com.luolit.app.core.model.Snapshot

object SnapshotRecalculator {

    fun statOf(items: List<GradeItem>): GradeStat = GradeStats.statOf(items)

    fun termOf(term: GradeTerm): GradeTerm = term.copy(stat = statOf(term.items))

    fun snapshotOf(snapshot: Snapshot): Snapshot {
        val data = snapshot.data
        val terms = data.grades.terms.map { termOf(it) }
        val all = terms.flatMap { it.items }
        val grades = Grades(terms, statOf(all))
        return snapshot.copy(data = data.copy(grades = grades))
    }
}
