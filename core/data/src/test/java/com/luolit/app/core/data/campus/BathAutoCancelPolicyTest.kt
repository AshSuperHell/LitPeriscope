package com.luolit.app.core.data.campus

import com.luolit.app.core.model.CardTrade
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
    fun `按预约锚点过滤旧流水并区分零笔与一笔`() {
        val anchor = millis(2026, 12, 29, 18, 0, 0)
        val now = millis(2026, 12, 29, 18, 15, 0)
        val oldTrades = listOf(
            trade("开元校区第二浴池", -0.26, "2026-12-29 17:30:00"),
            trade("开元校区第二浴池", -0.50, "2026-12-29 17:45:00"),
        )
        val zeroDecision = BathAutoCancelPolicy.evaluate(oldTrades, anchor, 0L, 5, now, zone)
        assertTrue(zeroDecision is BathAutoCancelPolicy.Decision.WaitingForShower)

        val oneTrades = oldTrades + trade("开元校区第二浴池", 0.0, "2026-12-29 18:05:00")
        val oneDecision = BathAutoCancelPolicy.evaluate(oneTrades, anchor, 0L, 5, now, zone)
        assertTrue(oneDecision is BathAutoCancelPolicy.Decision.WaitingForHairdryer)
        assertEquals(1, oneDecision.matched.size)
    }

    @Test
    fun `出现第二笔无论金额是否为零均进入倒计时且到点取消`() {
        val anchor = millis(2026, 12, 29, 18, 0, 0)
        val t1 = trade("开元校区第二浴池", -0.26, "2026-12-29 18:05:00")
        val t2NonZero = trade("开元校区第二浴池", -0.30, "2026-12-29 18:10:00")
        val t2Zero = trade("开元校区第二浴池", 0.00, "2026-12-29 18:10:00")

        val checkAt1812 = millis(2026, 12, 29, 18, 12, 0)
        val nonZeroDecision = BathAutoCancelPolicy.evaluate(
            listOf(t1, t2NonZero),
            anchor,
            0L,
            5,
            checkAt1812,
            zone,
        )
        assertTrue(nonZeroDecision is BathAutoCancelPolicy.Decision.Countdown)
        assertEquals(
            millis(2026, 12, 29, 18, 15, 0),
            (nonZeroDecision as BathAutoCancelPolicy.Decision.Countdown).deadlineAtMillis,
        )

        val zeroDecision = BathAutoCancelPolicy.evaluate(
            listOf(t1, t2Zero),
            anchor,
            0L,
            5,
            checkAt1812,
            zone,
        )
        assertTrue(zeroDecision is BathAutoCancelPolicy.Decision.Countdown)

        val checkAt1815 = millis(2026, 12, 29, 18, 15, 0)
        val cancelDecision = BathAutoCancelPolicy.evaluate(
            listOf(t1, t2NonZero),
            anchor,
            nonZeroDecision.detectedAtMillis,
            5,
            checkAt1815,
            zone,
        )
        assertTrue(cancelDecision is BathAutoCancelPolicy.Decision.CancelNow)

        //切换为 3 分钟后截止时间随之提前并立即触发取消。
        val shorterDecision = BathAutoCancelPolicy.evaluate(
            emptyList(),
            anchor,
            nonZeroDecision.detectedAtMillis,
            3,
            millis(2026, 12, 29, 18, 13, 0),
            zone,
        )
        assertTrue(shorterDecision is BathAutoCancelPolicy.Decision.CancelNow)
    }

    @Test
    fun `服务端时钟偏快时钳位到当前时刻`() {
        val anchor = millis(2026, 12, 29, 18, 0, 0)
        val now = millis(2026, 12, 29, 18, 10, 0)
        val trades = listOf(
            trade("浴室", 0.0, "2026-12-29 18:05:00"),
            trade("浴室", 0.0, "2026-12-29 18:20:00"),
        )
        val decision = BathAutoCancelPolicy.evaluate(trades, anchor, 0L, 5, now, zone)
        assertTrue(decision is BathAutoCancelPolicy.Decision.Countdown)
        assertEquals(now, (decision as BathAutoCancelPolicy.Decision.Countdown).detectedAtMillis)
        assertEquals(now + 5 * 60_000L, decision.deadlineAtMillis)
    }

    @Test
    fun `超过四小时或过时段自动停止监测而全天时段仅按四小时`() {
        val anchor = millis(2026, 12, 29, 18, 0, 0)
        assertFalse(
            BathAutoCancelPolicy.isMonitorExpired(
                anchor,
                "2026-12-29",
                "00:00",
                "23:59",
                anchor + 3 * 60 * 60_000L,
                zone,
            ),
        )
        assertTrue(
            BathAutoCancelPolicy.isMonitorExpired(
                anchor,
                "2026-12-29",
                "00:00",
                "23:59",
                anchor + BathAutoCancelPolicy.MAX_MONITOR_WINDOW_MS,
                zone,
            ),
        )
        assertTrue(
            BathAutoCancelPolicy.isMonitorExpired(
                anchor,
                "2026-12-29",
                "18:00",
                "18:30",
                millis(2026, 12, 29, 19, 0, 0),
                zone,
            ),
        )
    }

    @Test
    fun `非法倒计时分钟数回退为五分钟`() {
        assertEquals(3, BathAutoCancelPolicy.sanitizeMinutes(3))
        assertEquals(5, BathAutoCancelPolicy.sanitizeMinutes(5))
        assertEquals(10, BathAutoCancelPolicy.sanitizeMinutes(10))
        assertEquals(5, BathAutoCancelPolicy.sanitizeMinutes(0))
        assertEquals(5, BathAutoCancelPolicy.sanitizeMinutes(99))
    }
}
