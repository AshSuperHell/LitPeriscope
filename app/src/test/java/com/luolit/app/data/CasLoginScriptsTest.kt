package com.luolit.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CasLoginScriptsTest {

    @Test
    fun `填表脚本注入桥 token 且所有桥调用都携带`() {
        val script = CasLoginScripts.buildCasScript("2024001", "pw", false, "tok-123")
        assertTrue(script.contains("var __luolitToken = \"tok-123\";"))
        assertTrue(script.contains("LuolitCasBridge.onBlocked(__luolitToken,"))
        assertTrue(script.contains("LuolitCasBridge.onSubmitted(__luolitToken)"))
        assertTrue(script.contains("LuolitCasBridge.solveSlider(__luolitToken,"))
        assertFalse(script.contains("LuolitCasAutoBridge"))
    }

    @Test
    fun `动态码脚本与探测脚本也携带 token`() {
        val submit = CasLoginScripts.buildDynamicCodeScript("123456", "tok-456")
        assertTrue(submit.contains("var __luolitToken = \"tok-456\";"))
        assertTrue(submit.contains("LuolitCasBridge.onSubmitted(__luolitToken)"))
        val probe = CasLoginScripts.buildDynamicCodeProbeScript("tok-789")
        assertTrue(probe.contains("var __luolitToken = \"tok-789\";"))
    }
}
