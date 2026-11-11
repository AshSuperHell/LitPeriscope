package com.luolit.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 绩点口径回归测试。
 *
 * 夹具是 2024-2025 至 2025-2026 四个学期的真实成绩（学号已无关，仅为课程/学分/绩点），
 * 期望值是教务系统显示的「平均学分绩点」：2.66 / 2.61 / 2.91 / 2.86，总计 2.76。
 * 之前直接全量加权会算成 2.71 / 2.77 / 3.14 / 3.08，对不上就是这么来的。
 */
class GpaTest {

    @Test
    fun `通识选修课按前缀识别`() {
        assertTrue(Gpa.isGeneralElective("m《论语》精读"))
        assertTrue(Gpa.isGeneralElective("m明清小说名著解读之《聊斋志异》"))
        assertTrue(Gpa.isGeneralElective("x摄影基础与鉴赏（线下）"))
        assertTrue(Gpa.isGeneralElective("x实验室安全教育"))
        // 不能误伤普通课程
        assertFalse(Gpa.isGeneralElective("Math"))
        assertFalse(Gpa.isGeneralElective("大学英语(1)"))
        assertFalse(Gpa.isGeneralElective("m"))
        assertFalse(Gpa.isGeneralElective(""))
    }

    @Test
    fun `零学分课程不参与绩点`() {
        val item = GradeItem("入学教育", 0.0, 82.0, "", 3.2)
        assertFalse(Gpa.counted(item))
    }

    @Test
    fun `逐学期与教务一致`() {
        assertEquals(2.66, round(Gpa.of(t241)), 1e-9)
        assertEquals(2.61, round(Gpa.of(t242)), 1e-9)
        assertEquals(2.91, round(Gpa.of(t251)), 1e-9)
        assertEquals(2.86, round(Gpa.of(t252)), 1e-9)
    }

    @Test
    fun `总绩点按同一口径合并`() {
        val all = t241 + t242 + t251 + t252
        assertEquals(2.76, round(Gpa.of(all)), 1e-9)
    }

    @Test
    fun `没有可计入课程时返回空`() {
        assertNull(Gpa.of(emptyList()))
        assertNull(Gpa.of(listOf(GradeItem("m《论语》精读", 2.0, 99.0, "", 4.9))))
    }

    private fun round(v: Double?): Double = Math.round((v ?: 0.0) * 100.0) / 100.0

    private val t241 = listOf(
        GradeItem("x实验室安全教育", 1.0, 90.0, "", 4.0),
        GradeItem("专业导论", 1.5, 82.0, "", 3.2),
        GradeItem("专业认识实习", 1.0, 95.0, "", 4.5),
        GradeItem("中华民族共同体概论", 2.0, 83.0, "", 3.3),
        GradeItem("体育(1)", 1.0, 87.0, "", 3.7),
        GradeItem("入学教育", 0.0, 82.0, "", 3.2),
        GradeItem("军事技能训练", 2.0, 85.0, "", 3.5),
        GradeItem("军事理论", 2.0, 71.0, "", 2.1),
        GradeItem("大学生创新创业基础", 1.0, 89.0, "", 3.9),
        GradeItem("大学生劳动教育", 1.0, 83.0, "", 3.3),
        GradeItem("大学生心理健康教育", 2.0, 75.0, "", 2.5),
        GradeItem("大学英语(1)", 2.0, 63.0, "", 1.3),
        GradeItem("思想道德与法治", 3.0, 85.0, "", 3.5),
        GradeItem("离散数学", 3.5, 78.0, "", 2.8),
        GradeItem("高等数学I(1)", 4.5, 60.0, "", 1.0),
    )

    private val t242 = listOf(
        GradeItem("m明清小说名著解读之《聊斋志异》", 1.0, 88.0, "", 3.8),
        GradeItem("x摄影基础与鉴赏（线下）", 2.0, 92.0, "", 4.2),
        GradeItem("体育(2)", 1.0, 90.0, "", 4.0),
        GradeItem("大学物理II(1)", 2.0, 60.0, "", 1.0),
        GradeItem("大学物理实验(1）", 1.5, 88.0, "", 3.8),
        GradeItem("大学英语(2)", 2.0, 67.0, "", 1.7),
        GradeItem("数字逻辑", 2.0, 76.0, "", 2.6),
        GradeItem("职业生涯规划与就业指导", 1.0, 81.0, "", 3.1),
        GradeItem("马克思主义基本原理", 3.0, 78.0, "", 2.8),
        GradeItem("高等数学I(2)", 5.5, 63.0, "", 1.3),
        GradeItem("高级语言程序设计", 3.5, 88.0, "", 3.8),
        GradeItem("高级语言程序设计课程设计", 2.0, 95.0, "", 4.5),
    )

    private val t251 = listOf(
        GradeItem("Linux操作系统", 2.0, 80.0, "", 3.0),
        GradeItem("m《大学》精读", 1.0, 99.0, "", 4.9),
        GradeItem("m追寻幸福：中国伦理史视角", 2.0, 99.0, "", 4.9),
        GradeItem("中国近现代史纲要", 2.0, 81.0, "", 3.1),
        GradeItem("体育(3)", 1.0, 81.0, "", 3.1),
        GradeItem("大学物理II(2)", 2.0, 60.0, "", 1.0),
        GradeItem("大学物理实验(2)", 1.5, 85.0, "", 3.5),
        GradeItem("大学英语(3)", 2.0, 70.0, "", 2.0),
        GradeItem("思想政治理论课社会实践（1）", 1.0, 85.0, "", 3.5),
        GradeItem("数据结构", 4.0, 88.0, "", 3.8),
        GradeItem("数据结构课程设计", 2.0, 85.0, "", 3.5),
        GradeItem("线性代数I", 2.5, 74.0, "", 2.4),
        GradeItem("计算机组成原理", 3.5, 79.0, "", 2.9),
    )

    private val t252 = listOf(
        GradeItem("Java程序设计", 3.0, 76.0, "", 2.6),
        GradeItem("Java程序设计课程设计", 2.0, 75.0, "", 2.5),
        GradeItem("m《论语》精读", 2.0, 99.0, "", 4.9),
        GradeItem("m走近中华优秀传统文化", 1.0, 99.0, "", 4.9),
        GradeItem("体育(4)", 1.0, 89.0, "", 3.9),
        GradeItem("大学英语(4)", 2.0, 83.0, "", 3.3),
        GradeItem("思想政治理论课社会实践（2）", 1.0, 85.0, "", 3.5),
        GradeItem("操作系统", 3.5, 82.0, "", 3.2),
        GradeItem("数据库原理与应用", 3.5, 80.0, "", 3.0),
        GradeItem("数据库原理与应用课程设计", 2.0, 81.0, "", 3.1),
        GradeItem("概率论与数理统计I", 3.0, 67.0, "", 1.7),
        GradeItem("毛泽东思想和中国特色社会主义理论体系概论", 2.0, 83.0, "", 3.3),
        GradeItem("软件工程", 2.0, 76.0, "", 2.6),
    )
}
