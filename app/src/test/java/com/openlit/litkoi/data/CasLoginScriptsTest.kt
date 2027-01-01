package com.openlit.litkoi.data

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
        assertTrue(script.contains("var __litkoiToken = \"tok-123\";"))
        assertTrue(script.contains("LitkoiCasBridge.onBlocked(__litkoiToken,"))
        assertTrue(script.contains("LitkoiCasBridge.onSubmitted(__litkoiToken)"))
        assertTrue(script.contains("LitkoiCasBridge.solveSlider(__litkoiToken,"))
        assertFalse(script.contains("LitkoiCasAutoBridge"))
    }

    @Test
    fun `动态码脚本与探测脚本也携带 token`() {
        val submit = CasLoginScripts.buildDynamicCodeScript("123456", "tok-456")
        assertTrue(submit.contains("var __litkoiToken = \"tok-456\";"))
        assertTrue(submit.contains("LitkoiCasBridge.onSubmitted(__litkoiToken)"))
        val probe = CasLoginScripts.buildDynamicCodeProbeScript("tok-789")
        assertTrue(probe.contains("var __litkoiToken = \"tok-789\";"))
    }
}
