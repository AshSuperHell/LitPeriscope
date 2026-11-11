package com.luolit.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.luolit.app.data.Lesson
import com.luolit.app.ui.theme.LitKbTheme
import com.luolit.app.ui.theme.ThemeMode
import com.luolit.app.ui.theme.ThemeSpec
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/**
 * 课程状态卡各状态的渲染快照。
 *
 * 这张卡有两条完全不同的展开分支（今天的时间轴 / 下次上课），文字与卡片样式都在
 * 分支里各写一份，改文案时最容易只改一边。真机验证一次要等特定时间段（「正在上课」
 * 只有课中才看得到），所以这里把三段时间都造出来，导出 PNG 供肉眼比对。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class CourseTimelineRenderTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val today: LocalDate = LocalDate.parse("2026-11-11")

    private fun lesson(start: String, end: String, course: String, place: String, s: Int, e: Int) = Lesson(
        date = today.toString(),
        weekday = 3,
        startTime = start,
        endTime = end,
        startSection = s,
        endSection = e,
        periods = e - s + 1,
        course = course,
        teacher = "张老师",
        place = place,
        week = 10,
    )

    private val day = listOf(
        lesson("08:00", "09:40", "高等数学", "开元校区 XA101", 1, 2),
        lesson("10:00", "11:40", "线性代数", "开元校区 XB203", 3, 4),
        lesson("14:30", "16:10", "大学物理", "开元校区 XC305", 5, 6),
    )

    private fun lessonOn(date: LocalDate, start: String, end: String, course: String, place: String, s: Int, e: Int) =
        lesson(start, end, course, place, s, e).copy(date = date.toString())

    private fun render(
        name: String,
        dark: Boolean,
        now: Int,
        lessons: List<Lesson>,
        nextDay: NextClassDay?,
        expandTitle: String? = null,
    ) {
        rule.setContent {
            LitKbTheme(spec = ThemeSpec(mode = if (dark) ThemeMode.Dark else ThemeMode.Light)) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(16.dp),
                ) {
                    CourseTimelineCard(
                        lessons = lessons,
                        now = now,
                        nextDay = nextDay,
                        today = today,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        rule.waitForIdle()
        if (expandTitle != null) {
            rule.onNodeWithText(expandTitle, substring = true).performClick()
            rule.waitForIdle()
        }

        val view: View = rule.activity.window.decorView
        if (view.width == 0 || view.height == 0) {
            view.measure(
                View.MeasureSpec.makeMeasureSpec(1233, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2673, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, 1233, 2673)
        }
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        assertTrue("$name 是空白图", hasContent(bmp))

        val dir = File("build/preview").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun hasContent(bmp: Bitmap): Boolean {
        val colors = HashSet<Int>()
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                colors.add(bmp.getPixel(x, y))
                if (colors.size > 6) return true
                x += 3
            }
            y += 3
        }
        return colors.size > 3
    }

    @Test
    fun `正在上课_展开`() = render(
        name = "timeline_ongoing",
        dark = true,
        now = 10 * 60 + 35,
        lessons = day,
        nextDay = null,
        expandTitle = "正在上课",
    )

    @Test
    fun `下一节_展开`() = render(
        name = "timeline_next",
        dark = true,
        now = 9 * 60 + 50,
        lessons = day,
        nextDay = null,
        expandTitle = "下一节",
    )

    @Test
    fun `课间FREE_展开`() = render(
        name = "timeline_gap",
        dark = true,
        now = 11 * 60 + 50,
        lessons = day,
        nextDay = null,
        expandTitle = "下一节",
    )

    @Test
    fun `课上完FREE_展开`() {
        val tomorrow = today.plusDays(1)
        val next = NextClassDay(
            date = tomorrow,
            lessons = listOf(
                lessonOn(tomorrow, "08:00", "09:40", "高等数学", "开元校区 XA101", 1, 2),
                lessonOn(tomorrow, "10:00", "11:40", "线性代数", "开元校区 XB203", 3, 4),
            ),
            daysAhead = 1,
        )
        render(
            name = "timeline_free",
            dark = true,
            now = 18 * 60,
            lessons = day,
            nextDay = next,
            expandTitle = "今天的课已上完",
        )
    }

    @Test
    fun `正在上课_展开_浅色`() = render(
        name = "timeline_ongoing_light",
        dark = false,
        now = 10 * 60 + 35,
        lessons = day,
        nextDay = null,
        expandTitle = "正在上课",
    )
}
