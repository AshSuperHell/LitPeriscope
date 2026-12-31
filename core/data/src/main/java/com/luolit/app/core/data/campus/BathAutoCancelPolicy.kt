package com.luolit.app.core.data.campus

import com.luolit.app.core.model.CardTrade
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object BathAutoCancelPolicy {

    enum class Mode(val key: String, val label: String) {
        HAIRDRYER_TRADE("hairdryer", "用完吹风机立即取消"),
        ORDER_COUNTDOWN("countdown", "预约后倒计时取消"),
        ;

        companion object {
            fun fromKey(raw: String): Mode =
                entries.firstOrNull { it.key == raw.trim() } ?: HAIRDRYER_TRADE
        }
    }

    val MERCHANT_KEYWORDS = listOf("男浴", "女浴", "浴室", "浴池")
    val PRESET_COUNTDOWN_MINUTES = listOf(30, 45, 60, 90)
    const val DEFAULT_COUNTDOWN_MINUTES = 45
    const val MIN_COUNTDOWN_MINUTES = 1
    const val MAX_COUNTDOWN_MINUTES = 180
    const val POLL_INTERVAL_MS = 2 * 60_000L
    const val ANCHOR_GRACE_MS = 30_000L
    const val MAX_MONITOR_WINDOW_MS = 4 * 60 * 60_000L
    const val SLOT_END_GRACE_MS = 30 * 60_000L

    private val DT_SECONDS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val DT_MINUTES_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    sealed interface Decision {
        val matched: List<CardTrade>

        data class WaitingForShower(override val matched: List<CardTrade>) : Decision
        data class WaitingForHairdryer(override val matched: List<CardTrade>) : Decision
        data class Countdown(
            val deadlineAtMillis: Long,
            override val matched: List<CardTrade> = emptyList(),
        ) : Decision
        data class CancelNow(
            override val matched: List<CardTrade> = emptyList(),
            val deadlineAtMillis: Long = 0L,
        ) : Decision
    }

    fun sanitizeMinutes(minutes: Int): Int =
        if (minutes in MIN_COUNTDOWN_MINUTES..MAX_COUNTDOWN_MINUTES) minutes else DEFAULT_COUNTDOWN_MINUTES

    fun isValidCustomMinutes(minutes: Int?): Boolean =
        minutes != null && minutes in MIN_COUNTDOWN_MINUTES..MAX_COUNTDOWN_MINUTES

    fun isBathTrade(trade: CardTrade): Boolean =
        !trade.isIncome && MERCHANT_KEYWORDS.any { trade.merchant.contains(it) }

    //仅解析包含时分的时间串，纯日期返回 null 以避免锚点误落到当天 00:00。
    fun parseServerDateTimeMillis(
        raw: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        val cleaned = raw.trim()
            .replace('/', '-')
            .replace('T', ' ')
            .substringBefore('.')
        if (!cleaned.contains(' ') || !cleaned.contains(':')) return null
        val ldt = runCatching { LocalDateTime.parse(cleaned, DT_SECONDS_FMT) }.getOrNull()
            ?: runCatching { LocalDateTime.parse(cleaned, DT_MINUTES_FMT) }.getOrNull()
            ?: return null
        return ldt.atZone(zone).toInstant().toEpochMilli()
    }

    fun resolveAnchorMillis(
        orderDateTime: String,
        fallbackNowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long = parseServerDateTimeMillis(orderDateTime, zone) ?: fallbackNowMillis

    fun deadlineMillis(anchorAtMillis: Long, countdownMinutes: Int): Long =
        anchorAtMillis + sanitizeMinutes(countdownMinutes) * 60_000L

    fun isMonitorExpired(
        mode: Mode,
        anchorAtMillis: Long,
        orderDate: String,
        beginTime: String,
        endTime: String,
        countdownMinutes: Int = DEFAULT_COUNTDOWN_MINUTES,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (mode == Mode.ORDER_COUNTDOWN) {
            if (anchorAtMillis <= 0L) return false
            val maxDeadline = maxOf(
                anchorAtMillis + MAX_MONITOR_WINDOW_MS,
                deadlineMillis(anchorAtMillis, countdownMinutes) + SLOT_END_GRACE_MS,
            )
            return nowMillis >= maxDeadline
        }
        if (anchorAtMillis > 0L && nowMillis - anchorAtMillis >= MAX_MONITOR_WINDOW_MS) {
            return true
        }
        val day = BathService.parseOrderDate(orderDate) ?: return false
        val endMin = BathService.parseClockMinutes(endTime) ?: return false
        val beginMin = BathService.parseClockMinutes(beginTime) ?: 0
        if (beginMin == 0 && endMin >= 23 * 60 + 59) return false
        val endDay = if (endMin < beginMin) day.plusDays(1) else day
        val endLocalTime = LocalTime.of(endMin / 60, endMin % 60)
        val slotEndMillis = endDay.atTime(endLocalTime).atZone(zone).toInstant().toEpochMilli()
        return nowMillis >= slotEndMillis + SLOT_END_GRACE_MS
    }

    fun evaluateHairdryer(
        trades: List<CardTrade>,
        anchorAtMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Decision {
        val seen = HashSet<Triple<String, String, String>>()
        val matchedWithTime = ArrayList<Pair<Long, CardTrade>>()
        val cutoff = anchorAtMillis - ANCHOR_GRACE_MS
        for (trade in trades) {
            if (!isBathTrade(trade)) continue
            val ts = parseServerDateTimeMillis(trade.time, zone) ?: continue
            if (ts < cutoff) continue
            val dedupeKey = Triple(trade.time.trim(), trade.merchant.trim(), trade.amountText.trim())
            if (seen.add(dedupeKey)) {
                matchedWithTime += ts to trade
            }
        }
        matchedWithTime.sortWith(compareBy({ it.first }, { it.second.time }))
        val matched = matchedWithTime.map { it.second }

        return when {
            matched.isEmpty() -> Decision.WaitingForShower(matched)
            matched.size == 1 -> Decision.WaitingForHairdryer(matched)
            else -> Decision.CancelNow(matched = matched)
        }
    }

    fun evaluateCountdown(
        anchorAtMillis: Long,
        countdownMinutes: Int,
        nowMillis: Long,
    ): Decision {
        val deadline = deadlineMillis(anchorAtMillis, countdownMinutes)
        return if (nowMillis >= deadline) {
            Decision.CancelNow(deadlineAtMillis = deadline)
        } else {
            Decision.Countdown(deadlineAtMillis = deadline)
        }
    }
}
