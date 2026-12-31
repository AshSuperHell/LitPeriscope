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
    fun `开关关闭或无预约单或已超时时不排闹钟`() {
        val now = 1_000_000_000L
        assertNull(
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = false,
                mode = BathAutoCancelPolicy.Mode.HAIRDRYER_TRADE,
                hasActiveOrder = true,
                anchorAtMillis = now,
                countdownMinutes = 45,
                nowMillis = now,
            ),
        )
        assertNull(
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                mode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                hasActiveOrder = false,
                anchorAtMillis = 0L,
                countdownMinutes = 45,
                nowMillis = now,
            ),
        )
        assertNull(
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                mode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                hasActiveOrder = true,
                anchorAtMillis = now,
                countdownMinutes = 45,
                nowMillis = now,
                stoppedTimeout = true,
            ),
        )
    }

    @Test
    fun `吹风机模式每两分钟轮询且倒计时模式精准排到截止时刻并支持失败重试`() {
        val now = 1_000_000_000L
        assertEquals(
            now + BathAutoCancelPolicy.POLL_INTERVAL_MS,
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                mode = BathAutoCancelPolicy.Mode.HAIRDRYER_TRADE,
                hasActiveOrder = true,
                anchorAtMillis = now - 10 * 60_000L,
                countdownMinutes = 45,
                nowMillis = now,
            ),
        )
        val anchor = now - 10 * 60_000L
        assertEquals(
            anchor + 45 * 60_000L,
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                mode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                hasActiveOrder = true,
                anchorAtMillis = anchor,
                countdownMinutes = 45,
                nowMillis = now,
            ),
        )
        //已过期截止时刻至少延后 1 秒立刻唤醒。
        assertEquals(
            now + 1_000L,
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                mode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                hasActiveOrder = true,
                anchorAtMillis = now - 60 * 60_000L,
                countdownMinutes = 45,
                nowMillis = now,
            ),
        )
        //退订失败待重试时改为 2 分钟间隔。
        assertEquals(
            now + BathAutoCancelPolicy.POLL_INTERVAL_MS,
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                mode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                hasActiveOrder = true,
                anchorAtMillis = now - 60 * 60_000L,
                countdownMinutes = 45,
                nowMillis = now,
                hasPendingRetry = true,
            ),
        )
    }

    @Test
    fun `偏好支持模式与时长读写并在退出会话时重置`() {
        val ctx = RuntimeEnvironment.getApplication()
        val pref = PreferenceStore(ctx)
        pref.resetSessionScoped()
        assertFalse(pref.bathAutoCancelOn)
        assertEquals("hairdryer", pref.bathAutoCancelMode)
        assertEquals(45, pref.bathAutoCancelMinutes)

        pref.bathAutoCancelOn = true
        pref.bathAutoCancelMode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN.key
        pref.bathAutoCancelMinutes = 75
        assertTrue(pref.bathAutoCancelOn)
        assertEquals("countdown", pref.bathAutoCancelMode)
        assertEquals(75, pref.bathAutoCancelMinutes)

        pref.resetSessionScoped()
        assertFalse(pref.bathAutoCancelOn)
        assertEquals("hairdryer", pref.bathAutoCancelMode)
        assertEquals(45, pref.bathAutoCancelMinutes)
    }
}
