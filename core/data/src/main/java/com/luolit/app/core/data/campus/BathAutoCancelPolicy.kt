package com.luolit.app.core.data.campus

import com.luolit.app.core.model.CardTrade
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object BathAutoCancelPolicy {

    val MERCHANT_KEYWORDS = listOf("男浴", "女浴", "浴室", "浴池")
    val COUNTDOWN_OPTIONS = listOf(3, 5, 10)
    const val DEFAULT_COUNTDOWN_MINUTES = 5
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
            override val matched: List<CardTrade>,
            val detectedAtMillis: Long,
            val deadlineAtMillis: Long,
        ) : Decision
        data class CancelNow(
            override val matched: List<CardTrade>,
            val detectedAtMillis: Long,
            val deadlineAtMillis: Long,
        ) : Decision
    }

    fun sanitizeMinutes(minutes: Int): Int =
        if (minutes in COUNTDOWN_OPTIONS) minutes else DEFAULT_COUNTDOWN_MINUTES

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

    fun deadlineMillis(detectedAtMillis: Long, countdownMinutes: Int): Long =
        detectedAtMillis + sanitizeMinutes(countdownMinutes) * 60_000L

    fun isMonitorExpired(
        anchorAtMillis: Long,
        orderDate: String,
        beginTime: String,
        endTime: String,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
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

    fun evaluate(
        trades: List<CardTrade>,
        anchorAtMillis: Long,
        existingDetectedAtMillis: Long,
        countdownMinutes: Int,
        nowMillis: Long,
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

        if (existingDetectedAtMillis > 0L) {
            val deadline = deadlineMillis(existingDetectedAtMillis, countdownMinutes)
            return if (nowMillis >= deadline) {
                Decision.CancelNow(matched, existingDetectedAtMillis, deadline)
            } else {
                Decision.Countdown(matched, existingDetectedAtMillis, deadline)
            }
        }

        return when {
            matched.isEmpty() -> Decision.WaitingForShower(matched)
            matched.size == 1 -> Decision.WaitingForHairdryer(matched)
            else -> {
                //服务端时钟若比本机快，钳位到 nowMillis 避免无谓拉长倒计时。
                val detectedAt = matchedWithTime[1].first.coerceAtMost(nowMillis)
                val deadline = deadlineMillis(detectedAt, countdownMinutes)
                if (nowMillis >= deadline) {
                    Decision.CancelNow(matched, detectedAt, deadline)
                } else {
                    Decision.Countdown(matched, detectedAt, deadline)
                }
            }
        }
    }
}
