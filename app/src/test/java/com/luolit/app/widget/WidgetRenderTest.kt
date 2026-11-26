package com.luolit.app.widget

import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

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
        assertTrue("要有「今天没课」这行字", empty != null && empty.text.isNotEmpty())
        assertTrue("要有副文案", emptySub != null && emptySub.text.isNotEmpty())
    }

    @Test
    fun `紧凑和宽卡课程行模板均满足 RemoteViews 白名单`() {
        val compact = RemoteViews(context.packageName, R.layout.schedule_widget_lesson_compact)
        compact.setTextViewText(R.id.widget_lesson_name, "高等数学")
        compact.setTextViewText(R.id.widget_lesson_meta, "08:00–09:40 · A302")
        val compactRoot = compact.apply(context, FrameLayout(context)) as ViewGroup
        assertTrue(compactRoot.findViewById<TextView>(R.id.widget_lesson_bar) != null)

        val wide = RemoteViews(context.packageName, R.layout.schedule_widget_lesson_wide)
        wide.setTextViewText(R.id.widget_lesson_start, "08:00")
        wide.setTextViewText(R.id.widget_lesson_end, "09:40")
        wide.setTextViewText(R.id.widget_lesson_name, "高等数学")
        wide.setTextViewText(R.id.widget_lesson_meta, "A302 · 01-02节")
        val wideRoot = wide.apply(context, FrameLayout(context)) as ViewGroup
        assertTrue(wideRoot.findViewById<TextView>(R.id.widget_lesson_start) != null)
    }
}
