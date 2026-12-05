package com.luolit.app.feature.grades

import com.luolit.app.core.data.GradesRepositoryState
import com.luolit.app.core.model.GradeItem
import com.luolit.app.core.model.GradeStat
import com.luolit.app.core.model.GradeTerm
import com.luolit.app.core.model.Grades
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GradesMapperTest {

    private val terms = listOf(
        GradeTerm(
            name = "2025-2026-2",
            label = "2025-2026 学年第二学期",
            items = listOf(
                GradeItem("大学英语", 2.0, score = 88.0, gp = 3.5),
                GradeItem("体育", 1.0, scoreText = "优", gp = 4.0),
            ),
            stat = GradeStat(courses = 2, credit = 3.0, avg = 88.0, gpa = 3.67),
        ),
        GradeTerm(
            name = "2025-2026-1",
            label = "2025-2026 学年第一学期",
            items = listOf(GradeItem("高等数学", 4.0, score = 92.0, gp = 4.2)),
            stat = GradeStat(courses = 1, credit = 4.0, avg = 92.0, gpa = 4.2),
        ),
    )
    private val grades = Grades(terms, GradeStat(courses = 3, credit = 7.0, avg = 90.0, gpa = 3.9))

    @Test
    fun `无成绩且未登录时要求登录`() {
        val state = GradesRepositoryState(requiresLogin = true).toGradesUiState("", "")
        assertTrue(state.requiresLogin)
        assertFalse(state.readOnly)
        assertNull(state.stats)
    }

    @Test
    fun `失效学期回退全部并使用累计统计`() {
        val state = GradesRepositoryState(grades = grades).toGradesUiState("", "2020-2021-S1")
        assertEquals("", state.selectedTerm)
        assertEquals(3, state.stats?.courses)
        assertEquals(2, state.terms.size)
    }

    @Test
    fun `学期选项归一化且单学期统计跟随选择`() {
        val state = GradesRepositoryState(grades = grades).toGradesUiState("", "2025-2026-S2")
        assertEquals(listOf("2025-2026-S2", "2025-2026-S1"), state.termOptions.map { it.key })
        // 胶囊与考试页同一份极简标签，分组标题才用全称
        assertEquals(listOf("25–26 春", "25–26 秋"), state.termOptions.map { it.title })
        assertEquals("2025-2026 学年第二学期", state.terms.single().title)
        assertEquals(2, state.stats?.courses)
        assertEquals("3.67", state.stats?.gpa)
        assertEquals(1, state.terms.size)
    }

    @Test
    fun `搜索只保留命中课程并支持大小写不敏感`() {
        val state = GradesRepositoryState(grades = grades).toGradesUiState("英语", "")
        assertEquals(1, state.terms.size)
        assertEquals("大学英语", state.terms.single().courses.single().course)
    }

    @Test
    fun `等级制与缺失数值正确显示`() {
        val state = GradesRepositoryState(grades = grades).toGradesUiState("", "2025-2026-S2")
        val courses = state.terms.single().courses
        assertEquals("优", courses[1].score)
        val missing = GradesRepositoryState(
            grades = Grades(
                terms = listOf(
                    GradeTerm(
                        name = "2025-2026-2",
                        label = "第二学期",
                        items = listOf(GradeItem("未知", 1.0, score = Double.NaN, gp = Double.POSITIVE_INFINITY)),
                        stat = GradeStat(),
                    ),
                ),
            ),
        ).toGradesUiState("", "").terms.single().courses.single()
        assertEquals("—", missing.score)
        assertEquals("—", missing.gradePoint)
    }

    @Test
    fun `缓存只读与错误状态进入UI状态`() {
        val state = GradesRepositoryState(
            grades = grades,
            readOnly = true,
            isRefreshing = true,
            error = "网络请求失败",
        ).toGradesUiState("", "")
        assertTrue(state.readOnly)
        assertTrue(state.isRefreshing)
        assertEquals("网络请求失败", state.error)
    }
}
