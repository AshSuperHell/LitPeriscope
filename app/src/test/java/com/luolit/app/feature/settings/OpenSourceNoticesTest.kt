package com.luolit.app.feature.settings

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 开源许可列表必须与真实依赖对得上。
 *
 * 这份列表是手写的（见 `OpenSourceNotices.kt` 的注释：不引扫描插件）。手写的代价是
 * 会漂移：删了一个库、列表里还留着，或者抄错名字。所以这里做两件事：
 *
 *  1. 列表里每一项都要在 `gradle/libs.versions.toml` 或构建脚本里找得到痕迹；
 *  2. 列表不能为空、不能有重复名字。
 *
 * 反过来（依赖里有、列表里漏了）不强制：传递依赖成百上千，全列出来对用户没有意义。
 */
class OpenSourceNoticesTest {

    /** 单测的工作目录是模块目录（`app/`），所以根目录是它的上一层。 */
    private val root = File("..").canonicalFile

    private fun buildFiles(): String {
        val toml = File(root, "gradle/libs.versions.toml")
        val appGradle = File(root, "app/build.gradle.kts")
        val coreGradle = File(root, "core/data/build.gradle.kts")
        return listOf(toml, appGradle, coreGradle)
            .filter { it.isFile }
            .joinToString("\n") { it.readText() }
    }

    @Test
    fun `列表不为空且没有重复`() {
        assertTrue("致谢列表不能是空的", OPEN_SOURCE_LIBRARIES.isNotEmpty())
        val names = OPEN_SOURCE_LIBRARIES.map { it.name }
        assertTrue("同一个库不要写两遍：$names", names.size == names.distinct().size)
    }

    @Test
    fun `每一项都写了许可证与用途`() {
        OPEN_SOURCE_LIBRARIES.forEach { library ->
            assertTrue("${library.name} 没写许可证", library.license.isNotBlank())
            assertTrue("${library.name} 没写用途", library.role.isNotBlank())
            assertTrue("${library.name} 没写地址", library.url.startsWith("https://"))
        }
    }

    @Test
    fun `列表里的库都在真实依赖里`() {
        val text = buildFiles().lowercase()
        // 名字与依赖坐标不是一一对应（Mochi Compose → mochi-compose，JUnit 4 → junit），
        // 所以按关键词匹配，而不是要求全等。
        val keywords = mapOf(
            "Mochi Compose" to "mochi",
            "Jetpack Compose" to "compose",
            "Glance AppWidget" to "glance",
            "AndroidX" to "androidx",
            "Kotlin & kotlinx.coroutines" to "coroutines",
            "kotlinx.serialization" to "serialization",
            "kotlinx.collections.immutable" to "immutable",
            "OkHttp" to "okhttp",
            "ONNX Runtime" to "onnxruntime",
            "Robolectric" to "robolectric",
            "JUnit 4" to "junit",
        )
        keywords.forEach { (name, keyword) ->
            assertTrue(
                "$name 在许可列表里，但依赖里找不到「$keyword」—— 库已经删了就把这一项也删掉",
                text.contains(keyword),
            )
        }
    }
}
