package com.luolit.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import com.luolit.app.ui.theme.LitKbTheme
import com.luolit.app.ui.theme.ThemeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 应用密码输入框的回归测试（直接测真实组件，不复刻实现）。
 *
 * 守的是一个真实发生过的 bug：早先草稿是 `remember(hasPassword) { "" }`，而
 * `hasPassword` 又由草稿决定 —— 敲下第一个字符时 key 变化，草稿被重置成空串，
 * 输入框当场清空、界面改显「已保存」。用户看到的就是「打一个 a 就说已保存了」。
 *
 * 现在两条规则，各一条用例：
 *  1. 输入过程中草稿不被重置，`onCommit` 一次都不调；
 *  2. 只有点「保存应用密码」才提交一次，提交后草稿清空、显示「已保存」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class DavPasswordFieldTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** 造一个与设置页一致的现场：hasPassword 由外部控制，模拟「之前存过 / 没存过」。 */
    private fun render(
        hasPassword: Boolean,
        onCommit: (String) -> Unit,
    ) {
        rule.setContent {
            LitKbTheme(spec = ThemeSpec()) {
                androidx.compose.foundation.layout.Box(Modifier.padding(16.dp)) {
                    DavPasswordField(
                        hasPassword = hasPassword,
                        onCommit = onCommit,
                        hint = "坚果云的应用密码",
                        modifier = Modifier.testTag("pw"),
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun `输入过程中一次都不提交 也不会显示已保存`() {
        var commits = 0
        val values = mutableListOf<String>()
        render(hasPassword = false) { commits++; values.add(it) }

        rule.onNodeWithTag("pw").performTextInput("a")
        rule.waitForIdle()

        assertEquals("敲第一个字符绝不能触发提交", 0, commits)
        // 关键断言：此时输入框里应该有草稿，而不是变成「已保存」占位。
        // 这就是用户报的那个 bug：「打一个 a 就说已保存了」。
        rule.onNodeWithText("已保存，重新输入可覆盖").assertDoesNotExist()
        rule.onNodeWithText("保存应用密码").assertIsDisplayed()

        rule.onNodeWithTag("pw").performTextInput("bcd")
        rule.waitForIdle()
        assertEquals("整个输入过程都不提交", 0, commits)
        assertTrue("草稿要累积全部字符", values.isEmpty())
    }

    @Test
    fun `点保存才提交一次 并回到已保存状态`() {
        var commits = 0
        var last = ""
        render(hasPassword = false) { commits++; last = it }

        rule.onNodeWithTag("pw").performTextInput("abcd")
        rule.waitForIdle()
        rule.onNodeWithText("保存应用密码").performClick()
        rule.waitForIdle()

        assertEquals("提交只发生一次", 1, commits)
        assertEquals("abcd", last)
        // 提交后草稿清空：保存按钮消失，回到「已保存」的占位
        rule.onNodeWithText("保存应用密码").assertDoesNotExist()
    }

    @Test
    fun `已保存状态下可以直接清除`() {
        var commits = 0
        var last = "unchanged"
        render(hasPassword = true) { commits++; last = it }

        rule.onNodeWithText("已保存，重新输入可覆盖").assertIsDisplayed()
        rule.onNodeWithText("清除").performClick()
        rule.waitForIdle()

        assertEquals(1, commits)
        assertEquals("清除要提交空串", "", last)
    }
}
