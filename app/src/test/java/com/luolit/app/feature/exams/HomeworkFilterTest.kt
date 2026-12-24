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
    fun `待完成包含未设期限并排除已截止和旧学期，按截止最早排序`() {
        val items = listOf(
            ChaoxingHomework("no-dl", "无截止作业", "《Web程序设计》", ChaoxingStatus.Pending, ""),
            ChaoxingHomework("no-dl-text", "未设截止时间作业", "《Web程序设计》", ChaoxingStatus.Pending, "未设截止时间"),
            ChaoxingHomework("expired", "已截止作业", "《Web程序设计》", ChaoxingStatus.Pending, "已截止"),
            ChaoxingHomework("expired2", "已过期作业", "《Web程序设计》", ChaoxingStatus.Pending, "已过期"),
            ChaoxingHomework("3d", "实验五", "《Web程序设计》", ChaoxingStatus.Pending, "剩余3天"),
            ChaoxingHomework("6h", "期末练习二", "《26概率论与数理统计》", ChaoxingStatus.Pending, "剩余6小时"),
            ChaoxingHomework("1d", "实验四", "《Web程序设计》", ChaoxingStatus.Pending, "剩余1天2小时"),
            ChaoxingHomework("old", "旧学期作业", "《创新创业实践》", ChaoxingStatus.Pending, "剩余1小时"),
            ChaoxingHomework("done", "已完成作业", "《Web程序设计》", ChaoxingStatus.Finished, ""),
        )
        val termCourses = listOf("概率论与数理统计", "Web程序设计")
        val pending = visibleHomeworksOf(items, termCourses, HomeworkFilter.Pending)
        assertEquals(listOf("6h", "1d", "3d"), pending.take(3).map { it.id })
        assertEquals(setOf("no-dl", "no-dl-text"), pending.drop(3).map { it.id }.toSet())
        assertEquals(5, pending.size)
        assertEquals("未设期限", pending.first { it.id == "no-dl" }.pillText)
    }

    @Test
    fun `已完成按学科分组且组内待批阅优先`() {
        val items = listOf(
            ChaoxingHomework("w1", "实验一", "《Web程序设计》", ChaoxingStatus.Reviewing, ""),
            ChaoxingHomework("w2", "实验二", "《Web程序设计》", ChaoxingStatus.Finished, ""),
            ChaoxingHomework("o1", "作业一", "《操作系统》", ChaoxingStatus.Finished, ""),
            ChaoxingHomework("o2", "作业二", "《操作系统》", ChaoxingStatus.Finished, ""),
            ChaoxingHomework("old", "旧学期作业", "《旧课程》", ChaoxingStatus.Finished, ""),
        )
        val groups = finishedHomeworkGroupsOf(items, listOf("Web程序设计", "操作系统"))
        assertEquals(listOf("《Web程序设计》", "《操作系统》"), groups.map { it.course })
        assertEquals(listOf("w1", "w2"), groups[0].items.map { it.id })
        assertEquals(listOf("o1", "o2"), groups[1].items.map { it.id })

        val blank = finishedHomeworkGroupsOf(
            listOf(ChaoxingHomework("x", "无课程作业", "", ChaoxingStatus.Finished, "")),
            emptyList(),
        )
        assertEquals(listOf("未标注课程"), blank.map { it.course })
        assertEquals(listOf("x"), blank[0].items.map { it.id })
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

    @Test
    fun `已完成包含待互评与已互评且按待处理优先排序`() {
        val items = listOf(
            ChaoxingHomework("c", "C 已完成", "《软件项目管理及案例分析》", ChaoxingStatus.Finished, ""),
            ChaoxingHomework("d", "D 已互评", "《软件项目管理及案例分析》", ChaoxingStatus.PeerReviewed, ""),
            ChaoxingHomework("b", "B 待互评", "《软件项目管理及案例分析》", ChaoxingStatus.PeerPending, ""),
            ChaoxingHomework("a", "A 待批阅", "《软件项目管理及案例分析》", ChaoxingStatus.Reviewing, ""),
        )
        val finished = visibleHomeworksOf(
            items,
            listOf("软件项目管理及案例分析"),
            HomeworkFilter.Finished,
        )
        assertEquals(listOf("a", "b", "c", "d"), finished.map { it.id })
    }

    @Test
    fun `超星完整课程名可与教务简称匹配`() {
        val items = listOf(
            ChaoxingHomework("hadoop", "第一章作业", "《Hadoop大数据技术》", ChaoxingStatus.Finished, ""),
            ChaoxingHomework("other", "旧课作业", "《创新创业实践》", ChaoxingStatus.Finished, ""),
        )
        val filtered = filterCurrentTermHomeworks(items, listOf("大数据技术"))
        assertEquals(listOf("hadoop"), filtered.map { it.id })
    }

    @Test
    fun `已忽略作业从待完成移出并在已忽略中按截止排序`() {
        val items = listOf(
            ChaoxingHomework("6h", "六小时后截止", "《Web程序设计》", ChaoxingStatus.Pending, "剩余6小时"),
            ChaoxingHomework("3d", "三天后截止", "《Web程序设计》", ChaoxingStatus.Pending, "剩余3天"),
            ChaoxingHomework("no-dl", "未设期限", "《Web程序设计》", ChaoxingStatus.Pending, ""),
            ChaoxingHomework("done", "待批阅", "《Web程序设计》", ChaoxingStatus.Reviewing, ""),
        )
        val termCourses = listOf("Web程序设计")
        val ignored = setOf("3d", "no-dl")

        val pending = visibleHomeworksOf(items, termCourses, HomeworkFilter.Pending, ignored)
        assertEquals(listOf("6h"), pending.map { it.id })

        val ignoredList = visibleHomeworksOf(items, termCourses, HomeworkFilter.Ignored, ignored)
        assertEquals(listOf("3d", "no-dl"), ignoredList.map { it.id })

        val finished = visibleHomeworksOf(items, termCourses, HomeworkFilter.Finished, ignored)
        assertEquals(listOf("done"), finished.map { it.id })

        val state = HomeworkUiState(items = items, ignoredIds = ignored)
        assertEquals(1, state.activePendingCount)
        assertEquals(1, state.urgentCount)
    }
}
