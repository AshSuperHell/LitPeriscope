package com.openlit.litkoi

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

//架构约束：接口上有的意图，界面上必须有地方能触发。
//接口方法必须有真实调用点；预览空实现会让 find usages 误判有引用。
class SettingsActionsWiringTest {

    private val dir = File("src/main/java/com/openlit/litkoi/feature/settings")

    private val declarationFile = "SettingsUiState.kt"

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
