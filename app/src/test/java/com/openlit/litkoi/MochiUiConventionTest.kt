package com.openlit.litkoi

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class MochiUiConventionTest {

    private val sourceRoots = listOf(
        File("src/main/java"),
        File("../core/designsystem/src/main/java"),
    )

    private val banned = listOf(
        "androidx.compose.material3",
        "androidx.compose.material.",
    )

    @Test
    fun `main 源集不许 import Material`() {
        val offenders = sourceRoots
            .filter { it.isDirectory }
            .flatMap { root ->
                root.walkTopDown()
                    .filter { it.isFile && it.extension == "kt" }
                    .flatMap { file ->
                        file.readLines()
                            .withIndex()
                            .filter { (_, line) -> banned.any { line.trimStart().startsWith("import $it") } }
                            .map { (i, line) -> "${file.name}:${i + 1}  ${line.trim()}" }
                    }
            }
            .toList()

        assertTrue(
            "界面里出现了 Material 的 import。界面一律用 Mochi（ui.feice.mochi.*），" +
                "缺控件就基于 Mochi 的基础件自己拼：\n" + offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }

    //写界面的文件必须真正用 Mochi 组件。
    //声明 @Composable 的文件至少 import 一个 ui.feice.mochi 的类型，designsystem 包装件不算。
    @Test
    fun `声明了 Composable 的文件必须用到 Mochi`() {
        val nonDrawingComposables = setOf("RechargeSheetHost.kt")
        val offenders = sourceRoots
            .filter { it.isDirectory }
            .flatMap { root ->
                root.walkTopDown()
                    .filter { it.isFile && it.extension == "kt" }
                    .filter { file -> file.readLines().any { it.contains("@Composable") } }
                    .filterNot { file -> file.readLines().any { it.contains("import androidx.glance") } }
                    .filterNot { file -> file.name.endsWith("Effects.kt") || file.name in nonDrawingComposables }
                    .filter { file -> file.readLines().none { it.trimStart().startsWith("import ui.feice.mochi") } }
                    .map { it.path }
            }
            .toList()

        assertTrue(
            "这些文件声明了 @Composable 却没用任何 Mochi 组件：\n" + offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }

    //网盘应用密码必须写 value 字段，写成空串会导致密码永远保存不了。
    @Test
    fun `输入框的 value 不许是字面量`() {
        val literal = Regex("""^\s*value\s*=\s*"""")
        val offenders = sourceRoots
            .filter { it.isDirectory }
            .flatMap { root ->
                root.walkTopDown()
                    .filter { it.isFile && it.extension == "kt" }
                    .flatMap { file ->
                        val lines = file.readLines()
                        lines.withIndex()
                            .filter { (_, line) ->
                                line.contains("MochiTextField(") || line.contains("MochiListTextFieldRow(")
                            }
                            //参数紧随其后，12 行窗口足够覆盖跨行调用
                            .flatMap { (i, _) ->
                                lines.drop(i + 1).take(12)
                                    .withIndex()
                                    .filter { (_, arg) -> literal.containsMatchIn(arg) }
                                    .map { (j, arg) -> "${file.name}:${i + j + 2}  ${arg.trim()}" }
                            }
                    }
            }
            .toList()

        assertTrue(
            "输入框绑定了字符串字面量，敲进去的字会被立刻重置（只会存下最后一个字符）：\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }
}