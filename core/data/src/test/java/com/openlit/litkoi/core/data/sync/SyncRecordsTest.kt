package com.openlit.litkoi.core.data.sync

import com.openlit.litkoi.core.model.Exam
import com.openlit.litkoi.core.model.Lesson
import com.openlit.litkoi.core.model.Span
import com.openlit.litkoi.core.model.Term
import com.openlit.litkoi.core.model.Week
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncRecordsTest {
    private val exam = Exam("2026-12-14", "09:00", "10:00", "高数", "A101", manual = true, id = "m1")

    @Test
    fun `旧设备全量缺项不能删除另一台设备新增的记录`() {
        val original = ExamRecords.values(listOf(exam))
        val left = RecordSync.seed(original, 10)
        val added = exam.copy(id = "m2", course = "英语")
        val right = ExamRecords.update(left, listOf(exam, added), 20)
        val oldFile = RecordSync.seed(original, 99)

        assertEquals(setOf("高数", "英语"), ExamRecords.exams(RecordSync.merge(right, oldFile)).map { it.course }.toSet())
        assertEquals(20L, right.getValue("id:m2").changedAt)
    }

    @Test
    fun `删除挡住离线旧记录 但更新后的同一条记录仍能保留`() {
        val original = RecordSync.seed(ExamRecords.values(listOf(exam)), 10)
        val deleted = ExamRecords.update(original, emptyList(), 30)
        val stale = ExamRecords.update(original, listOf(exam.copy(place = "A105")), 20)
        val newer = ExamRecords.update(original, listOf(exam.copy(place = "A205")), 40)
        val onWire = requireNotNull(RecordSync.decode(RecordSync.encode(deleted)))

        assertTrue(ExamRecords.exams(RecordSync.merge(onWire, stale)).isEmpty())
        assertNull(onWire.getValue("id:m1").value)
        assertEquals("A205", ExamRecords.exams(RecordSync.merge(onWire, newer)).single().place)
        assertEquals(RecordSync.merge(onWire, newer), RecordSync.merge(newer, onWire))
    }

    @Test
    fun `不同设备同时改设置字段 两个设置都保留`() {
        val old = mapOf("themeMode" to JsonPrimitive("Light"), "nickname" to JsonPrimitive("同学"))
        val base = RecordSync.seed(old, 10)
        val left = RecordSync.update(base, old + ("themeMode" to JsonPrimitive("Dark")), 20)
        val right = RecordSync.update(base, old + ("nickname" to JsonPrimitive("")), 21)
        val merged = RecordSync.merge(left, right)

        assertEquals(JsonPrimitive("Dark"), merged.getValue("themeMode").value)
        assertEquals(JsonPrimitive(""), merged.getValue("nickname").value)
        assertEquals(10L, left.getValue("nickname").changedAt)
        assertEquals(JsonPrimitive(""), legacyPrefRecords(SyncPrefs(hasNickname = true), 22).getValue("nickname").value)
    }

    @Test
    fun `课表更新只删除明确在查询范围内消失的课程`() {
        fun lesson(day: String, course: String) = Lesson(day, 1, "08:00", "09:00", 1, 2, 2, course, "老师", "A1")
        val a = lesson("2026-12-07", "高数")
        val b = lesson("2026-12-14", "英语")
        val original = TimetableSync(term = Term("202601", "秋"), span = Span("2026-12-01", "2026-12-20"),
            weeks = listOf(Week(14, a.date, a.date, emptyList(), listOf(a)), Week(15, b.date, b.date, emptyList(), listOf(b))))
        val base = RecordSync.seed(TimetableRecords.values(original), 10)
        val queried = original.copy(span = Span("2026-12-07", "2026-12-10"), weeks = emptyList())
        val updated = TimetableRecords.refresh(base, queried, 20)
        val merged = RecordSync.merge(base, updated)
        val lessons = requireNotNull(TimetableRecords.timetable(merged)).weeks.flatMap { it.lessons }

        assertEquals(listOf(b), lessons)
        assertTrue(updated.values.any { it.changedAt == 20L && it.value == null })
        assertFalse(TimetableRecords.timetable(RecordSync.merge(base, updated))!!.weeks.first().lessons.isNotEmpty())
        assertNotNull(RecordSync.decode(RecordSync.encode(merged)))
    }

    @Test
    fun `修改已有同内容考试会清理双端重复别名`() {
        val local = RecordSync.seed(ExamRecords.values(listOf(exam)), 10)
        val duplicate = exam.copy(id = "m2")
        val merged = RecordSync.merge(local, RecordSync.seed(ExamRecords.values(listOf(duplicate)), 11))
        val visible = ExamRecords.exams(merged).single()
        val edited = ExamRecords.update(merged, listOf(visible.copy(place = "B101")), 20)

        assertEquals("B101", ExamRecords.exams(RecordSync.merge(edited, merged)).single().place)
        assertNull(edited.getValue("id:m1").value)
    }
}
