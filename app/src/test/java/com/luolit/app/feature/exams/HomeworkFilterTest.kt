package com.luolit.app.feature.exams

import com.luolit.app.core.data.chaoxing.ChaoxingHomework
import com.luolit.app.core.data.chaoxing.ChaoxingStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeworkFilterTest {

    @Test
    fun `归一化课程名去掉书名号年份前缀和括号`() {
        assertEquals("概率论与数理统计", normalizeCourseName("《26概率论与数理统计》"))
        assertEquals("web程序设计", normalizeCourseName("《2026秋Web程序设计（Java）》"))
        assertEquals("创新创业实践", normalizeCourseName("24级创新创业实践"))
    }

    @Test
    fun `按当前学期课表过滤超星作业且无课表时不过滤`() {
        val items = listOf(
            ChaoxingHomework("1", "期末练习一", "《26概率论与数理统计》", ChaoxingStatus.Pending, "剩余2天"),
            ChaoxingHomework("2", "第9章 数据库编程", "《Web程序设计》", ChaoxingStatus.Pending, "剩余5小时"),
            ChaoxingHomework("3", "软考报名", "《创新创业实践》", ChaoxingStatus.Pending, "剩余1天"),
        )
        val termCourses = listOf("概率论与数理统计", "Web程序设计（A班）")
        val filtered = filterCurrentTermHomeworks(items, termCourses)
        assertEquals(listOf("1", "2"), filtered.map { it.id })

        // 课表快照为空时退回全部
        assertEquals(items, filterCurrentTermHomeworks(items, emptyList()))
    }

    @Test
    fun `待完成保留未提交且未明确截止的作业并按截止最早排最上面`() {
        val items = listOf(
            ChaoxingHomework("no-dl", "未设截止时间", "《Web程序设计》", ChaoxingStatus.Pending, ""),
            ChaoxingHomework("expired", "已截止作业", "《Web程序设计》", ChaoxingStatus.Pending, "已截止"),
            ChaoxingHomework("3d", "实验五", "《Web程序设计》", ChaoxingStatus.Pending, "剩余3天"),
            ChaoxingHomework("6h", "期末练习二", "《26概率论与数理统计》", ChaoxingStatus.Pending, "剩余6小时"),
            ChaoxingHomework("1d", "实验四", "《Web程序设计》", ChaoxingStatus.Pending, "剩余1天2小时"),
            ChaoxingHomework("old", "旧学期作业", "《创新创业实践》", ChaoxingStatus.Pending, "剩余1小时"),
            ChaoxingHomework("done", "已完成作业", "《Web程序设计》", ChaoxingStatus.Finished, ""),
        )
        val termCourses = listOf("概率论与数理统计", "Web程序设计")
        val pending = visibleHomeworksOf(items, termCourses, HomeworkFilter.Pending)
        assertEquals(listOf("6h", "1d", "3d", "no-dl"), pending.map { it.id })
    }

    @Test
    fun `已完成合并待批阅且待批阅排在前面`() {
        val items = listOf(
            ChaoxingHomework("fin", "已完成题", "《Web程序设计》", ChaoxingStatus.Finished, ""),
            ChaoxingHomework("rev", "待批阅题", "《Web程序设计》", ChaoxingStatus.Reviewing, ""),
            ChaoxingHomework("pend", "未提交题", "《Web程序设计》", ChaoxingStatus.Pending, "剩余2小时"),
            ChaoxingHomework("old-fin", "旧学期已完成", "《旧课程》", ChaoxingStatus.Finished, ""),
        )
        val termCourses = listOf("Web程序设计")
        val finished = visibleHomeworksOf(items, termCourses, HomeworkFilter.Finished)
        assertEquals(listOf("rev", "fin"), finished.map { it.id })
    }
}
