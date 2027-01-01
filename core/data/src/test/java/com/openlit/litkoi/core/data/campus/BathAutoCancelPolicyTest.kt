package com.openlit.litkoi.core.data.campus

import com.openlit.litkoi.core.model.CardTrade
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BathAutoCancelPolicyTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute, second).atZone(zone).toInstant().toEpochMilli()

    private fun trade(merchant: String, amount: Double, time: String) = CardTrade(
        merchant = merchant,
        amount = amount,
        amountText = "%.2f".format(amount),
        time = time,
    )

    @Test
    fun `模式键解析默认与旧值均回退为预约后倒计时`() {
        assertEquals(BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN, BathAutoCancelPolicy.Mode.fromKey("countdown"))
        assertEquals(BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN, BathAutoCancelPolicy.Mode.fromKey("shower"))
        assertEquals(BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN, BathAutoCancelPolicy.Mode.fromKey(" shower "))
        assertEquals(BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN, BathAutoCancelPolicy.Mode.fromKey("hairdryer"))
        assertEquals(BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN, BathAutoCancelPolicy.Mode.fromKey(""))
        assertEquals(BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN, BathAutoCancelPolicy.Mode.fromKey("unknown"))
    }

    @Test
    fun `仅匹配四个关键词且排除充值与非浴室商户`() {
        assertTrue(BathAutoCancelPolicy.isBathTrade(trade("开元校区男浴", -0.26, "2026-12-29 18:10:00")))
        assertTrue(BathAutoCancelPolicy.isBathTrade(trade("女浴", 0.0, "2026-12-29 18:10:00")))
        assertTrue(BathAutoCancelPolicy.isBathTrade(trade("第一浴室吹风机", -0.5, "2026-12-29 18:10:00")))
        assertTrue(BathAutoCancelPolicy.isBathTrade(trade("开元校区第二浴池", 0.0, "2026-12-29 18:10:00")))

        assertFalse(BathAutoCancelPolicy.isBathTrade(trade("子衿二楼", -13.0, "2026-12-29 18:10:00")))
        assertFalse(BathAutoCancelPolicy.isBathTrade(trade("开元校区第二浴池", 5.0, "2026-12-29 18:10:00")))
        assertFalse(BathAutoCancelPolicy.isBathTrade(trade("水控开水房", -0.1, "2026-12-29 18:10:00")))
    }

    @Test
    fun `时间解析支持带时分秒与斜杠并拒绝纯日期`() {
        assertEquals(
            millis(2026, 12, 29, 18, 10, 25),
            BathAutoCancelPolicy.parseServerDateTimeMillis("2026-12-29 18:10:25", zone),
        )
        assertEquals(
            millis(2026, 12, 29, 18, 10, 0),
            BathAutoCancelPolicy.parseServerDateTimeMillis("2026/12/29T18:10", zone),
        )
        assertNull(BathAutoCancelPolicy.parseServerDateTimeMillis("2026-12-29", zone))
        val fallback = millis(2026, 12, 29, 17, 0, 0)
        assertEquals(fallback, BathAutoCancelPolicy.resolveAnchorMillis("2026-12-29", fallback, zone))
    }

    @Test
    fun `洗完澡模式无新流水等待并检出第一笔即开始倒计时`() {
        val anchor = millis(2026, 12, 29, 18, 0, 0)
        val now = millis(2026, 12, 29, 18, 12, 0)
        val oldTrades = listOf(
            trade("开元校区第二浴池", -0.26, "2026-12-29 17:30:00"),
        )
        val waiting = BathAutoCancelPolicy.evaluateShower(oldTrades, anchor, 15, now, zone)
        assertTrue(waiting is BathAutoCancelPolicy.Decision.WaitingForShower)

        val showerTrades = oldTrades + trade("开元校区第二浴池", -0.50, "2026-12-29 18:10:00")
        val countdown = BathAutoCancelPolicy.evaluateShower(showerTrades, anchor, 15, now, zone)
        assertTrue(countdown is BathAutoCancelPolicy.Decision.Countdown)
        val c = countdown as BathAutoCancelPolicy.Decision.Countdown
        assertEquals(millis(2026, 12, 29, 18, 10, 0), c.detectedAtMillis)
        assertEquals(millis(2026, 12, 29, 18, 25, 0), c.deadlineAtMillis)
        assertEquals(1, c.matched.size)

        val cancelNow = BathAutoCancelPolicy.evaluateShower(
            showerTrades,
            anchor,
            15,
            millis(2026, 12, 29, 18, 25, 0),
            zone,
        )
        assertTrue(cancelNow is BathAutoCancelPolicy.Decision.CancelNow)
    }

    @Test
    fun `洗完澡模式服务端时钟超前本机时钳位到当前时刻`() {
        val anchor = millis(2026, 12, 29, 18, 0, 0)
        val now = millis(2026, 12, 29, 18, 10, 0)
        val futureTrade = listOf(trade("浴室", -0.30, "2026-12-29 18:20:00"))
        val decision = BathAutoCancelPolicy.evaluateShower(futureTrade, anchor, 15, now, zone)
        assertTrue(decision is BathAutoCancelPolicy.Decision.Countdown)
        val c = decision as BathAutoCancelPolicy.Decision.Countdown
        assertEquals(now, c.detectedAtMillis)
        assertEquals(now + 15 * 60_000L, c.deadlineAtMillis)
    }

    @Test
    fun `预约后倒计时模式按锚点与时长判定倒计时和到期取消`() {
        val anchor = millis(2026, 12, 29, 18, 0, 0)
        val before = BathAutoCancelPolicy.evaluateCountdown(
            baseAtMillis = anchor,
            countdownMinutes = 45,
            nowMillis = millis(2026, 12, 29, 18, 20, 0),
        )
        assertTrue(before is BathAutoCancelPolicy.Decision.Countdown)
        assertEquals(
            millis(2026, 12, 29, 18, 45, 0),
            (before as BathAutoCancelPolicy.Decision.Countdown).deadlineAtMillis,
        )

        val exact = BathAutoCancelPolicy.evaluateCountdown(
            baseAtMillis = anchor,
            countdownMinutes = 45,
            nowMillis = millis(2026, 12, 29, 18, 45, 0),
        )
        assertTrue(exact is BathAutoCancelPolicy.Decision.CancelNow)

        val custom = BathAutoCancelPolicy.evaluateCountdown(
            baseAtMillis = anchor,
            countdownMinutes = 12,
            nowMillis = millis(2026, 12, 29, 18, 13, 0),
        )
        assertTrue(custom is BathAutoCancelPolicy.Decision.CancelNow)
    }

    @Test
    fun `双模式超时判断差异含洗完澡已触发倒计时不被短时段截断`() {
        val anchor = millis(2026, 12, 29, 18, 0, 0)
        assertFalse(
            BathAutoCancelPolicy.isMonitorExpired(
                mode = BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN,
                anchorAtMillis = anchor,
                existingDetectedAtMillis = 0L,
                orderDate = "2026-12-29",
                beginTime = "00:00",
                endTime = "23:59",
                nowMillis = anchor + 3 * 60 * 60_000L,
                zone = zone,
            ),
        )
        assertTrue(
            BathAutoCancelPolicy.isMonitorExpired(
                mode = BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN,
                anchorAtMillis = anchor,
                existingDetectedAtMillis = 0L,
                orderDate = "2026-12-29",
                beginTime = "00:00",
                endTime = "23:59",
                nowMillis = anchor + BathAutoCancelPolicy.MAX_MONITOR_WINDOW_MS,
                zone = zone,
            ),
        )
        assertTrue(
            BathAutoCancelPolicy.isMonitorExpired(
                mode = BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN,
                anchorAtMillis = anchor,
                existingDetectedAtMillis = 0L,
                orderDate = "2026-12-29",
                beginTime = "18:00",
                endTime = "18:30",
                nowMillis = millis(2026, 12, 29, 19, 0, 0),
                zone = zone,
            ),
        )
        //洗完澡模式已检出第 1 笔进入倒计时后不被短时段提前截断。
        assertFalse(
            BathAutoCancelPolicy.isMonitorExpired(
                mode = BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN,
                anchorAtMillis = anchor,
                existingDetectedAtMillis = millis(2026, 12, 29, 18, 25, 0),
                orderDate = "2026-12-29",
                beginTime = "18:00",
                endTime = "18:30",
                countdownMinutes = 60,
                nowMillis = millis(2026, 12, 29, 19, 20, 0),
                zone = zone,
            ),
        )
        assertFalse(
            BathAutoCancelPolicy.isMonitorExpired(
                mode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                anchorAtMillis = anchor,
                orderDate = "2026-12-29",
                beginTime = "18:00",
                endTime = "18:30",
                countdownMinutes = 90,
                nowMillis = millis(2026, 12, 29, 19, 20, 0),
                zone = zone,
            ),
        )
        assertTrue(
            BathAutoCancelPolicy.isMonitorExpired(
                mode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                anchorAtMillis = anchor,
                orderDate = "2026-12-29",
                beginTime = "18:00",
                endTime = "18:30",
                countdownMinutes = 180,
                nowMillis = anchor + BathAutoCancelPolicy.MAX_MONITOR_WINDOW_MS,
                zone = zone,
            ),
        )
    }

    @Test
    fun `双模式预设与自定义边界及默认值回退`() {
        assertEquals(listOf(30, 45, 60, 90), BathAutoCancelPolicy.presetMinutesFor(BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN))
        assertEquals(listOf(10, 15, 20, 30), BathAutoCancelPolicy.presetMinutesFor(BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN))
        assertEquals(45, BathAutoCancelPolicy.sanitizeMinutes(0, BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN))
        assertEquals(15, BathAutoCancelPolicy.sanitizeMinutes(0, BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN))
        assertEquals(15, BathAutoCancelPolicy.sanitizeMinutes(181, BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN))
        assertEquals(1, BathAutoCancelPolicy.sanitizeMinutes(1, BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN))
        assertEquals(180, BathAutoCancelPolicy.sanitizeMinutes(180, BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN))
        assertTrue(BathAutoCancelPolicy.isValidCustomMinutes(1))
        assertTrue(BathAutoCancelPolicy.isValidCustomMinutes(75))
        assertTrue(BathAutoCancelPolicy.isValidCustomMinutes(180))
        assertFalse(BathAutoCancelPolicy.isValidCustomMinutes(null))
        assertFalse(BathAutoCancelPolicy.isValidCustomMinutes(0))
        assertFalse(BathAutoCancelPolicy.isValidCustomMinutes(181))
    }
}
