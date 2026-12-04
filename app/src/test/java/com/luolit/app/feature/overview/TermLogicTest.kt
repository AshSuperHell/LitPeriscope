package com.luolit.app.feature.overview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学期代码规范化的单元测试。
 *
 * 教务里有两种学期代码混用：
 *  - 日历/考试：纯数字 YYYYH，如 202601 = 2026-2027 学年第一学期
 *  - 成绩：YYYY-YYYY-H，如 2025-2026-2
 * 需要统一成可比较、可显示的规范形式，且不能漏掉任一来源的学期。
 */
class TermLogicTest {

    @Test
    fun `纯数字学期代码转可读标签`() {
        assertEquals("2026-2027-S1", termDisplay("202601"))
        assertEquals("2024-2025-S1", termDisplay("202401"))
        assertEquals("2025-2026-S2", termDisplay("202502"))
    }

    @Test
    fun `带连字符学期代码转可读标签`() {
        assertEquals("2025-2026-S2", termDisplay("2025-2026-2"))
        assertEquals("2024-2025-S1", termDisplay("2024-2025-1"))
    }

    @Test
    fun `两种写法归一到同一个键`() {
        assertEquals(termKey("202601"), termKey("2026-2027-1"))
        assertEquals(termKey("202502"), termKey("2025-2026-2"))
    }

    @Test
    fun `合并实际数据时两种写法去重且不漏`() {
        val exams = listOf("202401", "202501", "202502", "202601")
        val grades = listOf("2025-2026-2", "2025-2026-1", "2024-2025-2", "2024-2025-1")
        val merged = mergeTerms(exams, grades)
        // 归一后共 5 个不同学期：2026-2027-S1 / 2025-2026-S2,S1 / 2024-2025-S2,S1
        assertEquals(5, merged.size)
        // 倒序：最新在前
        assertEquals("2026-2027-S1", termDisplay(merged.first()))
        assertEquals("2024-2025-S1", termDisplay(merged.last()))
        // 成绩里独有的 2024-2025-S2 不能被漏掉
        assertTrue("成绩独有的学期必须保留", merged.contains("2024-2025-S2"))
    }

    @Test
    fun `排序按学年与学期数值而不是字符串`() {
        // 字符串排序会把 202601 排在 202502 前面是巧合，但 2025-2026-2 会插乱
        val terms = listOf("2024-2025-1", "202601", "202502", "202401", "2025-2026-1")
        val merged = mergeTerms(terms, emptyList())
        assertEquals(
            listOf("2026-2027-S1", "2025-2026-S2", "2025-2026-S1", "2024-2025-S1"),
            merged.map { termDisplay(it) },
        )
    }

    @Test
    fun `当前学期即使没有考试也不能漏`() {
        // 202601 是当前学期但还没发布考试，不在 exams 里
        val exams = listOf("202401", "202501", "202502")
        val grades = listOf("2025-2026-2", "2025-2026-1", "2024-2025-2", "2024-2025-1")
        val current = "202601"
        val merged = mergeTerms(exams + listOf(current), grades)
        assertEquals("2026-2027-S1", termDisplay(merged.first()))
        assertTrue(merged.contains(termKey(current)))
    }

    @Test
    fun `无法识别的代码原样保留不丢`() {
        assertEquals("未知", termDisplay("未知"))
        assertEquals("", termDisplay(""))
        assertEquals(listOf("未知"), mergeTerms(listOf("未知"), emptyList()))
    }

    @Test
    fun `顶部筛选条用极简学期标签`() {
        // 考试页顶部一行要放下 4~6 个学期，全称会把整行撑爆
        assertEquals("25–26 秋", termChipLabel("202501"))
        assertEquals("25–26 春", termChipLabel("202502"))
        assertEquals("25–26 春", termChipLabel("2025-2026-2"))
        assertEquals("26–27 秋", termChipLabel("202601"))
        // 无法识别的原样返回，不吞掉信息
        assertEquals("未知", termChipLabel("未知"))
    }
}
