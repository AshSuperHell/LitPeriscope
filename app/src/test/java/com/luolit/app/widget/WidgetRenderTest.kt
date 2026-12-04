package com.luolit.app.widget

import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.R
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 小组件视图必须真的能 apply 出来，确保 RemoteViews 白名单与所有资源引用无误。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WidgetRenderTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun clear() {
        File(context.filesDir, "snapshot.json").delete()
    }

    private fun seed(today: LocalDate) {
        File(context.filesDir, "snapshot.json").writeText(
            """{"data":{"currentWeek":13,"weeks":[{"no":13,"lessons":[
                {"date":"$today","course":"Web程序设计","startTime":"10:00","endTime":"11:40","place":"开元校区XD415","startSection":3,"endSection":4},
                {"date":"$today","course":"高等数学","startTime":"08:00","endTime":"09:40","place":"A302","startSection":1,"endSection":2}
            ]}]}}""",
        )
    }

    @Test
    fun `有课时视图能 apply 出来 日期与副标题都在`() {
        seed(LocalDate.now())

        val views = ScheduleWidget.buildViews(context, 1)
        val root = views.apply(context, FrameLayout(context)) as ViewGroup

        assertTrue("视图要真的 inflate 出来", root.childCount > 0)
        val date = root.findViewById<TextView>(R.id.widget_date_big)
        val sub = root.findViewById<TextView>(R.id.widget_subtitle)
        val pill = root.findViewById<TextView>(R.id.widget_switch)
        assertTrue("日期不能是空的", date != null && date.text.isNotEmpty())
        assertTrue("周次与节数副标题不能是空的", sub != null && sub.text.contains("第13周"))
        assertEquals("今日 ⇄", pill?.text?.toString())
    }

    @Test
    fun `没课时显示没课文案 而不是空白卡`() {
        val views = ScheduleWidget.buildViews(context, 1)
        val root = views.apply(context, FrameLayout(context)) as ViewGroup

        val empty = root.findViewById<TextView>(R.id.widget_empty)
        val emptySub = root.findViewById<TextView>(R.id.widget_empty_sub)
        assertEquals("今天没有课，好好休息吧", empty?.text?.toString())
        assertTrue("要有副文案", emptySub != null && emptySub.text.isNotEmpty())
    }

    @Test
    fun `2x2 小号、3格单栏与 4x3 双栏布局均能正常 apply 且符合尺寸判定`() {
        assertEquals(ScheduleWidget.MODE_SMALL, ScheduleWidget.resolveMode(false, 130, 140, 130))
        assertEquals(ScheduleWidget.MODE_LARGE, ScheduleWidget.resolveMode(false, 130, 260, 180))
        assertEquals(ScheduleWidget.MODE_LARGE, ScheduleWidget.resolveMode(false, 240, 260, 180))
        assertEquals(ScheduleWidget.MODE_LARGE, ScheduleWidget.resolveMode(true, 260, 260, 180))
        assertEquals(ScheduleWidget.MODE_WIDE_DUAL, ScheduleWidget.resolveMode(true, 0, 0, 0))
        assertEquals(ScheduleWidget.MODE_WIDE_DUAL, ScheduleWidget.resolveMode(false, 280, 260, 180))
        assertEquals(ScheduleWidget.MODE_WIDE_DUAL, ScheduleWidget.resolveMode(true, 280, 260, 180))

        seed(LocalDate.now())

        val smallViews = ScheduleWidget.buildViews(context, 1, false, 130, 140, 130)
        val smallRoot = smallViews.apply(context, FrameLayout(context)) as ViewGroup
        assertTrue(smallRoot.findViewById<TextView>(R.id.widget_date_big) != null)

        val dualViews = ScheduleWidget.buildViews(context, 2, true, 280, 260, 180)
        val dualRoot = dualViews.apply(context, FrameLayout(context)) as ViewGroup
        val todayDate = dualRoot.findViewById<TextView>(R.id.widget_date_today)
        val tomorrowDate = dualRoot.findViewById<TextView>(R.id.widget_date_tomorrow)
        val emptyTomorrow = dualRoot.findViewById<TextView>(R.id.widget_empty_tomorrow)
        assertTrue(todayDate != null && todayDate.text.isNotEmpty())
        assertTrue(tomorrowDate != null && tomorrowDate.text.isNotEmpty())
        assertEquals("明天没有课，好好休息吧", emptyTomorrow?.text?.toString())
    }

    @Test
    fun `小号 2x3 与 4x3 课程行模板均满足 RemoteViews 白名单`() {
        val small = RemoteViews(context.packageName, R.layout.schedule_widget_lesson_small)
        small.setTextViewText(R.id.widget_lesson_name, "高等数学")
        small.setTextViewText(R.id.widget_lesson_meta, "08:00–09:40 · A302")
        val smallRoot = small.apply(context, FrameLayout(context)) as ViewGroup
        assertTrue(smallRoot.findViewById<TextView>(R.id.widget_lesson_bar) != null)

        val compact = RemoteViews(context.packageName, R.layout.schedule_widget_lesson_compact)
        compact.setTextViewText(R.id.widget_lesson_name, "高等数学")
        compact.setTextViewText(R.id.widget_lesson_meta, "08:00–09:40 · A302")
        val compactRoot = compact.apply(context, FrameLayout(context)) as ViewGroup
        assertTrue(compactRoot.findViewById<TextView>(R.id.widget_lesson_bar) != null)

        val wide = RemoteViews(context.packageName, R.layout.schedule_widget_lesson_wide)
        wide.setTextViewText(R.id.widget_lesson_name, "高等数学")
        wide.setTextViewText(R.id.widget_lesson_meta, "08:00–09:40 · A302")
        val wideRoot = wide.apply(context, FrameLayout(context)) as ViewGroup
        assertTrue(wideRoot.findViewById<TextView>(R.id.widget_lesson_name) != null)
        assertTrue(wideRoot.findViewById<TextView>(R.id.widget_lesson_meta) != null)
    }
}
