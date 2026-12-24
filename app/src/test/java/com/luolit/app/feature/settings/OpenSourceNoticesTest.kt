package com.luolit.app.feature.settings

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

//开源许可列表必须与真实依赖对得上。
//列表不能为空、不能有重复名字。
class OpenSourceNoticesTest {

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
