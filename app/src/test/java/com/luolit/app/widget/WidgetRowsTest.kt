package com.luolit.app.widget

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/**
 * 小组件一屏一天：列表里只有「选中的那一天」的课，点胶囊在今天 / 明天之间切。
 *
 * 这里守四件事：
 * 1. 偏移 0 = 今天、1 = 明天，别再混进别的天（上一版把两天叠在一起，滚着滚着就串了）；
 * 2. 偏移跨周（周日看明天 = 下周一）也要查得到，课表里那是另一个 week 对象；
 * 3. 没课时给的是空列表（界面转 FREE 大字），不是空白或假数据；
 * 4. 只有两天，点坏了也不会翻出空页。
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
    private fun seed(vararg weeks: List<String>) {
        val body = weeks.joinToString(",") { lessons ->
            """{"lessons":[${lessons.joinToString(",")}]}"""
        }
        File(context.filesDir, "snapshot.json")
            .writeText("""{"data":{"weeks":[$body]}}""")
    }

    private fun lesson(day: LocalDate, course: String, start: String, end: String, place: String) =
        """{"date":"$day","course":"$course","startTime":"$start","endTime":"$end","place":"$place"}"""

    @Test
    fun `偏移 0 只给今天的课 并按开始时间排序`() {
        seed(
            listOf(
                lesson(today, "Web程序设计", "10:00", "11:40", "XD415"),
                lesson(today, "高等数学", "08:00", "09:40", "A302"),
                lesson(tomorrow, "大学英语", "14:00", "15:40", "B101"),
            ),
        )

        val rows = WidgetRows.build(context, 0)

        assertEquals("只该有今天那两门，明天的不许混进来", 2, rows.size)
        assertEquals("排序按开始时间，8 点的课在前", "高等数学", rows[0].title)
        assertEquals("Web程序设计", rows[1].title)
    }

    @Test
    fun `一行拆成三行 课程名 时间 位置各自独立`() {
        seed(listOf(lesson(today, "Web程序设计", "10:00", "11:40", "开元校区XD415")))

        val row = WidgetRows.build(context, 0).single()

        assertEquals("课程名", "Web程序设计", row.title)
        assertEquals("时间单独一行，不再和教室拼一起", "10:00–11:40", row.time)
        assertEquals("位置单独一行", "开元校区XD415", row.place)
    }

    @Test
    fun `缺时间或教室时对应那行留空`() {
        seed(listOf(lesson(today, "自习", "", "", "图书馆")))

        val row = WidgetRows.build(context, 0).single()

        assertEquals("没有起止时间就整行不显示", "", row.time)
        assertEquals("图书馆", row.place)
    }

    @Test
    fun `偏移 1 就是明天`() {
        seed(
            listOf(
                lesson(today, "高等数学", "08:00", "09:40", "A302"),
                lesson(tomorrow, "大学英语", "14:00", "15:40", "B101"),
            ),
        )

        val rows = WidgetRows.build(context, 1)

        assertEquals(1, rows.size)
        assertEquals("大学英语", rows[0].title)
        assertTrue(WidgetRows.hasLesson(context, 1))
        assertEquals("今天的课不该出现在偏移 1 里", "高等数学", WidgetRows.build(context, 0)[0].title)
    }

    @Test
    fun `明天落在下一周也能查到`() {
        // 周日晚上看「明天」= 下周一，课表里它属于另一个 week 对象。
        seed(
            listOf(lesson(today, "Web程序设计", "10:00", "11:40", "XD415")),
            listOf(lesson(tomorrow, "体育", "08:00", "09:40", "操场")),
        )

        val rows = WidgetRows.build(context, 1)

        assertEquals("跨周的那门课要出现", 1, rows.size)
        assertEquals("体育", rows[0].title)
    }

    @Test
    fun `那天没课给空列表 由界面转 FREE`() {
        seed(listOf(lesson(tomorrow, "大学英语", "14:00", "15:40", "B101")))

        assertFalse("今天没课", WidgetRows.hasLesson(context, 0))
        assertTrue("列表为空，界面走 FREE 大字", WidgetRows.build(context, 0).isEmpty())
        assertTrue("明天有课", WidgetRows.hasLesson(context, 1))
    }

    @Test
    fun `没有快照时不崩 也不假装有课`() {
        // 刚装完 App、还没登录：文件根本不存在。
        assertFalse(WidgetRows.hasLesson(context, 0))
        assertTrue(WidgetRows.build(context, 0).isEmpty())
    }

    @Test
    fun `只有今天和明天 偏移越界都夹回来`() {
        assertEquals(0, WidgetRows.clampOffset(0))
        assertEquals(1, WidgetRows.clampOffset(1))
        assertEquals("不复存在「后天」", 1, WidgetRows.clampOffset(2))
        assertEquals(0, WidgetRows.clampOffset(-1))
    }

    @Test
    fun `点一下在两天之间来回切`() {
        assertEquals(1, WidgetRows.nextOffset(0))
        assertEquals(0, WidgetRows.nextOffset(1))
        assertEquals("9 先被夹成明天，再点一下就回到今天", 0, WidgetRows.nextOffset(9))
    }

    @Test
    fun `胶囊与没课文案`() {
        // 角标是当前内容的注脚，不是「点了会去哪」的预告：
        // 上一版把它写成预告，于是 11/14 的课旁边挂着「今日」，看着就像读错了日期
        assertEquals("今天在显示时，角标就是今日", "今日", WidgetRows.switchLabel(0))
        assertEquals("明天在显示时，角标就是明日", "明日", WidgetRows.switchLabel(1))
        assertEquals("越界偏移先夹成明天，角标跟着显示内容走", "明日", WidgetRows.switchLabel(9))
        assertEquals("今天没课时说清是哪天", "今天没课", WidgetRows.emptyLabel(0))
        assertEquals("明天没课时说清是哪天", "明天没课", WidgetRows.emptyLabel(1))
    }

    @Test
    fun `日期与星期文案`() {
        val day = LocalDate.of(2026, 11, 13)
        assertEquals("11/13", WidgetRows.dateLabel(day))
        assertEquals("周五", WidgetRows.weekLabel(day))
    }
}
