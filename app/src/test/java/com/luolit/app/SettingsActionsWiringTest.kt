package com.luolit.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 架构约束：**接口上有的意图，界面上必须有地方能触发**。
 *
 * `davConfirmImport` 是最贵的一次教训：`SettingsActions` 里声明了、`SettingsViewModel`
 * 实现了、预览里还有一个 `= Unit` 的空实现，三件套齐全 —— 唯独**没有一个调用点**。
 * 于是「从网盘取回」永远停在「已准备好导入」，数据不落盘，用户以为取回了
 * （`docs/DEFECTS.md` D15）。
 *
 * 为什么扫源码而不是靠人看：`= Unit` 的预览空实现会让 IDE 的「find usages」看起来是
 * 「有引用」，而真实的点击入口仍然是零。只有把「界面文件里出现过这个名字」当成判据，
 * 才能区分「实现了」和「接上了」。
 *
 * 判据范围是 `feature/settings/` 下除接口定义文件之外的全部源码 —— 页面自己接
 * （`actions::xxx` / `actions.xxx()`）或者 mapper 接（`onClick = actions::xxx`）都算。
 *
 * **必须先把 `PreviewActions` 整块剥掉**：那是个 `object PreviewActions : SettingsActions`，
 * 里面每个方法都是 `= Unit`。留着它，任何「零调用」的方法都会因为预览空实现而看起来
 * 「有引用」—— 第一次写这条测试时它就是这么被自己骗过去的。
 */
class SettingsActionsWiringTest {

    private val dir = File("src/main/java/com/luolit/app/feature/settings")

    /** 接口声明所在文件：方法名在这里出现是定义，不算接线。 */
    private val declarationFile = "SettingsUiState.kt"

    /** 把预览用的空实现整块删掉（从 `object PreviewActions` 到配对的右括号）。 */
    private fun stripPreview(text: String): String {
        val start = text.indexOf("object PreviewActions")
        if (start < 0) return text
        var depth = 0
        var i = start
        while (i < text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(0, start) + text.substring(i + 1)
                }
            }
            i++
        }
        return text.substring(0, start)
    }

    @Test
    fun `SettingsActions 的每个方法都有界面调用点`() {
        assertTrue("找不到设置页源码目录：${dir.absolutePath}", dir.isDirectory)

        val sources = dir.listFiles { f -> f.isFile && f.extension == "kt" }
            ?.associate { it.name to it.readText() }
            ?: emptyMap()

        val declared = sources[declarationFile]
            ?.let { text ->
                // 只取 SettingsActions 这个接口体里的 fun 名
                val start = text.indexOf("interface SettingsActions")
                if (start < 0) return@let null
                val end = text.indexOf("\n}", start).let { if (it < 0) text.length else it }
                Regex("""fun\s+(\w+)\s*\(""")
                    .findAll(text.substring(start, end))
                    .map { it.groupValues[1] }
                    .toList()
            }
            ?: throw AssertionError("没在 $declarationFile 里找到 interface SettingsActions")

        assertTrue("接口里一个方法都没解析出来，正则或格式变了", declared.size > 5)

        val bodies = sources.filterKeys { it != declarationFile }.values.map(::stripPreview)
        val orphans = declared.filter { name ->
            bodies.none { it.contains(name) }
        }

        assertTrue(
            "这些意图在 SettingsActions 里声明了，但设置页与 mapper 都没接 ——\n" +
                "用户点不到，等于没做（D15 / D18）：\n" + orphans.joinToString("\n"),
            orphans.isEmpty(),
        )
    }
}
