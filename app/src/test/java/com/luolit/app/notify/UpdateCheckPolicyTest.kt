package com.luolit.app.notify

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动检查更新的冷却与失败退避规则。
 *
 * - 成功检查后冷却 2 小时，避免回到前台就反复发请求；
 * - 失败（断网/超时/限流）只退避 30 分钟，不锁死一整天。
 */
class UpdateCheckPolicyTest {

    private val baseMs = 1_700_000_000_000L

    @Test
    fun `从未检查过时立即到期`() {
        assertTrue(UpdateCheckPolicy.isDue(lastSuccessAt = 0L, lastFailAt = 0L, nowMs = baseMs))
    }

    @Test
    fun `成功检查 2 小时内冷却，满 2 小时重新到期`() {
        val cooldown = UpdateCheckPolicy.SUCCESS_COOLDOWN_MS
        assertFalse(UpdateCheckPolicy.isDue(baseMs, 0L, baseMs + cooldown - 1))
        assertTrue(UpdateCheckPolicy.isDue(baseMs, 0L, baseMs + cooldown))
    }

    @Test
    fun `失败后仅退避 30 分钟，不锁死一整天`() {
        val backoff = UpdateCheckPolicy.FAIL_BACKOFF_MS
        assertFalse(UpdateCheckPolicy.isDue(0L, baseMs, baseMs + backoff - 1))
        assertTrue(UpdateCheckPolicy.isDue(0L, baseMs, baseMs + backoff))
    }

    @Test
    fun `时钟回拨时不卡死检查`() {
        assertTrue(UpdateCheckPolicy.isDue(baseMs, 0L, baseMs - 10_000L))
        assertTrue(UpdateCheckPolicy.isDue(0L, baseMs, baseMs - 10_000L))
    }
}
