package com.luolit.app.core.data

import com.luolit.app.core.model.GradeItem
import com.luolit.app.core.model.GradeStat
import com.luolit.app.core.model.GradeTerm
import com.luolit.app.core.model.Grades
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.TimetableData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 快照读回后必须重算统计，不能直接信 `stat` 字段。
 *
 * 旧快照里的 stat 可能缺字段或使用旧口径，items 才是事实。
 */
class SnapshotRecalculatorTest {

    private fun item(course: String, credit: Double, score: Double?, gp: Double?, name: String = course) =
        GradeItem(course = name, credit = credit, score = score, gp = gp)

    private fun snapshot(items: List<GradeItem>): Snapshot {
        val data = TimetableData(
            grades = Grades(
                terms = listOf(GradeTerm("2025-2026-2", "2025-2026-2", items, GradeStat())),
                stat = GradeStat(), // 故意留空：模拟旧快照没填
            ),
        )
        return Snapshot(data)
    }

    @Test
    fun `stat 由 items 重算 不信快照里的字段`() {
        val items = listOf(
            item("高数", 4.0, 92.0, 4.1),
            item("大物", 3.0, 85.0, 3.6),
            item("英语", 2.0, 88.0, 3.9),
        )
        val recalc = SnapshotRecalculator.snapshotOf(snapshot(items))
        val stat = recalc.data.grades.stat

        assertEquals(3, stat.courses)
        assertEquals(9.0, stat.credit, 1e-6)
        assertNotNull("必须算出 GPA", stat.gpa)
        assertNotNull("必须算出均分", stat.avg)
        assertEquals("三门课里一门 ≥90 是优秀", 1, stat.excellent)
    }

    @Test
    fun `优秀课程能正确计数`() {
        val items = listOf(
            item("A", 1.0, 95.0, 4.5),
            item("B", 1.0, 91.0, 4.2),
            item("C", 1.0, 90.0, 4.0),
            item("D", 1.0, 89.0, 3.9),
            item("E", 1.0, null, 4.3),
            item("F", 1.0, null, 3.8),
        )
        assertEquals(4, SnapshotRecalculator.snapshotOf(snapshot(items)).data.grades.stat.excellent)
    }

    @Test
    fun `GPA 按教务口径算 不含通识选修`() {
        val items = listOf(
            item("高数", 4.0, 90.0, 4.0, name = "高等数学"),
            item("m论语", 1.0, 99.0, 4.9, name = "m《论语》精读"),
            item("x摄影", 1.0, 98.0, 4.8, name = "x摄影基础与鉴赏（线下）"),
            item("英语", 2.0, 80.0, 3.2),
        )
        val gpa = SnapshotRecalculator.snapshotOf(snapshot(items)).data.grades.stat.gpa
        assertNotNull(gpa)
        assertEquals(3.73, gpa!!, 0.01)
    }

    @Test
    fun `保留 items 本身 不被重算弄丢`() {
        val items = listOf(item("高数", 4.0, 90.0, 4.0))
        val recalc = SnapshotRecalculator.snapshotOf(snapshot(items))
        assertEquals(1, recalc.data.grades.terms[0].items.size)
        assertTrue(recalc.data.grades.terms[0].items[0].course.isNotBlank())
    }
}
