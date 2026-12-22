package com.luolit.app.feature.overview

import com.luolit.app.core.data.chaoxing.ChaoxingHomework
import com.luolit.app.core.data.chaoxing.ChaoxingStatus
import com.luolit.app.core.model.Lesson
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.TimetableData
import com.luolit.app.core.model.Week
import com.luolit.app.core.model.WeekDay
import com.luolit.app.model.BathUiState
import com.luolit.app.model.CardUiState
import com.luolit.app.model.CheckinUiState
import com.luolit.app.model.NameMode
import com.luolit.app.model.PowerUiState
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class OverviewHomeworkTest {

    private val today = LocalDate.of(2026, 12, 20)
    private val snapshot = Snapshot(
        data = TimetableData(
            currentWeek = 16,
            today = today.toString(),
            weeks = listOf(
                Week(
                    no = 16,
                    monday = "2026-12-14",
                    sunday = "2026-12-20",
                    days = listOf(WeekDay(today.toString(), 7)),
                    lessons = listOf(
                        Lesson(today.toString(), 7, "08:00", "09:40", 1, 2, 2, "概率论与数理统计", "张老师", "A101", 16),
                        Lesson(today.toString(), 7, "10:00", "11:40", 3, 4, 2, "Web程序设计", "李老师", "B202", 16),
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `概览作业卡保留未设期限的未提交作业且排除明确已截止并按最早截止置顶`() {
        val state = overviewUiStateOf(
            snapshot = snapshot,
            layout = OverviewLayout.Default,
            nameMode = NameMode.Real,
            nickname = "",
            card = CardUiState(),
            power = PowerUiState(),
            bath = BathUiState(),
            checkin = CheckinUiState(),
            manualExams = emptyList(),
            homeworks = listOf(
                ChaoxingHomework("no-dl", "未设截止作业", "《Web程序设计》", ChaoxingStatus.Pending, ""),
                ChaoxingHomework("exp", "已截止作业", "《Web程序设计》", ChaoxingStatus.Pending, "已截止"),
                ChaoxingHomework("old", "旧学期作业", "《创新创业实践》", ChaoxingStatus.Pending, "剩余1小时"),
                ChaoxingHomework("3d", "实验五", "《Web程序设计》", ChaoxingStatus.Pending, "剩余3天"),
                ChaoxingHomework("6h", "期末练习", "《26概率论与数理统计》", ChaoxingStatus.Pending, "剩余6小时"),
                ChaoxingHomework("1d", "实验四", "《Web程序设计》", ChaoxingStatus.Pending, "剩余1天"),
                ChaoxingHomework("2d", "实验三", "《Web程序设计》", ChaoxingStatus.Pending, "剩余2天"),
                ChaoxingHomework("done", "已完成题", "《Web程序设计》", ChaoxingStatus.Finished, ""),
            ),
            today = today,
            nowMinute = 12 * 60,
            nowMillis = 0L,
        )

        val card = state.cards.filterIsInstance<OverviewCardUi.Homework>().firstOrNull()
        assertNotNull(card)
        card!!
        assertEquals(5, card.totalCount)
        assertEquals(1, card.urgentCount)
        assertEquals("期末练习", card.next.name)
        assertEquals("6", card.next.big)
        assertEquals("小时", card.next.unit)
        assertEquals(listOf("实验四", "实验三"), card.rest.map { it.name })
    }

    @Test
    fun `没有未提交待完成作业时不渲染概览作业卡`() {
        val state = overviewUiStateOf(
            snapshot = snapshot,
            layout = OverviewLayout.Default,
            nameMode = NameMode.Real,
            nickname = "",
            card = CardUiState(),
            power = PowerUiState(),
            bath = BathUiState(),
            checkin = CheckinUiState(),
            manualExams = emptyList(),
            homeworks = listOf(
                ChaoxingHomework("exp", "已截止", "《Web程序设计》", ChaoxingStatus.Pending, "已截止"),
                ChaoxingHomework("done", "已完成", "《Web程序设计》", ChaoxingStatus.Finished, ""),
            ),
            today = today,
            nowMinute = 12 * 60,
            nowMillis = 0L,
        )

        val card = state.cards.filterIsInstance<OverviewCardUi.Homework>().firstOrNull()
        assertNull(card)
    }
}
