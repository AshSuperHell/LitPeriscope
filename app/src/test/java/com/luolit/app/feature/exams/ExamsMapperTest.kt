package com.luolit.app.feature.exams

import com.luolit.app.core.model.Exam
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 考试页的取数与分组规则。
 *
 * 这页最容易出错的地方不是画，而是「哪条考试该出现在哪儿」：同一场考试手动记了一条、
 * 教务又发布了一条，只能留一条；学期代码两种写法并存，不能分成两组；
 * 倒计时算错一天比不显示更糟。
 */
class ExamsMapperTest {

    private val today = LocalDate.of(2026, 12, 4)

    private fun fetched(
        date: String,
        course: String,
        start: String = "09:00",
        end: String = "11:00",
        term: String = "202601",
    ) = Exam(
        date = date,
        startTime = start,
        endTime = end,
        course = course,
        place = "XA107",
        seat = "座位 12",
        term = term,
    )

    private fun manual(
        id: String,
        date: String,
        course: String,
        start: String = "09:00",
        end: String = "11:00",
        term: String = "202601",
        note: String = "",
    ) = Exam(
        date = date,
        startTime = start,
        endTime = end,
        course = course,
        place = "待定",
        id = id,
        manual = true,
        term = term,
        note = note,
    )

    private fun stateOf(
        fetched: List<Exam> = emptyList(),
        manual: List<Exam> = emptyList(),
        term: String = "",
    ) = examsUiStateOf(
        fetched = fetched,
        manual = manual,
        selectedTerm = term,
        today = today,
    )

    @Test
    fun `教务与手动同一场考试只留教务那条`() {
        val state = stateOf(
            fetched = listOf(fetched("2027-01-05", "高等数学")),
            manual = listOf(manual("m1", "2027-01-05", "高等数学")),
        )
        assertEquals(1, state.total)
        val item = state.groups.single().exams.single()
        assertFalse("同一场以教务为准", item.manual)
    }

    @Test
    fun `同一门课的两场手动考试互不吞掉`() {
        val state = stateOf(
            manual = listOf(
                manual("m1", "2027-01-05", "编译原理", note = "期末"),
                manual("m2", "2027-01-05", "编译原理", start = "14:00", end = "16:00", note = "补考"),
            ),
        )
        assertEquals("同一天不同时间算两场", 2, state.total)
    }

    @Test
    fun `学期代码两种写法归一到同一组`() {
        val state = stateOf(
            fetched = listOf(fetched("2027-01-05", "高等数学", term = "202601")),
            manual = listOf(manual("m1", "2027-01-08", "编译原理", term = "2026-2027-S1")),
        )
        assertEquals("不该分成两组", 1, state.groups.size)
        assertEquals("2026-2027-S1", state.groups.single().key)
        assertEquals(2, state.groups.single().exams.size)
    }

    @Test
    fun `按学期筛选只留下该学期`() {
        val state = stateOf(
            fetched = listOf(
                fetched("2027-01-05", "高等数学", term = "202601"),
                fetched("2026-06-20", "大学物理", term = "202502"),
            ),
            term = "2025-2026-S2",
        )
        assertEquals(1, state.groups.size)
        assertEquals("大学物理", state.groups.single().exams.single().course)
        assertEquals("筛选不影响总数", 2, state.total)
    }

    @Test
    fun `筛了一个不存在的学期回到全部`() {
        val state = stateOf(
            fetched = listOf(fetched("2027-01-05", "高等数学")),
            term = "1999-2000-S1",
        )
        assertEquals("", state.selectedTerm)
        assertEquals(1, state.total)
    }

    @Test
    fun `没填学期的手动考试垫底成一组`() {
        val state = stateOf(
            fetched = listOf(fetched("2027-01-05", "高等数学")),
            manual = listOf(manual("m1", "2027-01-08", "编译原理", term = "")),
        )
        assertEquals(2, state.groups.size)
        assertEquals("未填学期", state.groups.last().title)
    }

    @Test
    fun `倒计时文案按自然日算`() {
        val state = stateOf(
            fetched = listOf(
                fetched("2026-12-04", "今天考"),
                fetched("2026-12-05", "明天考"),
                fetched("2026-12-14", "十天后考"),
                fetched("2026-12-01", "已经考完"),
            ),
        )
        val byCourse = state.groups.single().exams.associate { it.course to it.relative }
        assertEquals("今天", byCourse["今天考"])
        assertEquals("明天", byCourse["明天考"])
        assertEquals("10 天后", byCourse["十天后考"])
        assertEquals("已结束", byCourse["已经考完"])
        assertTrue(state.groups.single().exams.first { it.course == "已经考完" }.isPast)
    }

    @Test
    fun `日期是脏数据时整页不崩`() {
        val state = stateOf(
            fetched = listOf(fetched("", "没有日期"), fetched("2027-01-05", "正常")),
        )
        val broken = state.groups.single().exams.first { it.course == "没有日期" }
        assertEquals("日期未定", broken.dateLabel)
        assertEquals("", broken.relative)
        assertFalse(broken.isPast)
    }

    @Test
    fun `手动记录带着可编辑的原始值`() {
        val state = stateOf(manual = listOf(manual("m1", "2027-01-05", "编译原理", note = "期末")))
        val item = state.groups.single().exams.single()
        val draft = ExamDraft.of(item)
        assertEquals("m1", draft.id)
        assertEquals("2027-01-05", draft.date)
        assertEquals("09:00", draft.startTime)
        assertEquals("期末", draft.note)
        assertFalse(draft.isNew)
        assertNull("回填的草稿应该能直接存", draft.validate())
    }

    @Test
    fun `草稿校验给出能照着改的原因`() {
        assertEquals("课程名不能为空", ExamDraft(date = "2027-01-05").validate())
        assertEquals(
            "结束时间要晚于开始时间",
            ExamDraft(
                course = "编译原理",
                date = "2027-01-05",
                startTime = "11:00",
                endTime = "09:00",
            ).validate(),
        )
        assertEquals(
            "开始时间格式应为 09:00",
            ExamDraft(course = "编译原理", date = "2027-01-05", startTime = "九点").validate(),
        )
    }

    @Test
    fun `新增草稿存下来就是一条手动考试`() {
        val exam = ExamDraft(
            course = "编译原理",
            date = "2027-01-05",
            startTime = "900",
            endTime = "1100",
            place = "",
            seat = "12",
            term = "202601",
            note = "期末",
        ).toExam()
        assertTrue(exam.manual)
        assertTrue("没传 id 就要自己生成", exam.id.isNotBlank())
        assertEquals("09:00", exam.startTime)
        assertEquals("11:00", exam.endTime)
        assertEquals("待定", exam.place)
        assertEquals("座位 12", exam.seat)
        assertEquals("2026-2027-S1", exam.term)
    }

    @Test
    fun `学期胶囊用短标题`() {
        val state = stateOf(fetched = listOf(fetched("2027-01-05", "高等数学", term = "202601")))
        assertEquals("2026-2027 秋", state.termOptions.single().title)
        assertEquals("2026-2027 学年第一学期", state.groups.single().title)
    }

    @Test
    fun `没有任何考试时分组为空`() {
        val state = stateOf()
        assertTrue(state.groups.isEmpty())
        assertTrue(state.termOptions.isEmpty())
        assertEquals(0, state.total)
    }

    @Test
    fun `新增考试默认落在当前学期`() {
        assertEquals("2026-2027-S1", stateOf().currentTerm)
    }
}
