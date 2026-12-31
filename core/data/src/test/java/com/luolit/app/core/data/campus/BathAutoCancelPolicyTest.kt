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
    fun `模式键解析兼容未知值回退到吹风机模式`() {
        assertEquals(BathAutoCancelPolicy.Mode.HAIRDRYER_TRADE, BathAutoCancelPolicy.Mode.fromKey("hairdryer"))
        assertEquals(BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN, BathAutoCancelPolicy.Mode.fromKey("countdown"))
        assertEquals(BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN, BathAutoCancelPolicy.Mode.fromKey(" countdown "))
        assertEquals(BathAutoCancelPolicy.Mode.HAIRDRYER_TRADE, BathAutoCancelPolicy.Mode.fromKey(""))
        assertEquals(BathAutoCancelPolicy.Mode.HAIRDRYER_TRADE, BathAutoCancelPolicy.Mode.fromKey("unknown"))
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
    fun `按预约锚点过滤旧流水并区分零笔与一笔`() {
        val anchor = millis(2026, 12, 29, 18, 0, 0)
        val oldTrades = listOf(
            trade("开元校区第二浴池", -0.26, "2026-12-29 17:30:00"),
            trade("开元校区第二浴池", -0.50, "2026-12-29 17:45:00"),
        )
        val zeroDecision = BathAutoCancelPolicy.evaluateHairdryer(oldTrades, anchor, zone)
        assertTrue(zeroDecision is BathAutoCancelPolicy.Decision.WaitingForShower)

        val oneTrades = oldTrades + trade("开元校区第二浴池", 0.0, "2026-12-29 18:05:00")
        val oneDecision = BathAutoCancelPolicy.evaluateHairdryer(oneTrades, anchor, zone)
        assertTrue(oneDecision is BathAutoCancelPolicy.Decision.WaitingForHairdryer)
        assertEquals(1, oneDecision.matched.size)
    }

    @Test
    fun `吹风机模式出现第二笔无论金额是否为零均立即取消`() {
        val anchor = millis(2026, 12, 29, 18, 0, 0)
        val t1 = trade("开元校区第二浴池", -0.26, "2026-12-29 18:05:00")
        val t2NonZero = trade("开元校区第二浴池", -0.30, "2026-12-29 18:10:00")
        val t2Zero = trade("开元校区第二浴池", 0.00, "2026-12-29 18:10:00")

        val nonZeroDecision = BathAutoCancelPolicy.evaluateHairdryer(listOf(t1, t2NonZero), anchor, zone)
        assertTrue(nonZeroDecision is BathAutoCancelPolicy.Decision.CancelNow)
        assertEquals(2, nonZeroDecision.matched.size)

        val zeroDecision = BathAutoCancelPolicy.evaluateHairdryer(listOf(t1, t2Zero), anchor, zone)
        assertTrue(zeroDecision is BathAutoCancelPolicy.Decision.CancelNow)
        assertEquals(2, zeroDecision.matched.size)
    }

    @Test
    fun `预约后倒计时模式按锚点与时长判定倒计时和到期取消`() {
        val anchor = millis(2026, 12, 29, 18, 0, 0)
        val before = BathAutoCancelPolicy.evaluateCountdown(
            anchorAtMillis = anchor,
            countdownMinutes = 45,
            nowMillis = millis(2026, 12, 29, 18, 20, 0),
        )
        assertTrue(before is BathAutoCancelPolicy.Decision.Countdown)
        assertEquals(
            millis(2026, 12, 29, 18, 45, 0),
            (before as BathAutoCancelPolicy.Decision.Countdown).deadlineAtMillis,
        )

        val exact = BathAutoCancelPolicy.evaluateCountdown(
            anchorAtMillis = anchor,
            countdownMinutes = 45,
            nowMillis = millis(2026, 12, 29, 18, 45, 0),
        )
        assertTrue(exact is BathAutoCancelPolicy.Decision.CancelNow)

        val custom = BathAutoCancelPolicy.evaluateCountdown(
            anchorAtMillis = anchor,
            countdownMinutes = 12,
            nowMillis = millis(2026, 12, 29, 18, 13, 0),
        )
        assertTrue(custom is BathAutoCancelPolicy.Decision.CancelNow)
    }

    @Test
    fun `双模式超时判断差异`() {
        val anchor = millis(2026, 12, 29, 18, 0, 0)
        assertFalse(
            BathAutoCancelPolicy.isMonitorExpired(
                mode = BathAutoCancelPolicy.Mode.HAIRDRYER_TRADE,
                anchorAtMillis = anchor,
                orderDate = "2026-12-29",
                beginTime = "00:00",
                endTime = "23:59",
                nowMillis = anchor + 3 * 60 * 60_000L,
                zone = zone,
            ),
        )
        assertTrue(
            BathAutoCancelPolicy.isMonitorExpired(
                mode = BathAutoCancelPolicy.Mode.HAIRDRYER_TRADE,
                anchorAtMillis = anchor,
                orderDate = "2026-12-29",
                beginTime = "00:00",
                endTime = "23:59",
                nowMillis = anchor + BathAutoCancelPolicy.MAX_MONITOR_WINDOW_MS,
                zone = zone,
            ),
        )
        assertTrue(
            BathAutoCancelPolicy.isMonitorExpired(
                mode = BathAutoCancelPolicy.Mode.HAIRDRYER_TRADE,
                anchorAtMillis = anchor,
                orderDate = "2026-12-29",
                beginTime = "18:00",
                endTime = "18:30",
                nowMillis = millis(2026, 12, 29, 19, 0, 0),
                zone = zone,
            ),
        )
        //预约后倒计时不被短时段提前截断，且长自定义倒计时会保留 30 分钟容错期。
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
        assertFalse(
            BathAutoCancelPolicy.isMonitorExpired(
                mode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                anchorAtMillis = anchor,
                orderDate = "2026-12-29",
                beginTime = "18:00",
                endTime = "18:30",
                countdownMinutes = 180,
                nowMillis = anchor + BathAutoCancelPolicy.MAX_MONITOR_WINDOW_MS - 60_000L,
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
    fun `倒计时分钟数校验支持预设与自定义边界并回退默认值`() {
        assertEquals(listOf(30, 45, 60, 90), BathAutoCancelPolicy.PRESET_COUNTDOWN_MINUTES)
        assertEquals(1, BathAutoCancelPolicy.sanitizeMinutes(1))
        assertEquals(30, BathAutoCancelPolicy.sanitizeMinutes(30))
        assertEquals(45, BathAutoCancelPolicy.sanitizeMinutes(45))
        assertEquals(180, BathAutoCancelPolicy.sanitizeMinutes(180))
        assertEquals(45, BathAutoCancelPolicy.sanitizeMinutes(0))
        assertEquals(45, BathAutoCancelPolicy.sanitizeMinutes(181))
        assertTrue(BathAutoCancelPolicy.isValidCustomMinutes(1))
        assertTrue(BathAutoCancelPolicy.isValidCustomMinutes(75))
        assertTrue(BathAutoCancelPolicy.isValidCustomMinutes(180))
        assertFalse(BathAutoCancelPolicy.isValidCustomMinutes(null))
        assertFalse(BathAutoCancelPolicy.isValidCustomMinutes(0))
        assertFalse(BathAutoCancelPolicy.isValidCustomMinutes(181))
    }
}
