package com.openlit.litkoi.icon

import androidx.test.core.app.ApplicationProvider
import com.openlit.litkoi.core.designsystem.icon.LitIcons
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ui.feice.mochi.icons.MochiIonicons

//这里对着图标库的真实目录逐个核对，把这类错误挡在构建阶段。
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LitIconsTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    //LitIcons 里全部图标名，反射取，避免漏项。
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
        assertTrue("反射没取到任何图标常量", names.size > 10)
    }

    @Test
    fun `全部应用图标都能在 Ionicons 里找到`() {
        val missing = names.filterNot { MochiIonicons.exists(context, it) }
        assertTrue("Ionicons 里没有这些图标：$missing", missing.isEmpty())
    }

    //Cloud 与 Upload 不能指向同名图标，否则设置页四行看起来一样。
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

    //Mochi 组件内部请求的符号名，翻译后也必须存在，否则会退回 Mochi 自己的手画兜底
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
