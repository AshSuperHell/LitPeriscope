package com.luolit.app.ui.web

import com.luolit.app.data.Exam
import com.luolit.app.data.Lesson
import com.luolit.app.data.Snapshot
import com.luolit.app.data.Term
import com.luolit.app.data.TimetableData
import com.luolit.app.data.User
import com.luolit.app.data.Week
import com.luolit.app.data.WeekDay
import com.luolit.app.ui.Phase
import com.luolit.app.ui.UiState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * [WebState.snapshot] 契约测试：
 *  - 课表页翻周不污染概览今日课程与 week.todayNo；
 *  - 当天已结束的考试不计入 stats.examCount；
 *  - 冷启动无快照状态正确下发 phase 与 hasSnapshot。
 */
class WebStateTest {

    private fun sampleSnapshot(): Snapshot {
        val lessonToday = Lesson(
            date = "2026-11-26",
            weekday = 4,
            startTime = "08:00",
            endTime = "09:40",
            startSection = 1,
            endSection = 2,
            periods = 2,
            course = "高等数学",
            teacher = "王老师",
            place = "教三 302",
        )
        val lessonWeek1 = Lesson(
            date = "2026-09-03",
            weekday = 4,
            startTime = "10:00",
            endTime = "11:40",
            startSection = 3,
            endSection = 4,
            periods = 2,
            course = "线性代数",
            teacher = "李老师",
            place = "教二 101",
        )
        val week1 = Week(
            no = 1,
            monday = "2026-08-31",
            sunday = "2026-09-06",
            days = listOf(WeekDay("2026-09-03", 4)),
            lessons = listOf(lessonWeek1),
        )
        val week12 = Week(
            no = 12,
            monday = "2026-11-23",
            sunday = "2026-11-29",
            days = listOf(WeekDay("2026-11-26", 4)),
            lessons = listOf(lessonToday),
        )
        val exams = listOf(
            Exam(
                date = "2026-11-26",
                startTime = "08:00",
                endTime = "10:00",
                course = "已考完课程",
                place = "教一 101",
            ),
            Exam(
                date = "2026-11-26",
                startTime = "14:30",
                endTime = "16:30",
                course = "下午场考试",
                place = "教一 102",
            ),
            Exam(
                date = "2026-11-28",
                startTime = "09:00",
                endTime = "11:00",
                course = "后天考试",
                place = "教一 103",
            ),
        )
        return Snapshot(
            data = TimetableData(
                term = Term("2026-2027-1", "2026-2027 秋"),
                currentWeek = 12,
                weeks = listOf(week1, week12),
                exams = exams,
            ),
            user = User("李知行", "2023041318"),
        )
    }

    @Test
    fun `翻周查看第 1 周时 概览今日课程与 todayNo 仍锚定本周`() {
        val state = UiState(
            phase = Phase.Ready,
            snapshot = sampleSnapshot(),
            weekIndex = 0, // 用户正在课表页看第 1 周
        )
        val root = Json.parseToJsonElement(
            WebState.snapshot(
                state = state,
                version = "2.0.0",
                loggedIn = true,
                today = LocalDate.of(2026, 11, 26),
                nowMinute = 11 * 60, // 11:00
            ),
        ).jsonObject

        val week = root["week"]!!.jsonObject
        assertEquals(1, week["no"]!!.jsonPrimitive.int)
        assertEquals(12, week["todayNo"]!!.jsonPrimitive.int)

        val todayLessons = root["todayLessons"]!!.jsonArray
        assertEquals(1, todayLessons.size)
        assertEquals("高等数学", todayLessons[0].jsonObject["course"]!!.jsonPrimitive.content)

        // 上午 08:00-10:00 的考试已结束，11:00 时只剩下午场和后天共 2 场
        assertEquals(2, root["stats"]!!.jsonObject["examCount"]!!.jsonPrimitive.int)
        assertTrue(root["hasSnapshot"]!!.jsonPrimitive.boolean)
        assertEquals("Ready", root["phase"]!!.jsonPrimitive.content)
        assertEquals(5, root["ui"]!!.jsonObject["scheduleDays"]!!.jsonPrimitive.int)

        val sevenDayRoot = Json.parseToJsonElement(
            WebState.snapshot(
                state = state.copy(scheduleDays = 7),
                version = "2.0.0",
                loggedIn = true,
            ),
        ).jsonObject
        assertEquals(7, sevenDayRoot["ui"]!!.jsonObject["scheduleDays"]!!.jsonPrimitive.int)
    }

    @Test
    fun `无快照冷启动时输出 NeedLogin 与 hasSnapshot 为 false`() {
        val state = UiState(phase = Phase.NeedLogin, snapshot = null)
        val root = Json.parseToJsonElement(
            WebState.snapshot(state = state, version = "2.0.0", loggedIn = false),
        ).jsonObject

        assertEquals("NeedLogin", root["phase"]!!.jsonPrimitive.content)
        assertFalse(root["hasSnapshot"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun `澡堂预约状态正确序列化 defaultCode 与 selectedCode`() {
        val state = UiState(
            phase = Phase.Ready,
            bath = com.luolit.app.ui.BathUi(
                bound = true,
                loaded = true,
                defaultCode = "109",
                selectedCode = "105",
            ),
        )
        val root = Json.parseToJsonElement(
            WebState.snapshot(state = state, version = "2.0.0", loggedIn = true),
        ).jsonObject

        val bath = root["bath"]!!.jsonObject
        assertEquals("109", bath["defaultCode"]!!.jsonPrimitive.content)
        assertEquals("105", bath["selectedCode"]!!.jsonPrimitive.content)
    }
}
