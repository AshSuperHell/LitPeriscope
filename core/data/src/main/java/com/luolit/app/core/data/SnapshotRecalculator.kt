package com.luolit.app.core.data

import com.luolit.app.core.model.GradeItem
import com.luolit.app.core.model.GradeStat
import com.luolit.app.core.model.GradeTerm
import com.luolit.app.core.model.Grades
import com.luolit.app.core.model.GradeStats
import com.luolit.app.core.model.Snapshot

/**
 * 快照读回后的统计重算。
 *
 * 旧快照里的 `stat` 可能缺字段或使用旧口径，但 `items` 是事实。
 * 读回后按当前口径重算，缓存升级和统计规则变更都不需要用户清缓存。
 */
object SnapshotRecalculator {

    /** 用 items 重新算一份 [GradeStat]。 */
    fun statOf(items: List<GradeItem>): GradeStat {
        var credit = 0.0
        for (item in items) credit += item.credit
        return GradeStat(
            courses = items.size,
            credit = round2(credit),
            avg = GradeStats.average(items)?.let(::round2),
            gpa = GradeStats.gpa(items)?.let(::round2),
            excellent = GradeStats.excellentCount(items),
        )
    }

    /** 重建一个 [GradeTerm]，让 stat 与 items 一致。 */
    fun termOf(term: GradeTerm): GradeTerm = term.copy(stat = statOf(term.items))

    /** 重建整个 [Snapshot]。 */
    fun snapshotOf(snapshot: Snapshot): Snapshot {
        val data = snapshot.data
        val terms = data.grades.terms.map { termOf(it) }
        val all = terms.flatMap { it.items }
        val grades = Grades(terms, statOf(all))
        return snapshot.copy(data = data.copy(grades = grades))
    }

    private fun round2(value: Double): Double = Math.round(value * 100.0) / 100.0
}
