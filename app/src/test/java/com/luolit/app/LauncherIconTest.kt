package com.luolit.app

import com.luolit.app.model.LauncherIcon
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图标切换只能靠 manifest 里的 `activity-alias`。
 *
 * 代码里的 [LauncherIcon.alias] 和 manifest 是两处手写的字符串：对不上时
 * `setComponentEnabledSetting` 会抛 `NameNotFoundException`，而且只在用户点下选项时炸。
 * 这条测试就是钉住这两处别走散。
 */
class LauncherIconTest {

    private val manifest = File("src/main/AndroidManifest.xml")

    @Test
    fun `每个图标别名都存在且指向 MainActivity`() {
        assertTrue("找不到 AndroidManifest.xml", manifest.isFile)
        val text = manifest.readText()
        LauncherIcon.entries.forEach { icon ->
            assertTrue(
                "缺少 activity-alias .${icon.alias}",
                text.contains("android:name=\".${icon.alias}\""),
            )
        }
        assertEquals(
            "图标别名必须都指向 .MainActivity",
            LauncherIcon.entries.size,
            Regex("android:targetActivity=\"\\.MainActivity\"").findAll(text).count(),
        )
    }

    @Test
    fun `默认只启用新版一个别名`() {
        val text = manifest.readText()
        val enabled = Regex("android:name=\"\\.(Icon\\w+)\"[^>]*android:enabled=\"true\"")
            .findAll(text)
            .map { it.groupValues[1] }
            .toList()
        assertEquals(listOf(LauncherIcon.Default.alias), enabled)
    }
}
