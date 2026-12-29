package com.luolit.app.notify

import com.luolit.app.core.data.campus.BathAutoCancelPolicy
import com.luolit.app.core.data.pref.PreferenceStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BathAutoCancelSchedulerTest {

    @Test
    fun `开关关闭或无预约单时不排闹钟`() {
        val now = 1_000_000_000L
        assertNull(
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = false,
                hasActiveOrder = true,
                orderKey = "ORD-1",
                runtimeOrderKey = "ORD-1",
                detectedAtMillis = 0L,
                countdownMinutes = 5,
                nowMillis = now,
            ),
        )
        assertNull(
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                hasActiveOrder = false,
                orderKey = "",
                runtimeOrderKey = "",
                detectedAtMillis = 0L,
                countdownMinutes = 5,
                nowMillis = now,
            ),
        )
    }

    @Test
    fun `等待阶段每两分钟轮询且倒计时阶段精准排到截止时刻`() {
        val now = 1_000_000_000L
        assertEquals(
            now + BathAutoCancelPolicy.POLL_INTERVAL_MS,
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                hasActiveOrder = true,
                orderKey = "ORD-1",
                runtimeOrderKey = "ORD-1",
                detectedAtMillis = 0L,
                countdownMinutes = 5,
                nowMillis = now,
            ),
        )
        val detectedAt = now - 60_000L
        assertEquals(
            detectedAt + 5 * 60_000L,
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                hasActiveOrder = true,
                orderKey = "ORD-1",
                runtimeOrderKey = "ORD-1",
                detectedAtMillis = detectedAt,
                countdownMinutes = 5,
                nowMillis = now,
            ),
        )
        //已过期截止时刻至少延后 1 秒立刻唤醒。
        assertEquals(
            now + 1_000L,
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                hasActiveOrder = true,
                orderKey = "ORD-1",
                runtimeOrderKey = "ORD-1",
                detectedAtMillis = now - 10 * 60_000L,
                countdownMinutes = 5,
                nowMillis = now,
            ),
        )
    }

    @Test
    fun `偏好支持读写并在退出会话时清理`() {
        val ctx = RuntimeEnvironment.getApplication()
        val pref = PreferenceStore(ctx)
        pref.bathAutoCancelOn = true
        pref.bathAutoCancelMinutes = 10
        assertTrue(pref.bathAutoCancelOn)
        assertEquals(10, pref.bathAutoCancelMinutes)

        pref.resetSessionScoped()
        assertFalse(pref.bathAutoCancelOn)
        assertEquals(5, pref.bathAutoCancelMinutes)
    }
}
