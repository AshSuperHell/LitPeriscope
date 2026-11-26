package com.luolit.app.ui.theme

import com.luolit.app.ui.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * M3 Expressive / Neo 主题解析与色板兜底测试。
 */
class ThemeSpecTest {

    @Test
    fun `ThemeMode 与 UiStyle 容错解析`() {
        assertEquals(ThemeMode.Dark, ThemeMode.of("dark"))
        assertEquals(ThemeMode.System, ThemeMode.of("System"))
        assertEquals(ThemeMode.Light, ThemeMode.of("unknown"))

        assertEquals(UiStyle.Neo, UiStyle.of("neo"))
        assertEquals(UiStyle.M3E, UiStyle.of("m3e"))
        assertEquals(UiStyle.M3E, UiStyle.of(null))
    }

    @Test
    fun `SeedPreset 未知标识回落为 GoogleBlue`() {
        assertEquals(SeedPreset.LitTeal, SeedPreset.of("LitTeal"))
        assertEquals(SeedPreset.GoogleBlue, SeedPreset.of("invalid"))
        assertEquals(SeedPreset.GoogleBlue, SeedPreset.of(null))
    }

    @Test
    fun `MonetPalette 支持深浅色与 AMOLED 纯黑背景`() {
        val light = MonetPalette.resolve(
            context = null,
            dark = false,
            uiStyle = UiStyle.M3E,
            dynamicColor = false,
            seedId = SeedPreset.GoogleBlue.id,
            amoled = false,
        )
        val dark = MonetPalette.resolve(
            context = null,
            dark = true,
            uiStyle = UiStyle.M3E,
            dynamicColor = false,
            seedId = SeedPreset.GoogleBlue.id,
            amoled = false,
        )
        val amoled = MonetPalette.resolve(
            context = null,
            dark = true,
            uiStyle = UiStyle.M3E,
            dynamicColor = false,
            seedId = SeedPreset.GoogleBlue.id,
            amoled = true,
        )

        assertNotEquals(light.bg, dark.bg)
        assertEquals("#000000", amoled.bg)
    }
}
