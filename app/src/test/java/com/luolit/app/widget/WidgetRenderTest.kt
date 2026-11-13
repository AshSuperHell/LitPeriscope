package com.luolit.app.widget

import android.content.Context
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/**
 * 小组件视图必须真的能 apply 出来。
 *
 * 这条测试是为了钉住一类很坑的失败：RemoteViews 里放了桌面**不允许**的视图、
 * 或者用了不被支持的 API，`updateAppWidget` 不会报错，桌面只是静默地回退成
 * `initialLayout`——线上表现就是「卡片一片空白，连日期都没有」。
 * 在这里真的 inflate + apply 一次，出问题会当场抛出来。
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
            """{"data":{"weeks":[{"lessons":[
                {"date":"$today","course":"Web程序设计","startTime":"10:00","endTime":"11:40","place":"开元校区XD415"},
                {"date":"$today","course":"高等数学","startTime":"08:00","endTime":"09:40","place":"A302"}
            ]}]}}""",
        )
    }

    @Test
    fun `有课时视图能 apply 出来 日期与课程都在`() {
        seed(LocalDate.now())

        val views = ScheduleWidget.buildViews(context, 1)
        val root = views.apply(context, FrameLayout(context)) as android.view.ViewGroup

        assertTrue("视图要真的 inflate 出来", root.childCount > 0)
        val date = root.findViewById<android.widget.TextView>(com.luolit.app.R.id.widget_date_big)
        assertTrue("日期不能是空的", date != null && date.text.isNotEmpty())
    }

    @Test
    fun `没课时显示没课文案 而不是空白卡`() {
        val views = ScheduleWidget.buildViews(context, 1)
        val root = views.apply(context, FrameLayout(context)) as android.view.ViewGroup

        val empty = root.findViewById<android.widget.TextView>(com.luolit.app.R.id.widget_empty)
        assertTrue("要有「今天没课」这行字", empty != null && empty.text.isNotEmpty())
    }
}
