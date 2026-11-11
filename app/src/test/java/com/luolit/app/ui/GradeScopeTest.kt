package com.luolit.app.ui

import com.luolit.app.data.GradeItem
import com.luolit.app.data.GradeTerm
import com.luolit.app.data.Stat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 成绩页「选了哪个学期」的逻辑测试。
 *
 * 页面现在只有一排胶囊：最左「全部」，其余是各学期，不再有「全部学期 / 单学期」的两段式模式。
 * 这几条规则容易写错又不容易一眼看出来，所以单独立测：
 *  - 空串必须等价于「全部」，不能变成「一个学期都没选中」；
 *  - 存下来的学期被新数据淘汰后不能显示空白页；
 *  - 统计口径要跟着显示范围走，别出现四宫格写累计、下面写单学期。
 */
class GradeScopeTest {

    private fun term(name: String, vararg courses: String): GradeTerm = GradeTerm(
        name = name,
        label = name,
        items = courses.map { GradeItem(course = it, credit = 2.0, score = 85.0, gp = 3.5) },
        stat = Stat(courses = courses.size, credit = 2.0 * courses.size, avg = 85.0, gpa = 3.5),
    )

    private val terms = listOf(
        term("2025-2026-2", "高等数学", "大学英语"),
        term("2025-2026-1", "线性代数"),
    )

    private val keys = listOf("2025-2026-S2", "2025-2026-S1")

    // --- 生效学期 ---------------------------------------------------------

    @Test
    fun `选中的学期存在时原样生效`() {
        assertEquals("2025-2026-S1", activeGradeTerm(keys, "2025-2026-S1"))
    }

    @Test
    fun `没选过时回到全部学期`() {
        assertEquals("", activeGradeTerm(keys, ""))
    }

    @Test
    fun `存下的学期已不存在时回到全部而不是最近学期`() {
        // 换账号、教务撤了学期：默认视图应是全貌，不该悄悄缩成某一个学期
        assertEquals("", activeGradeTerm(keys, "2020-2021-S1"))
    }

    @Test
    fun `学期列表为空时回到全部学期`() {
        assertEquals("", activeGradeTerm(emptyList(), "2025-2026-S1"))
    }

    // --- 过滤 -------------------------------------------------------------

    @Test
    fun `全部学期返回所有学期`() {
        val shown = visibleGradeTerms(terms, activeTerm = "", query = "")
        assertEquals(2, shown.size)
    }

    @Test
    fun `选中学期时只返回该学期`() {
        val shown = visibleGradeTerms(terms, activeTerm = "2025-2026-S1", query = "")
        assertEquals(1, shown.size)
        assertEquals("2025-2026-1", shown.first().name)
    }

    @Test
    fun `成绩接口的写法与归一后的键能对上`() {
        // 成绩接口给的是 2025-2026-2 这种写法，比较前必须归一化
        val shown = visibleGradeTerms(terms, activeTerm = "2025-2026-S2", query = "")
        assertEquals("2025-2026-2", shown.single().name)
    }

    @Test
    fun `选中学期里搜索只在该学期内生效`() {
        val shown = visibleGradeTerms(terms, activeTerm = "2025-2026-S2", query = "线性")
        assertTrue(shown.isEmpty())
    }

    @Test
    fun `搜索命中时只留命中的课程而不是整个学期`() {
        val shown = visibleGradeTerms(terms, activeTerm = "", query = "英语")
        assertEquals(1, shown.size)
        assertEquals(1, shown.first().items.size)
        assertEquals("大学英语", shown.first().items.first().course)
    }

    @Test
    fun `一门都没命中的学期整块不显示`() {
        val shown = visibleGradeTerms(terms, activeTerm = "", query = "不存在的课")
        assertTrue(shown.isEmpty())
    }

    // --- 统计口径 ---------------------------------------------------------

    private val overall = Stat(courses = 99, credit = 108.5, avg = 79.24, gpa = 2.76)

    @Test
    fun `全部学期用累计口径`() {
        assertEquals(overall, gradeStatFor(terms, activeTerm = "", overall))
    }

    @Test
    fun `选了学期就用该学期口径`() {
        // 曾经这里仍显示累计的 108.5 学分 / 53 门，和下面「13 门 · 28 学分」自相矛盾
        val stat = gradeStatFor(terms, activeTerm = "2025-2026-S1", overall)
        assertEquals(1, stat?.courses)
        assertEquals("2025-2026-1", terms.first { it.stat == stat }.name)
    }

    @Test
    fun `学期不存在时统计为空而不是退回累计`() {
        assertEquals(null, gradeStatFor(terms, activeTerm = "2020-2021-S1", overall))
    }

    @Test
    fun `学分标签跟着显示范围走`() {
        assertEquals("总学分", creditLabelFor(""))
        assertEquals("学分", creditLabelFor("2025-2026-S1"))
    }
}
