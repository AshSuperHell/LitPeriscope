package com.luolit.app.data

/**
 * 快照读回后的**重算**。
 *
 * 旧快照里 `stat` 字段可能是过期版本（比如只有 `courses`/`credit`，没有 `gpa`/`excellent`），
 * 或者说不清是哪个口径算出来的。与其要求用户重新拉一次网络数据，
 * 就在读回快照后**用 items 重新算一遍** —— `GradeItem` 是事实（分数、绩点都在），
 * 派生的统计跟着重算永远一致。
 *
 * 这样做的另一个好处：**改口径不用让用户清缓存**。GPA 算法、优秀线、
 * 通识选修识别规则改了，下次读快照就自动按新口径重算。
 */
object SnapshotRecalc {

    /** 用 items 重新算一份 [Stat]。 */
    fun statOf(items: List<GradeItem>): Stat {
        var credit = 0.0
        for (item in items) credit += item.credit
        return Stat(
            courses = items.size,
            credit = DataService.round2(credit),
            avg = GradeStats.average(items)?.let { DataService.round2(it) },
            gpa = GradeStats.gpa(items)?.let { DataService.round2(it) },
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
}
