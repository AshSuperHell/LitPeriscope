package com.luolit.app.core.data.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import com.luolit.app.core.data.campus.ZhydService
import com.luolit.app.core.data.campus.PowerForecast
import com.luolit.app.core.data.campus.PowerSample

class PowerForecastTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val dayMs = 86_400_000L

    @Test
    fun `样本不足一天时不硬算耗尽日期`() {
        val base = 1_764_000_000_000L
        val samples = listOf(
            PowerSample(base, 50.0, room = "A101"),
            PowerSample(base + 6 * 3_600_000L, 48.5, room = "A101"),
        )
        val est = PowerForecast.estimate(samples, 48.5, nowAt = base + 6 * 3_600_000L, zone = zone)
        assertNull(est.daysLeft)
        assertTrue(est.summary.contains("24h"))
    }

    @Test
    fun `过滤充值跳升段并按实际耗电天均估算`() {
        val t0 = 1_764_000_000_000L
        // 第0→1天：50 → 47 (-3度)；充值跳回 100；第2→4天：100 → 94 (-6度，共3天消耗9度 = 日均3.0度)
        val samples = listOf(
            PowerSample(t0, 50.0, room = "A101"),
            PowerSample(t0 + dayMs, 47.0, room = "A101"),
            PowerSample(t0 + 2 * dayMs, 100.0, room = "A101"),
            PowerSample(t0 + 4 * dayMs, 94.0, room = "A101"),
        )
        val est = PowerForecast.estimate(samples, 30.0, nowAt = t0 + 4 * dayMs, zone = zone)
        assertEquals(3.0, est.dailyKwh!!, 0.05)
        assertEquals(10, est.daysLeft)
        assertNotNull(est.depleteDate)
        assertTrue(est.summary.contains("3.0 度"))
    }

    @Test
    fun `充值金额按当前电价推算预计可用时间`() {
        val t0 = LocalDateTime.of(2026, 12, 20, 10, 0).atZone(zone).toInstant().toEpochMilli()
        val est = PowerForecast.estimateAfterRecharge(
            currentKwh = 50.0,
            currentMoney = 28.0,
            dailyKwh = 2.5,
            rechargeYuan = 50.0,
            nowAt = t0,
            zone = zone,
        )
        // 电价 0.56 元/度：充值后 50 + 50/0.56 = 139.29 度，按 2.5 度/天约 56 天
        assertNotNull(est)
        assertEquals(56, est!!.daysLeft)
        assertTrue(est.summary.contains("预计用到"))
        assertTrue(est.summary.contains("56 天"))
    }

    @Test
    fun `充值预测缺少日均或读数时不硬算`() {
        val t0 = LocalDateTime.of(2026, 12, 20, 10, 0).atZone(zone).toInstant().toEpochMilli()
        assertNull(PowerForecast.estimateAfterRecharge(50.0, 28.0, null, 50.0, t0, zone))
        assertNull(PowerForecast.estimateAfterRecharge(50.0, 28.0, 0.0, 50.0, t0, zone))
        assertNull(PowerForecast.estimateAfterRecharge(null, 28.0, 2.5, 50.0, t0, zone))
        assertNull(PowerForecast.estimateAfterRecharge(50.0, 28.0, 2.5, 0.0, t0, zone))
    }

    @Test
    fun `更换宿舍房间后清掉旧房间历史`() {
        val t0 = 1_764_000_000_000L
        val old = listOf(PowerSample(t0, 50.0, room = "A101"))
        val next = PowerForecast.appendSample(old, PowerSample(t0 + dayMs, 80.0, room = "B202"))
        assertEquals(1, next.size)
        assertEquals("B202", next.first().room)
    }

    @Test
    fun `优先使用 ydmx 每日明细均值估算可用天数`() {
        val t0 = 1_764_000_000_000L
        val daily = listOf(
            ZhydService.DailyUsage("2026-11-26", 4.0),
            ZhydService.DailyUsage("2026-11-25", 6.0),
        )
        val est = PowerForecast.estimateBest(daily, emptyList(), currentKwh = 50.0, nowAt = t0, zone = zone)
        assertEquals(5.0, est.dailyKwh!!, 0.05)
        assertEquals(10, est.daysLeft)
        assertTrue(est.summary.contains("5.0 度"))
    }

    @Test
    fun `当天已拉到昨日结算明细后不再重复请求`() {
        val daily = listOf(ZhydService.DailyUsage("2026-11-28", 4.5))
        val tMorning = LocalDateTime.of(2026, 11, 29, 8, 0).atZone(zone).toInstant().toEpochMilli()
        val tNoon = LocalDateTime.of(2026, 11, 29, 12, 30).atZone(zone).toInstant().toEpochMilli()
        assertFalse(
            PowerForecast.shouldFetchDaily(
                cached = daily,
                cachedRoom = "子衿楼-122",
                cachedAt = tMorning,
                currentRoom = "子衿楼-122",
                nowAt = tNoon,
                zone = zone,
            ),
        )
        // 换房间时立即重拉
        assertTrue(
            PowerForecast.shouldFetchDaily(
                cached = daily,
                cachedRoom = "子衿楼-122",
                cachedAt = tMorning,
                currentRoom = "子衿楼-220",
                nowAt = tNoon,
                zone = zone,
            ),
        )
    }

    @Test
    fun `零点刚过未结算时拉过一次，稍后仍可补拉但不会高频连刷`() {
        val stale = listOf(ZhydService.DailyUsage("2026-11-27", 4.5))
        val t0002 = LocalDateTime.of(2026, 11, 29, 0, 2).atZone(zone).toInstant().toEpochMilli()
        val t0005 = LocalDateTime.of(2026, 11, 29, 0, 5).atZone(zone).toInstant().toEpochMilli()
        val t0800 = LocalDateTime.of(2026, 11, 29, 8, 0).atZone(zone).toInstant().toEpochMilli()

        assertFalse(PowerForecast.shouldFetchDaily(stale, "122", t0002, "122", nowAt = t0005, zone = zone))
        assertTrue(PowerForecast.shouldFetchDaily(stale, "122", t0002, "122", nowAt = t0800, zone = zone))
    }
}
