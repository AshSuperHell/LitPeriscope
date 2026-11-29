package com.luolit.app.notify

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.data.AuthLog
import com.luolit.app.data.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 低电费告警判定与冷却重置测试，以及后台保活 JobScheduler 调度测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PowerAlertAndKeepAliveTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    @Before
    fun reset() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        store.clearAll()
    }

    @Test
    fun `电费低于10度时触发告警且冷却期内不重复提醒，充值回10度以上后重置`() {
        assertTrue(PowerAlertChecker.isLowPower(9.99))
        assertFalse(PowerAlertChecker.isLowPower(10.0))
        assertFalse(PowerAlertChecker.isLowPower(null))

        val t0 = 1_764_000_000_000L
        assertTrue(PowerAlertChecker.shouldNotify(8.5, enabled = true, lastAlertAt = 0L, nowAt = t0))
        assertFalse(PowerAlertChecker.shouldNotify(8.5, enabled = false, lastAlertAt = 0L, nowAt = t0))
        // 1 小时后仍在 12 小时冷却期内
        assertFalse(
            PowerAlertChecker.shouldNotify(
                kwh = 8.0,
                enabled = true,
                lastAlertAt = t0,
                nowAt = t0 + 3_600_000L,
            ),
        )
        // 12 小时后再次允许提醒
        assertTrue(
            PowerAlertChecker.shouldNotify(
                kwh = 7.2,
                enabled = true,
                lastAlertAt = t0,
                nowAt = t0 + PowerAlertChecker.ALERT_COOLDOWN_MS,
            ),
        )

        // 充值回到 50 度后重置冷却时间戳
        store.powerLowAlertOn = true
        store.powerLowAlertAt = t0
        PowerAlertChecker.evaluateAndNotify(context, store, "50.00", "子衿楼-122", t0 + 1000L)
        assertEquals(0L, store.powerLowAlertAt)
    }

    @Test
    fun `开启与关闭后台保活探针会同步更新 JobScheduler 排程`() {
        AuthLog.attach(context)
        AuthLog.clear()

        store.keepAliveOn = true
        KeepAliveScheduler.sync(context, store)
        assertTrue(KeepAliveScheduler.isScheduled(context))

        store.keepAliveOn = false
        KeepAliveScheduler.sync(context, store)
        assertFalse(KeepAliveScheduler.isScheduled(context))

        val logs = AuthLog.readAll()
        assertTrue(logs.contains("[KeepAlive] scheduled"))
        assertTrue(logs.contains("[KeepAlive] schedule cancelled"))
    }
}
