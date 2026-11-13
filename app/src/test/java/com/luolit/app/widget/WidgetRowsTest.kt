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
 * 小组件列表 = 今天全部课程 + 「明天」分隔行 + 明天全部课程。
 *
 * 这里守三件事：
 * 1. 日期一旦跨周（周日看明天 = 下周一）也要能查到课；
 * 2. 没课时给的是提示行，不是空白（空白会被用户当成「小组件坏了」）；
 * 3. 课程按开始时间排序 —— 排序错了，一天里第二门课会插到第一门前头。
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
    fun `今天在前 明天在后 中间有分隔行`() {
        seed(
            listOf(
                lesson(today, "Web程序设计", "10:00", "11:40", "XD415"),
                lesson(today, "高等数学", "08:00", "09:40", "A302"),
                lesson(tomorrow, "大学英语", "14:00", "15:40", "B101"),
            ),
        )

        val rows = WidgetRows.build(context)

        assertEquals("今天两门 + 分隔 + 明天一门", 4, rows.size)
        assertEquals(WidgetRows.KIND_LESSON, rows[0].kind)
        assertEquals("排序按开始时间，8 点的课在前", "高等数学", rows[0].title)
        assertEquals("Web程序设计", rows[1].title)
        assertEquals("时间与教室要在一行里，用 · 隔开", "10:00–11:40 · XD415", rows[1].detail)
        assertEquals(WidgetRows.KIND_DAY, rows[2].kind)
        assertTrue("分隔行要写清是哪天", rows[2].title.startsWith("明天 "))
        assertEquals("大学英语", rows[3].title)
    }

    @Test
    fun `今天没课 给提示行而不是空白`() {
        seed(listOf(lesson(tomorrow, "大学英语", "14:00", "15:40", "B101")))

        val rows = WidgetRows.build(context)

        assertEquals(WidgetRows.KIND_HINT, rows[0].kind)
        assertEquals("今天没课", rows[0].title)
    }

    @Test
    fun `明天没课 分隔行后面也有提示`() {
        seed(listOf(lesson(today, "Web程序设计", "10:00", "11:40", "XD415")))

        val rows = WidgetRows.build(context)

        assertEquals(3, rows.size)
        assertEquals(WidgetRows.KIND_DAY, rows[1].kind)
        assertEquals(WidgetRows.KIND_HINT, rows[2].kind)
        assertEquals("明天没课", rows[2].title)
    }

    @Test
    fun `两天都没课 走 FREE 形态`() {
        seed()

        assertFalse("没有课就不该占用列表", WidgetRows.hasAnyLesson(context))
        val rows = WidgetRows.build(context)
        assertTrue("列表仍要有内容，只是不显示", rows.isNotEmpty())
    }

    @Test
    fun `明天落在下一周也能查到`() {
        // 周日晚上看「明天」= 下周一，课表里它属于另一个 week 对象。
        seed(
            listOf(lesson(today, "Web程序设计", "10:00", "11:40", "XD415")),
            listOf(lesson(tomorrow, "体育", "08:00", "09:40", "操场")),
        )

        val rows = WidgetRows.build(context)

        assertTrue("跨周的那门课也要出现在列表里", rows.any { it.title == "体育" })
        assertTrue(WidgetRows.hasAnyLesson(context))
    }

    @Test
    fun `没有快照时不崩 也不假装有课`() {
        // 刚装完 App、还没登录：文件根本不存在。
        assertFalse(WidgetRows.hasAnyLesson(context))
        val rows = WidgetRows.build(context)
        assertTrue("仍然要能构造出提示行", rows.isNotEmpty())
    }
}
