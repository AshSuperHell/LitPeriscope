package com.openlit.litkoi

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

//app.data 绑定 Android 平台能力，feature 一旦 import 就失去纯 JVM 单测；需要能力时由 ui ViewModel 注入端口。
class FeatureBoundaryTest {

    @Test
    fun `feature 不允许 import app data`() {
        val root = File("src/main/java/com/openlit/litkoi/feature")
        assertTrue("找不到 feature 源码目录：${root.absolutePath}", root.isDirectory)

        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines()
                    .withIndex()
                    .filter { (_, line) -> line.trimStart().startsWith("import com.openlit.litkoi.data") }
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
