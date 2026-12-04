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
 * **清单靠反射自动收集，不再手写**：原先是一份硬编码的 `names` 列表，「新增常量要记得加进来」
 * 这种约定靠人守迟早会漏（加设置页那几个图标时就漏了）。现在读 [LitIcons] 的全部 `const val`，
 * 以后加图标不用改测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LitIconsTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    /** [LitIcons] 里全部图标名，反射取，避免漏项。 */
    private val names: List<String> by lazy {
        LitIcons::class.java.declaredFields
            .filter { it.type == String::class.java && java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .mapNotNull { field ->
                field.isAccessible = true
                field.get(null) as? String
            }
            .filter { it.isNotBlank() }
            .distinct()
    }

    @Test
    fun `图标清单不是空的`() {
        // 反射取不到东西时上面那条断言会空过，等于没测
        assertTrue("反射没取到任何图标常量", names.size > 10)
    }

    @Test
    fun `全部应用图标都能在 Ionicons 里找到`() {
        val missing = names.filterNot { MochiIonicons.exists(context, it) }
        assertTrue("Ionicons 里没有这些图标：$missing", missing.isEmpty())
    }

    /**
     * 不同常量不许指向同一个图标名。
     *
     * 出过一次：设置页网盘组四行在真机上看起来一个样，因为 `Cloud` 和 `Upload` 都写成了
     * `cloud-upload`。名字都在 Ionicons 里、测试全绿，只是界面上四行同图标 —— 这种错误
     * 上面那条「存在性」测试看不出来，得按**指向**去重。
     *
     * 允许的重复只有「同一个值留了别名」，那种情况应该合并成一条常量。
     */
    @Test
    fun `不同常量不指向同一个图标`() {
        val fields = LitIcons::class.java.declaredFields
            .filter { it.type == String::class.java && java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .onEach { it.isAccessible = true }
            .mapNotNull { field -> (field.get(null) as? String)?.let { field.name to it } }
        val clashes = fields.groupBy { it.second }.filterValues { it.size > 1 }
        assertTrue(
            "这些常量指向了同一个图标名：$clashes",
            clashes.isEmpty(),
        )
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
