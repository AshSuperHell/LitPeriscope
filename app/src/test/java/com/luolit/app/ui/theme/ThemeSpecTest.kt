package com.luolit.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主题解析的单元测试。
 *
 * 这里测的是「模式 + 亮色选择 + 暗色选择 → 最终用哪套」这条纯逻辑，
 * 也就是设置页里那三个控件背后真正生效的规则。
 */
class ThemeSpecTest {

    @Test
    fun `跟随系统时按系统深浅取对应的那套`() {
        val spec = ThemeSpec(mode = ThemeMode.System, light = ThemeId.Latte, dark = ThemeId.Mocha)
        assertEquals(ThemeId.Latte, spec.themeId(systemDark = false))
        assertEquals(ThemeId.Mocha, spec.themeId(systemDark = true))
        assertFalse(spec.isDark(systemDark = false))
        assertTrue(spec.isDark(systemDark = true))
    }

    @Test
    fun `固定深浅时不受系统影响`() {
        val light = ThemeSpec(mode = ThemeMode.Light, light = ThemeId.Everforest, dark = ThemeId.Mocha)
        assertEquals(ThemeId.Everforest, light.themeId(systemDark = true))
        assertFalse(light.isDark(systemDark = true))

        val dark = ThemeSpec(mode = ThemeMode.Dark, light = ThemeId.Latte, dark = ThemeId.Dracula)
        assertEquals(ThemeId.Dracula, dark.themeId(systemDark = false))
        assertTrue(dark.isDark(systemDark = false))
    }

    @Test
    fun `亮色组只有浅色主题暗色组只有深色主题`() {
        assertTrue(ThemeId.lightThemes.isNotEmpty())
        assertTrue(ThemeId.darkThemes.isNotEmpty())
        assertTrue(ThemeId.lightThemes.all { !it.dark })
        assertTrue(ThemeId.darkThemes.all { it.dark })
        // 两组加起来要覆盖全部主题，否则设置页会漏掉某个配色
        assertEquals(ThemeId.entries.size, ThemeId.lightThemes.size + ThemeId.darkThemes.size)
    }

    @Test
    fun `存量的单一主题值能翻译成模式加配色`() {
        // 从没设置过 / 跟随系统
        assertEquals(ThemeSpec(), legacyThemeSpec(null))
        assertEquals(ThemeSpec(), legacyThemeSpec(""))
        assertEquals(ThemeSpec(), legacyThemeSpec("system"))

        // 旧版选过浅色主题 → 固定浅色
        assertEquals(ThemeSpec(mode = ThemeMode.Light, light = ThemeId.Latte), legacyThemeSpec("Latte"))
        assertEquals(
            ThemeSpec(mode = ThemeMode.Light, light = ThemeId.Everforest),
            legacyThemeSpec("Everforest"),
        )

        // 旧版选过深色主题 → 固定深色
        assertEquals(ThemeSpec(mode = ThemeMode.Dark, dark = ThemeId.Mocha), legacyThemeSpec("Mocha"))
        assertEquals(ThemeSpec(mode = ThemeMode.Dark, dark = ThemeId.Dracula), legacyThemeSpec("Dracula"))
    }

    @Test
    fun `无法识别的旧值回落到默认而不是崩`() {
        assertEquals(ThemeSpec(), legacyThemeSpec("樱桃红"))
        assertEquals(ThemeSpec(), legacyThemeSpec("{}"))
    }

    @Test
    fun `读主题时深浅不匹配会落到同组默认值`() {
        // 存档被写脏（比如手动改 SP）时，不能出现「深色主题配浅色文字」
        assertEquals(ThemeId.Latte, ThemeId.ofLight("Mocha"))
        assertEquals(ThemeId.Mocha, ThemeId.ofDark("Everforest"))
        assertEquals(ThemeId.Latte, ThemeId.ofLight(null))
        assertEquals(ThemeId.Mocha, ThemeId.ofDark(""))
    }

    @Test
    fun `说明文案带出当前实际生效的配色`() {
        val spec = ThemeSpec(mode = ThemeMode.System, light = ThemeId.Everforest, dark = ThemeId.Mocha)
        assertTrue(spec.summary(systemDark = true).contains("深色"))
        assertTrue(spec.summary(systemDark = true).contains(ThemeId.Mocha.full))
        assertTrue(spec.summary(systemDark = false).contains(ThemeId.Everforest.full))
    }
}
