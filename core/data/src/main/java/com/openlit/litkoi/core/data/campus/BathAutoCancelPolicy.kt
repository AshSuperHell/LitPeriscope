package com.openlit.litkoi.core.data.campus

import com.openlit.litkoi.core.model.CardTrade
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object BathAutoCancelPolicy {

    enum class Mode(val key: String, val label: String) {
        ORDER_COUNTDOWN("countdown", "预约后倒计时"),
        SHOWER_COUNTDOWN("shower", "洗完澡后倒计时"),
        ;

        companion object {
            fun fromKey(raw: String): Mode =
                entries.firstOrNull { it.key == raw.trim() } ?: ORDER_COUNTDOWN
        }
    }

    val MERCHANT_KEYWORDS = listOf("男浴", "女浴", "浴室", "浴池")
    val ORDER_PRESET_MINUTES = listOf(30, 45, 60, 90)
    const val DEFAULT_ORDER_MINUTES = 45
    val SHOWER_PRESET_MINUTES = listOf(10, 15, 20, 30)
    const val DEFAULT_SHOWER_MINUTES = 15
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
        data class Countdown(
            val deadlineAtMillis: Long,
            val detectedAtMillis: Long = 0L,
            override val matched: List<CardTrade> = emptyList(),
        ) : Decision
        data class CancelNow(
            override val matched: List<CardTrade> = emptyList(),
            val detectedAtMillis: Long = 0L,
            val deadlineAtMillis: Long = 0L,
        ) : Decision
    }

    fun presetMinutesFor(mode: Mode): List<Int> = when (mode) {
        Mode.ORDER_COUNTDOWN -> ORDER_PRESET_MINUTES
        Mode.SHOWER_COUNTDOWN -> SHOWER_PRESET_MINUTES
    }

    fun defaultMinutesFor(mode: Mode): Int = when (mode) {
        Mode.ORDER_COUNTDOWN -> DEFAULT_ORDER_MINUTES
        Mode.SHOWER_COUNTDOWN -> DEFAULT_SHOWER_MINUTES
    }

    fun sanitizeMinutes(minutes: Int, mode: Mode = Mode.ORDER_COUNTDOWN): Int =
        if (minutes in MIN_COUNTDOWN_MINUTES..MAX_COUNTDOWN_MINUTES) minutes else defaultMinutesFor(mode)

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

    fun deadlineMillis(
        baseAtMillis: Long,
        countdownMinutes: Int,
        mode: Mode = Mode.ORDER_COUNTDOWN,
    ): Long = baseAtMillis + sanitizeMinutes(countdownMinutes, mode) * 60_000L

    fun isMonitorExpired(
        mode: Mode,
        anchorAtMillis: Long,
        existingDetectedAtMillis: Long = 0L,
        orderDate: String,
        beginTime: String,
        endTime: String,
        countdownMinutes: Int = defaultMinutesFor(mode),
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (mode == Mode.ORDER_COUNTDOWN) {
            if (anchorAtMillis <= 0L) return false
            val maxDeadline = maxOf(
                anchorAtMillis + MAX_MONITOR_WINDOW_MS,
                deadlineMillis(anchorAtMillis, countdownMinutes, mode) + SLOT_END_GRACE_MS,
            )
            return nowMillis >= maxDeadline
        }
        if (existingDetectedAtMillis > 0L) {
            val baseWindow = if (anchorAtMillis > 0L) anchorAtMillis + MAX_MONITOR_WINDOW_MS else 0L
            val maxDeadline = maxOf(
                baseWindow,
                deadlineMillis(existingDetectedAtMillis, countdownMinutes, mode) + SLOT_END_GRACE_MS,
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

    fun evaluateCountdown(
        baseAtMillis: Long,
        countdownMinutes: Int,
        nowMillis: Long,
        mode: Mode = Mode.ORDER_COUNTDOWN,
        detectedAtMillis: Long = 0L,
    ): Decision {
        val deadline = deadlineMillis(baseAtMillis, countdownMinutes, mode)
        return if (nowMillis >= deadline) {
            Decision.CancelNow(detectedAtMillis = detectedAtMillis, deadlineAtMillis = deadline)
        } else {
            Decision.Countdown(deadlineAtMillis = deadline, detectedAtMillis = detectedAtMillis)
        }
    }

    fun evaluateShower(
        trades: List<CardTrade>,
        anchorAtMillis: Long,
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
        if (matchedWithTime.isEmpty()) {
            return Decision.WaitingForShower(emptyList())
        }
        val matched = matchedWithTime.map { it.second }
        //服务端时钟若超前本机，钳位到 nowMillis 避免拉长倒计时。
        val detectedAt = matchedWithTime[0].first.coerceAtMost(nowMillis)
        val deadline = deadlineMillis(detectedAt, countdownMinutes, Mode.SHOWER_COUNTDOWN)
        return if (nowMillis >= deadline) {
            Decision.CancelNow(matched = matched, detectedAtMillis = detectedAt, deadlineAtMillis = deadline)
        } else {
            Decision.Countdown(deadlineAtMillis = deadline, detectedAtMillis = detectedAt, matched = matched)
        }
    }
}
