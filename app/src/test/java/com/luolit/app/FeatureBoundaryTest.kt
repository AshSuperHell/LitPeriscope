package com.luolit.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 架构约束：`feature` 是**可独立测试的功能切片**，不允许反向依赖 `app.data`。
 *
 * 为什么这条值得用测试守住：`app.data` 里的东西（`Store`、`CasAutoAuth`、`DeviceLocation`）
 * 都绑着 Android 平台能力，一旦某个 `feature` 顺手 import 了它，这个页面就再也不能在
 * 纯 JVM 单测里跑 —— 而它本来是最该被单测覆盖的那一层。这个约束靠人盯代码是守不住的，
 * 靠一条扫源码的测试才守得住。
 *
 * 允许的依赖：`core:model`（纯数据）、`core:data`（网络与解析）、`core:designsystem`（UI 组件）。
 * 需要存储或平台能力时，由 `ui` 层的 ViewModel 注入一个端口进来。
 */
class FeatureBoundaryTest {

    @Test
    fun `feature 不允许 import app data`() {
        val root = File("src/main/java/com/luolit/app/feature")
        assertTrue("找不到 feature 源码目录：${root.absolutePath}", root.isDirectory)

        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines()
                    .withIndex()
                    .filter { (_, line) -> line.trimStart().startsWith("import com.luolit.app.data") }
                    .map { (i, line) -> "${file.name}:${i + 1}  ${line.trim()}" }
            }
            .toList()

        assertTrue(
            "feature 里出现了 app.data 的 import（会让页面无法纯 JVM 单测）：\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }
}
