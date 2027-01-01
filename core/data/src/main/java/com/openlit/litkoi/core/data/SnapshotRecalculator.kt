package com.openlit.litkoi.core.data

import com.openlit.litkoi.core.model.GradeItem
import com.openlit.litkoi.core.model.GradeStat
import com.openlit.litkoi.core.model.GradeTerm
import com.openlit.litkoi.core.model.Grades
import com.openlit.litkoi.core.model.GradeStats
import com.openlit.litkoi.core.model.Snapshot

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
