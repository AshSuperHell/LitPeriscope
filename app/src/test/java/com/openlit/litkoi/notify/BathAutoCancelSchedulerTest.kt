package com.openlit.litkoi.notify

import com.openlit.litkoi.core.data.campus.BathAutoCancelPolicy
import com.openlit.litkoi.core.data.pref.PreferenceStore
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
                mode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                hasActiveOrder = true,
                anchorAtMillis = now,
                detectedAtMillis = 0L,
                countdownMinutes = 45,
                nowMillis = now,
            ),
        )
        assertNull(
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                mode = BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN,
                hasActiveOrder = false,
                anchorAtMillis = 0L,
                detectedAtMillis = 0L,
                countdownMinutes = 15,
                nowMillis = now,
            ),
        )
        assertNull(
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                mode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                hasActiveOrder = true,
                anchorAtMillis = now,
                detectedAtMillis = 0L,
                countdownMinutes = 45,
                nowMillis = now,
                stoppedTimeout = true,
            ),
        )
    }

    @Test
    fun `预约后与洗完澡后双模式调度及失败重试`() {
        val now = 1_000_000_000L
        val anchor = now - 10 * 60_000L
        assertEquals(
            anchor + 45 * 60_000L,
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                mode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                hasActiveOrder = true,
                anchorAtMillis = anchor,
                detectedAtMillis = 0L,
                countdownMinutes = 45,
                nowMillis = now,
            ),
        )
        //洗完澡模式等待第 1 笔流水时每 2 分钟轮询。
        assertEquals(
            now + BathAutoCancelPolicy.POLL_INTERVAL_MS,
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                mode = BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN,
                hasActiveOrder = true,
                anchorAtMillis = anchor,
                detectedAtMillis = 0L,
                countdownMinutes = 15,
                nowMillis = now,
            ),
        )
        //洗完澡模式检出第 1 笔流水后精准排到截止时刻。
        val detectedAt = now - 3 * 60_000L
        assertEquals(
            detectedAt + 15 * 60_000L,
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                mode = BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN,
                hasActiveOrder = true,
                anchorAtMillis = anchor,
                detectedAtMillis = detectedAt,
                countdownMinutes = 15,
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
                detectedAtMillis = 0L,
                countdownMinutes = 45,
                nowMillis = now,
            ),
        )
        //失败待重试时改为 2 分钟间隔。
        assertEquals(
            now + BathAutoCancelPolicy.POLL_INTERVAL_MS,
            BathAutoCancelScheduler.computeNextTriggerMillis(
                autoCancelOn = true,
                mode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                hasActiveOrder = true,
                anchorAtMillis = now - 60 * 60_000L,
                detectedAtMillis = 0L,
                countdownMinutes = 45,
                nowMillis = now,
                hasPendingRetry = true,
            ),
        )
    }

    @Test
    fun `偏好支持双时长与引导标记并在退出会话时保留已读`() {
        val ctx = RuntimeEnvironment.getApplication()
        val pref = PreferenceStore(ctx)
        pref.resetSessionScoped()
        pref.bathAutoCancelGuideSeen = false
        assertFalse(pref.bathAutoCancelOn)
        assertEquals("countdown", pref.bathAutoCancelMode)
        assertEquals(45, pref.bathAutoCancelMinutes)
        assertEquals(15, pref.bathAutoCancelShowerMinutes)
        assertFalse(pref.bathAutoCancelGuideSeen)

        pref.bathAutoCancelOn = true
        pref.bathAutoCancelMode = BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN.key
        pref.bathAutoCancelMinutes = 60
        pref.bathAutoCancelShowerMinutes = 20
        pref.bathAutoCancelGuideSeen = true
        assertTrue(pref.bathAutoCancelOn)
        assertEquals("shower", pref.bathAutoCancelMode)
        assertEquals(60, pref.bathAutoCancelMinutes)
        assertEquals(20, pref.bathAutoCancelShowerMinutes)
        assertTrue(pref.bathAutoCancelGuideSeen)

        pref.resetSessionScoped()
        assertFalse(pref.bathAutoCancelOn)
        assertEquals("countdown", pref.bathAutoCancelMode)
        assertEquals(45, pref.bathAutoCancelMinutes)
        assertEquals(15, pref.bathAutoCancelShowerMinutes)
        assertTrue(pref.bathAutoCancelGuideSeen)
    }
}
