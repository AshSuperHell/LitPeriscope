package com.luolit.app.icon

import androidx.test.core.app.ApplicationProvider
import com.luolit.app.core.designsystem.icon.LitIcons
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ui.feice.mochi.icons.MochiIonicons

/**
 * 图标名写错时 mochi-icons 只在 debug 包里抛异常，release 包里什么也不画 —— 界面上就是一个洞，
 * 编译和单元测试都不会报。这里对着图标库的真实目录逐个核对，把这类错误挡在构建阶段。
 *
 * 新增 [LitIcons] 常量时也要加进 [names]，漏了就等于没测。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LitIconsTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    /** [LitIcons] 里全部图标名 */
    private val names = listOf(
        LitIcons.Overview,
        LitIcons.Schedule,
        LitIcons.Exams,
        LitIcons.Grades,
        LitIcons.Settings,
        LitIcons.Refresh,
        LitIcons.Building,
        LitIcons.School,
        LitIcons.Cache,
        LitIcons.Warning,
    )

    @Test
    fun `全部应用图标都能在 Ionicons 里找到`() {
        val missing = names.filterNot { MochiIonicons.exists(context, it) }
        assertTrue("Ionicons 里没有这些图标：$missing", missing.isEmpty())
    }

    /** Mochi 组件内部请求的符号名，翻译后也必须存在，否则会退回 Mochi 自己的手画兜底 */
    @Test
    fun `Mochi 内部符号的翻译结果都存在`() {
        val keys = listOf(
            "chevron-forward",
            "chevron-back",
            "chevron.up.chevron.down",
            "checkmark",
            "close",
            "search",
            "eye",
            "list.chevron",
        )
        val missing = keys.mapNotNull { key ->
            val name = LitIcons.mochiSymbol(key) ?: return@mapNotNull "未翻译：$key"
            if (MochiIonicons.exists(context, name)) null else "$key → $name"
        }
        assertTrue("Mochi 内部符号翻译后找不到：$missing", missing.isEmpty())
    }
}
