package com.luolit.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.luolit.app.data.Week
import com.luolit.app.data.WeekDay
import com.luolit.app.ui.theme.LitKbTheme
import com.luolit.app.ui.theme.ThemeMode
import com.luolit.app.ui.theme.ThemeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * 学期进度条的手势：横向拖只预览，上滑才进课表。
 *
 * 这套手势只有真机上「按住不放再往上推」才摸得出来，而改动的正是「松手会不会翻页」——
 * 写错一次就是用户拖到第 12 周、松手直接跳到第 9 周。所以把几种收尾都钉住：
 * 拖完就松手不跳、上滑不够不跳、上滑够才跳、上滑前挪过周次就跳新选那周。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SemesterTimelineTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** 学期第一周的周一，`semesterProgress` 靠这个日期认出当前周。 */
    private val today: LocalDate = LocalDate.parse("2026-09-07")

    private fun weeks(count: Int = 18): List<Week> = (1..count).map { no ->
        val monday = today.plusWeeks((no - 1).toLong())
        Week(
            no = no,
            monday = monday.toString(),
            sunday = monday.plusDays(6).toString(),
            days = (0..6).map { offset ->
                WeekDay(date = monday.plusDays(offset.toLong()).toString(), weekday = offset + 1)
            },
            lessons = emptyList(),
        )
    }

    private fun render(onJump: (Int) -> Unit) {
        rule.setContent {
            LitKbTheme(spec = ThemeSpec(mode = ThemeMode.Light)) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(16.dp),
                ) {
                    SemesterTimeline(
                        weeks = weeks(),
                        termLabel = "2026-2027 学年第一学期",
                        currentNo = 1,
                        today = today,
                        onJump = onJump,
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    /**
     * 从进度条正中按下 → 等过长按 → 横着挪 [dx] → 竖着挪 [dy] → 松手。
     *
     * [dy] 为负是往上滑；0 表示只是拖到某周就松手。
     */
    private fun dragAndRelease(dx: Float, dy: Float) {
        rule.onNodeWithTag("semesterStrip").performTouchInput {
            down(center)
            advanceEventTime(800) // 超过 longPressTimeout
            if (dx != 0f) {
                moveBy(Offset(dx, 0f))
                advanceEventTime(40)
            }
            if (dy != 0f) {
                moveBy(Offset(0f, dy))
                advanceEventTime(40)
            }
            up()
        }
        rule.waitForIdle()
    }

    @Test
    fun `拖到某周就松手不跳转`() {
        var jumped: Int? = null
        render { jumped = it }

        dragAndRelease(dx = 120f, dy = 0f)

        assertNull("松手不该再翻页了", jumped)
    }

    @Test
    fun `上滑不够阈值也不跳转`() {
        var jumped: Int? = null
        render { jumped = it }

        // 60px ≈ 22dp，短于 ConfirmLift(40dp)
        dragAndRelease(dx = 0f, dy = -60f)

        assertNull("滑得不够就不该进课表", jumped)
    }

    @Test
    fun `上滑够远才进入目标周`() {
        var jumped: Int? = null
        render { jumped = it }

        // 300px ≈ 109dp，够长；起点在正中间 → 18 周里的第 10 周（下标 9）
        dragAndRelease(dx = 0f, dy = -300f)

        assertEquals(9, jumped ?: -1)
    }

    @Test
    fun `上滑前横向挪动会改掉目标周`() {
        var jumped: Int? = null
        render { jumped = it }

        // 先横着拖到更靠右的一周，再上滑：落点应当是新的那一周，不是按下时那周
        dragAndRelease(dx = 120f, dy = -300f)

        assertEquals("上滑应该进入最后选中的那一周", 11, jumped ?: -1)
    }

    @Test
    fun `提示只在按住时出现且位于进度条上方`() {
        render { }

        // 平时不写操作说明：卡片底部不再常驻那句「长按拖动选周，上滑进入课表」
        rule.onNodeWithText("上滑进入第 10 周课表").assertDoesNotExist()

        rule.onNodeWithTag("semesterStrip").performTouchInput {
            down(center)
            advanceEventTime(800)
            moveBy(Offset(0f, -20f))
            advanceEventTime(40)
        }
        rule.waitForIdle()

        val hint = rule.onNodeWithText("上滑进入第 10 周课表").assertExists().getBoundsInRoot()
        val strip = rule.onNodeWithTag("semesterStrip").getBoundsInRoot()
        // 「上方」不只是文案上的说法：提示的底边必须在进度条顶边之上，
        // 否则又回到「手指按住条子、提示藏在手掌下」的老问题
        assertTrue("提示应当画在进度条上方", hint.bottom.value <= strip.top.value)

        rule.onNodeWithTag("semesterStrip").performTouchInput { up() }
        rule.waitForIdle()
    }
}
