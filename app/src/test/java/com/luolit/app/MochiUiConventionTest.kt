package com.luolit.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 界面语言约束：**全项目 main 源集不许出现 Material / Material3。**
 *
 * 这条约束不是洁癖。两套 UI 语言混用的后果是具体的：同一个 App 里一半页面按下会起水波纹、
 * 一半不起；一半按钮是胶囊、一半是圆角矩形；一半的 Snackbar 从底部顶出来、一半从中间。
 * 用户说不清哪里不对，但会觉得「这个 App 有点糙」。更实际的问题是**改一次设计要改两遍**，
 * 而 Mochi 那边的改动也不会自动作用到 Material 页面上。
 *
 * 所以规矩是：界面（含已完成的、和以后新写的）一律用 Mochi 的组件，
 * 需要新控件就基于 Mochi 的基础件自己拼，不引入 Material。
 *
 * 为什么值得用测试守：这条约束最容易被破坏的方式是「顺手 import 一个 Material 组件」，
 * 而且破坏之后不会编译报错、不会有测试变红、代码 review 也容易看漏。
 */
class MochiUiConventionTest {

    /** 要扫的源码根目录（相对 `app` 模块）。 */
    private val sourceRoots = listOf(
        File("src/main/java"),
        File("../core/designsystem/src/main/java"),
    )

    /**
     * 被禁的 import 前缀。
     *
     * `androidx.compose.material3` 与 `androidx.compose.material` 都要挡 ——
     * 前者是 M3，后者是 M2，混进来哪个都一样。
     */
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

    /**
     * 反过来查一遍：写界面的文件必须真的用了 Mochi。
     *
     * 只禁 Material 是不够的 —— 完全不用任何设计系统、纯 `Box` + `Text` 堆出来的页面
     * 也能通过上面那条。这里要求：**凡是声明了 `@Composable` 的文件，至少 import 一个
     * `ui.feice.mochi` 的东西**（`LitTheme` / `LitIcon` 这类 designsystem 包装件不算，
     * 因为它们本身可能就是纯 Compose，不能证明用的是 Mochi）。
     *
     * **例外：Glance 小组件。** 它虽然也写 `@Composable`，但跑在 `RemoteViews` 上，
     * 没有 Compose 运行时，Mochi 的组件一个都用不了（用 `MochiButton` 会直接崩，
     * 因为它依赖 `MochiTheme` 的 `CompositionLocal`）。唯一能共享的是**配色值** ——
     * 所以小组件从 `LitPalette` / `CoursePalette` 取色，而不是从 Mochi 取组件。
     * 这个例外是语言层面绕不过去的，不是偷懒。
     */
    @Test
    fun `声明了 Composable 的文件必须用到 Mochi`() {
        val offenders = sourceRoots
            .filter { it.isDirectory }
            .flatMap { root ->
                root.walkTopDown()
                    .filter { it.isFile && it.extension == "kt" }
                    .filter { file -> file.readLines().any { it.contains("@Composable") } }
                    // Glance 跑在 RemoteViews 上，用不了 Mochi 的组件（见上面的说明）
                    .filterNot { file -> file.readLines().any { it.contains("import androidx.glance") } }
                    .filter { file -> file.readLines().none { it.trimStart().startsWith("import ui.feice.mochi") } }
                    .map { it.path }
            }
            .toList()

        assertTrue(
            "这些文件声明了 @Composable 却没用任何 Mochi 组件：\n" + offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }
}