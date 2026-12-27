package com.luolit.app.notify

import android.app.AlarmManager
import android.app.job.JobScheduler
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.jw.JwAuth
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.CasSso
import com.luolit.app.data.Store
import com.luolit.app.data.edu.EduAutoLogin
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * 低电费告警判定与冷却重置测试，以及后台保活 AlarmManager 调度与并发锁测试。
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
    fun `教务密码错误熔断后不会再次提交直到手动恢复`() = runBlocking {
        val credentials = SecretStore.Credentials("student", "sample")
        var attempts = 0
        val login: suspend (SecretStore.Credentials) -> JwAuth.Session = {
            attempts++
            throw ApiException(false, "学号或密码错误", credentialsRejected = true)
        }
        val failure = runCatching { EduAutoLogin.attempt(store, { true }, credentials, login) }.exceptionOrNull()
        assertTrue(failure is ApiException)
        assertFalse(EduAutoLogin.canAttempt(Store(context), System.currentTimeMillis() + 24 * 60 * 60_000L))
        EduAutoLogin.attempt(Store(context), { true }, credentials, login)
        assertEquals(1, attempts)
        EduAutoLogin.clear(store)
        assertTrue(EduAutoLogin.canAttempt(Store(context)))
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
        store.preference.powerLowAlertOn = true
        store.preference.powerLowAlertAt = t0
        PowerAlertChecker.evaluateAndNotify(context, store, "50.00", "子衿楼-122", t0 + 1000L)
        assertEquals(0L, store.preference.powerLowAlertAt)
    }

    @Test
    fun `开启与关闭后台保活探针会同步更新 AlarmManager 与看门狗排程且能检测过期重建`() {
        AuthLog.attach(context)
        AuthLog.clear()

        val shadowAm = Shadows.shadowOf(context.getSystemService(AlarmManager::class.java))
        val jobScheduler = context.getSystemService(JobScheduler::class.java)!!
        store.preference.keepAliveOn = true
        KeepAliveScheduler.sync(context, store)
        assertTrue(KeepAliveScheduler.isScheduled(context))
        assertTrue(KeepAliveScheduler.isWatchdogScheduled(context))
        assertTrue(jobScheduler.allPendingJobs.any { it.id == KeepAliveScheduler.WATCHDOG_JOB_ID })
        val firstTrigger = store.preference.keepAliveNextAt
        assertTrue(firstTrigger > System.currentTimeMillis())
        assertEquals(1, shadowAm.scheduledAlarms.size)
        assertFalse(KeepAliveScheduler.isAlarmStale(context, store))

        // 未到期前重复 sync 不重置下一次触发时间
        KeepAliveScheduler.sync(context, store)
        assertEquals(firstTrigger, store.preference.keepAliveNextAt)

        // 模拟闹钟计划已过期超过宽限期：isAlarmStale 返回 true 且 sync 会立即重排
        store.preference.keepAliveNextAt = System.currentTimeMillis() - 120_000L
        assertTrue(KeepAliveScheduler.isAlarmStale(context, store))
        KeepAliveScheduler.sync(context, store)
        assertTrue(store.preference.keepAliveNextAt > System.currentTimeMillis())

        // scheduleNext 强制排下一轮
        KeepAliveScheduler.scheduleNext(context, store)
        assertTrue(store.preference.keepAliveNextAt >= firstTrigger)

        store.preference.keepAliveOn = false
        KeepAliveScheduler.sync(context, store)
        assertFalse(KeepAliveScheduler.isScheduled(context))
        assertFalse(KeepAliveScheduler.isWatchdogScheduled(context))
        assertEquals(0L, store.preference.keepAliveNextAt)

        val logs = AuthLog.readAll()
        assertTrue(logs.contains("[KeepAlive] scheduled"))
        assertTrue(logs.contains("[KeepAlive] watchdog scheduled"))
        assertTrue(logs.contains("[KeepAlive] schedule cancelled"))
    }

    @Test
    fun `同一路径下的续签锁串行执行`() = runBlocking {
        val events = mutableListOf<String>()
        val first = async {
            CasSso.withCardRenewLock {
                events.add("enter-1")
                delay(40)
                events.add("exit-1")
            }
        }
        val second = async {
            CasSso.withCardRenewLock {
                events.add("enter-2")
                events.add("exit-2")
            }
        }
        first.await()
        second.await()
        assertEquals(listOf("enter-1", "exit-1", "enter-2", "exit-2"), events)
    }
}
