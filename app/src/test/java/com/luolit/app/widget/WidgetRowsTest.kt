package com.luolit.app.widget

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 小组件一屏一天：列表里只有「选中的那一天」的课，点胶囊在今天 / 明天之间切。
 *
 * 这里守五件事：
 * 1. 偏移 0 = 今天、1 = 明天，不混进别的天；
 * 2. 偏移跨周（周日看明天 = 下周一）也要查得到；
 * 3. 没课时给空列表（界面转空态引导），不假装有课；
 * 4. 今日视图按实时状态（进行中 / 下一节 / 已结束）自动将未结束课程置顶；
 * 5. courseTone 与 Web 端同源、DaySummary 正确提取周次与余课。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WidgetRowsTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val today: LocalDate get() = LocalDate.now()
    private val tomorrow: LocalDate get() = today.plusDays(1)

    @Before
    fun clear() {
        File(context.filesDir, "snapshot.json").delete()
    }

    /** 直接写快照文件：小组件读的就是它，不必经过 Store。 */
    private fun seed(vararg weeks: List<String>, currentWeek: Int = 0) {
        val body = weeks.mapIndexed { idx, lessons ->
            val no = if (currentWeek > 0) currentWeek + idx else idx + 1
            """{"no":$no,"monday":"","sunday":"","days":[],"lessons":[${lessons.joinToString(",")}]}"""
        }.joinToString(",")
        File(context.filesDir, "snapshot.json")
            .writeText("""{"data":{"currentWeek":$currentWeek,"weeks":[$body]}}""")
    }

    private fun lesson(
        day: LocalDate,
        course: String,
        start: String,
        end: String,
        place: String,
        startSec: Int = 0,
        endSec: Int = 0,
    ) =
        """{"date":"$day","weekday":0,"course":"$course","startTime":"$start","endTime":"$end","place":"$place","startSection":$startSec,"endSection":$endSec,"periods":0,"teacher":""}"""

    @Test
    fun `偏移 0 只给今天的课 并按开始时间排序`() {
        seed(
            listOf(
                lesson(today, "Web程序设计", "10:00", "11:40", "XD415"),
                lesson(today, "高等数学", "08:00", "09:40", "A302"),
                lesson(tomorrow, "大学英语", "14:00", "15:40", "B101"),
            ),
        )

        val rows = WidgetRows.build(context, 0, LocalTime.of(7, 30))

        assertEquals("只该有今天那两门，明天的不许混进来", 2, rows.size)
        assertEquals("排序按开始时间，8 点的课在前", "高等数学", rows[0].title)
        assertEquals("Web程序设计", rows[1].title)
        assertTrue("第一门待上课应标为下一节", rows[0].isNext)
        assertFalse(rows[1].isNext)
    }

    @Test
    fun `进行中与已结束状态判定及今日智能置顶排序`() {
        seed(
            listOf(
                lesson(today, "高等数学", "08:00", "09:40", "A302", 1, 2),
                lesson(today, "Web程序设计", "10:00", "11:40", "XD415", 3, 4),
                lesson(today, "操作系统", "14:00", "15:40", "B201", 5, 6),
            ),
        )

        val rows = WidgetRows.build(context, 0, LocalTime.of(10, 30))

        assertEquals(3, rows.size)
        assertEquals("正在上的课排最前", "Web程序设计", rows[0].title)
        assertEquals(WidgetRows.LessonState.ONGOING, rows[0].state)
        assertFalse(rows[0].isNext)

        assertEquals("待上的课排第二并标记下一节", "操作系统", rows[1].title)
        assertEquals(WidgetRows.LessonState.UPCOMING, rows[1].state)
        assertTrue(rows[1].isNext)

        assertEquals("已结束的课沉底", "高等数学", rows[2].title)
        assertEquals(WidgetRows.LessonState.ENDED, rows[2].state)
        assertFalse(rows[2].isNext)
    }

    @Test
    fun `一行拆出课程名 时间 并去掉校区`() {
        seed(listOf(lesson(today, "Web程序设计", "10:00", "11:40", "开元校区XD415", 3, 4)))

        val row = WidgetRows.build(context, 0, LocalTime.of(7, 30)).single()

        assertEquals("Web程序设计", row.title)
        assertEquals("10:00–11:40", row.time)
        assertEquals("10:00", row.startTime)
        assertEquals("11:40", row.endTime)
        assertEquals("XD415", row.place)
        assertEquals("03-04节", row.sectionLabel)
        assertEquals("10:00–11:40 · XD415", WidgetRows.compactMeta(row))
        assertEquals("XD415 · 03-04节", WidgetRows.wideMeta(row))

        assertEquals("教三 302", WidgetRows.stripCampus("开元校区 教三 302"))
        assertEquals("A302", WidgetRows.stripCampus("九都校区-A302"))
        assertEquals("图书馆", WidgetRows.stripCampus("图书馆"))
        assertEquals("王城校区", WidgetRows.stripCampus("王城校区"))
    }

    @Test
    fun `缺时间或教室时对应字段留空`() {
        seed(listOf(lesson(today, "自习", "", "", "图书馆")))

        val row = WidgetRows.build(context, 0, LocalTime.of(7, 30)).single()

        assertEquals("", row.time)
        assertEquals("图书馆", row.place)
        assertEquals("图书馆", WidgetRows.compactMeta(row))
    }

    @Test
    fun `偏移 1 就是明天 且不标进行中或沉底`() {
        seed(
            listOf(
                lesson(today, "高等数学", "08:00", "09:40", "A302"),
                lesson(tomorrow, "大学英语", "08:00", "09:40", "B101"),
            ),
        )

        val rows = WidgetRows.build(context, 1, LocalTime.of(22, 0))

        assertEquals(1, rows.size)
        assertEquals("大学英语", rows[0].title)
        assertEquals(WidgetRows.LessonState.UPCOMING, rows[0].state)
        assertFalse("明日视图不标下一节", rows[0].isNext)
        assertTrue(WidgetRows.hasLesson(context, 1))
        assertEquals("高等数学", WidgetRows.build(context, 0, LocalTime.of(7, 30))[0].title)
    }

    @Test
    fun `明天落在下一周也能查到`() {
        seed(
            listOf(lesson(today, "Web程序设计", "10:00", "11:40", "XD415")),
            listOf(lesson(tomorrow, "体育", "08:00", "09:40", "操场")),
        )

        val rows = WidgetRows.build(context, 1, LocalTime.of(7, 30))

        assertEquals("跨周的那门课要出现", 1, rows.size)
        assertEquals("体育", rows[0].title)
    }

    @Test
    fun `那天没课给空列表`() {
        seed(listOf(lesson(tomorrow, "大学英语", "14:00", "15:40", "B101")))

        assertFalse("今天没课", WidgetRows.hasLesson(context, 0))
        assertTrue(WidgetRows.build(context, 0, LocalTime.of(7, 30)).isEmpty())
        assertTrue("明天有课", WidgetRows.hasLesson(context, 1))
    }

    @Test
    fun `没有快照时不崩 也不假装有课`() {
        assertFalse(WidgetRows.hasLesson(context, 0))
        assertTrue(WidgetRows.build(context, 0, LocalTime.of(7, 30)).isEmpty())
    }

    @Test
    fun `DaySummary 提取周次与剩余节数和明日首节`() {
        seed(
            listOf(
                lesson(today, "高等数学", "08:00", "09:40", "A302"),
                lesson(today, "Web程序设计", "10:00", "11:40", "XD415"),
                lesson(tomorrow, "大学英语", "08:00", "09:40", "B101"),
                lesson(tomorrow, "线性代数", "14:00", "15:40", "B202"),
            ),
            currentWeek = 13,
        )

        val summary = WidgetRows.summarize(context, 0, LocalTime.of(10, 30))
        assertEquals(13, summary.weekNo)
        assertEquals(2, summary.totalCount)
        assertEquals(1, summary.remainingCount)
        assertEquals(2, summary.tomorrowCount)
        assertEquals("08:00", summary.tomorrowFirstStart)
        assertEquals("第13周 · 剩 1 节 / 共 2 节", WidgetRows.subtitleLabel(summary))
    }

    @Test
    fun `没有胶囊 只有一句空态文案`() {
        assertEquals("接下来两周都没有课", WidgetRows.emptyLabel())
        assertEquals("课表同步后会自动出现", WidgetRows.emptySubLabel())
    }

    @Test
    fun `标题今天给日期 别的日子给相对说法`() {
        assertEquals(
            "${WidgetRows.dateLabel(today)}  ${WidgetRows.weekLabel(today)}",
            WidgetRows.headline(today),
        )
        assertEquals(WidgetRows.upcomingHeadline(tomorrow), WidgetRows.headline(tomorrow))
    }

    @Test
    fun `courseTone 范围稳定在 1 到 6`() {
        val tone = WidgetRows.courseTone("高等数学")
        assertTrue(tone in 1..6)
        assertEquals(tone, WidgetRows.courseTone("高等数学"))
        assertEquals(1, WidgetRows.courseTone(""))
        assertEquals(1, WidgetRows.courseTone(null))
    }

    @Test
    fun `日期与星期文案`() {
        val day = LocalDate.of(2026, 11, 13)
        assertEquals("11/13", WidgetRows.dateLabel(day))
        assertEquals("周五", WidgetRows.weekLabel(day))
    }

    // -----------------------------------------------------------------------
    // 今天没课时往前滚：找到下次课程，并说清是哪一天
    // -----------------------------------------------------------------------

    @Test
    fun `今天没课时往后找到第一个有课的日子`() {
        val dayAfterTomorrow = today.plusDays(2)
        seed(
            listOf(
                lesson(dayAfterTomorrow, "高等数学", "08:00", "09:40", "A302"),
            ),
        )
        val data = WidgetRows.load(context)

        assertEquals("从明天开始找，第一个有课的是后天", listOf(2), WidgetRows.upcomingLessonOffsets(data, 1, 2))
        assertEquals(1, WidgetRows.rowsAt(data, 2, LocalTime.of(7, 30)).size)
    }

    @Test
    fun `两周内都没课时不给日子`() {
        seed(listOf(lesson(today.plusDays(30), "体育", "08:00", "09:40", "操场")))
        val data = WidgetRows.load(context)

        assertTrue(WidgetRows.upcomingLessonOffsets(data, 1, 2).isEmpty())
    }

    @Test
    fun `没有快照时也不假装有下次课程`() {
        assertTrue(WidgetRows.upcomingLessonOffsets(WidgetRows.load(context), 1, 2).isEmpty())
    }

    @Test
    fun `相对日期按今天 明天 后天 本周 下周 依次退化`() {
        assertEquals("今天", WidgetRows.relativeLabel(today))
        assertEquals("明天", WidgetRows.relativeLabel(today.plusDays(1)))
        assertEquals("后天", WidgetRows.relativeLabel(today.plusDays(2)))
        assertEquals("", WidgetRows.relativeLabel(today.minusDays(1)))

        // 同一周内的第四天：本周X；跨到下周四：下周X
        val inFourDays = today.plusDays(4)
        val expectedInFour = if (sameWeek(today, inFourDays)) {
            "本周" + WidgetRows.weekChar(inFourDays)
        } else {
            "下周" + WidgetRows.weekChar(inFourDays)
        }
        assertEquals(expectedInFour, WidgetRows.relativeLabel(inFourDays))

        // 整七天后一定是「下周」的同一天
        val nextWeekSameDay = today.plusDays(7)
        assertEquals("下周" + WidgetRows.weekChar(nextWeekSameDay), WidgetRows.relativeLabel(nextWeekSameDay))

        // 两周以后不再给相对说法，退回具体日期
        assertEquals("", WidgetRows.relativeLabel(today.plusDays(15)))
    }

    @Test
    fun `前滚标题不重复星期 并带上具体日期`() {
        val tomorrowHeadline = WidgetRows.upcomingHeadline(tomorrow)
        assertEquals("明天 ${WidgetRows.dateLabel(tomorrow)} ${WidgetRows.weekLabel(tomorrow)}", tomorrowHeadline)

        val nextWeek = today.plusDays(7)
        // 「下周一」本身已经有星期，标题里不该再出现第二个「周一」
        assertEquals("下周${WidgetRows.weekChar(nextWeek)} ${WidgetRows.dateLabel(nextWeek)}", WidgetRows.upcomingHeadline(nextWeek))
    }

    @Test
    fun `前滚副标题只报周次和节数`() {
        seed(listOf(lesson(today.plusDays(2), "高等数学", "08:00", "09:40", "A302")), currentWeek = 13)
        val data = WidgetRows.load(context)
        val summary = WidgetRows.summaryAt(data, 2)

        assertEquals("第13周 · 共 1 节", WidgetRows.upcomingSubtitle(summary))
    }

    /** 与实现同源的「同一 ISO 周」判断，只为算出上面那个期望值。 */
    private fun sameWeek(a: LocalDate, b: LocalDate): Boolean =
        a.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)) ==
            b.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
}
