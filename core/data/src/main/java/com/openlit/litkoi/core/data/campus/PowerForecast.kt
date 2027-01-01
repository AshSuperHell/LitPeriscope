package com.openlit.litkoi.core.data.campus

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

@Serializable
data class PowerSample(
    val at: Long,
    val kwh: Double,
    val money: Double? = null,
    val room: String = "",
)

data class PowerEstimate(
    val dailyKwh: Double? = null,
    val daysLeft: Int? = null,
    val depleteDate: String = "",
    val summary: String = "",
    val sampleCount: Int = 0,
)

object PowerForecast {

    private const val MAX_SAMPLES = 90
    private const val MIN_DEDUPE_MS = 30 * 60_000L
    private const val MIN_WINDOW_MS = 24 * 60 * 60_000L
    private const val LOOKBACK_MS = 14L * 24 * 60 * 60_000L
    private const val RECHARGE_EPS = 0.3
    private const val MIN_DAILY_KWH = 0.05
    private const val DEFAULT_PRICE_PER_KWH = 0.56
    private const val MIN_PRICE_PER_KWH = 0.2
    private const val MAX_PRICE_PER_KWH = 2.0
    private val DATE_FMT = DateTimeFormatter.ofPattern("MM-dd")

    fun appendSample(existing: List<PowerSample>, sample: PowerSample): List<PowerSample> {
        if (!sample.kwh.isFinite() || sample.kwh < 0.0 || sample.at <= 0L) return existing
        val sameRoom = if (sample.room.isBlank()) {
            existing
        } else {
            existing.filter { it.room.isBlank() || it.room == sample.room }
        }.sortedBy { it.at }.toMutableList()

        val last = sameRoom.lastOrNull()
        if (last != null && sample.at >= last.at && sample.at - last.at < MIN_DEDUPE_MS) {
            if (kotlin.math.abs(sample.kwh - last.kwh) < 0.05) {
                sameRoom[sameRoom.lastIndex] = sample
                return sameRoom.takeLast(MAX_SAMPLES)
            }
        }
        sameRoom.add(sample)
        return sameRoom.takeLast(MAX_SAMPLES)
    }

    fun estimateBest(
        dailyRecords: List<ZhydService.DailyUsage>,
        samples: List<PowerSample>,
        currentKwh: Double?,
        nowAt: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): PowerEstimate {
        if (dailyRecords.isNotEmpty()) {
            return estimateFromDaily(dailyRecords, currentKwh, nowAt, zone)
        }
        return estimate(samples, currentKwh, nowAt, zone)
    }

    fun estimateFromDaily(
        dailyRecords: List<ZhydService.DailyUsage>,
        currentKwh: Double?,
        nowAt: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): PowerEstimate {
        val recent = dailyRecords
            .filter { it.kwh.isFinite() && it.kwh >= 0.0 }
            .sortedByDescending { it.date }
            .take(14)
        if (recent.isEmpty()) return PowerEstimate(sampleCount = 0)
        val nonZero = recent.filter { it.kwh > 0.0 }.ifEmpty { recent }
        val dailyKwh = nonZero.sumOf { it.kwh } / nonZero.size
        if (!dailyKwh.isFinite() || dailyKwh < MIN_DAILY_KWH) {
            return PowerEstimate(
                dailyKwh = 0.0,
                sampleCount = dailyRecords.size,
                summary = "近${recent.size}天几乎未耗电 · 暂不估算",
            )
        }
        val remain = currentKwh ?: return PowerEstimate(
            dailyKwh = roundOneDecimal(dailyKwh),
            sampleCount = dailyRecords.size,
            summary = "近${recent.size}天日均约 ${formatOne(dailyKwh)} 度",
        )
        if (remain <= 0.0) {
            val todayStr = Instant.ofEpochMilli(nowAt).atZone(zone).toLocalDate().format(DATE_FMT)
            return PowerEstimate(
                dailyKwh = roundOneDecimal(dailyKwh),
                daysLeft = 0,
                depleteDate = todayStr,
                summary = "电量已耗尽 · 日均约 ${formatOne(dailyKwh)} 度",
                sampleCount = dailyRecords.size,
            )
        }
        val daysLeft = ceil(remain / dailyKwh).toInt().coerceIn(1, 999)
        val dateStr = Instant.ofEpochMilli(nowAt).atZone(zone).toLocalDate()
            .plusDays(daysLeft.toLong())
            .format(DATE_FMT)
        return PowerEstimate(
            dailyKwh = roundOneDecimal(dailyKwh),
            daysLeft = daysLeft,
            depleteDate = dateStr,
            summary = "预计 $dateStr 用完（约 ${daysLeft} 天 · 日均 ${formatOne(dailyKwh)} 度）",
            sampleCount = dailyRecords.size,
        )
    }

    fun estimate(
        samples: List<PowerSample>,
        currentKwh: Double?,
        nowAt: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): PowerEstimate {
        if (samples.isEmpty()) return PowerEstimate(sampleCount = 0)
        val sorted = samples.filter { it.kwh.isFinite() && it.kwh >= 0.0 }.sortedBy { it.at }
        if (sorted.size < 2) {
            return PowerEstimate(
                sampleCount = sorted.size,
                summary = "已记录 1 次 · 满 1 天后估算耗尽日",
            )
        }

        val cutoff = nowAt - LOOKBACK_MS
        val window = sorted.filter { it.at >= cutoff }.ifEmpty { sorted }
        var totalConsumed = 0.0
        var totalSpanMs = 0L

        for (i in 1 until window.size) {
            val prev = window[i - 1]
            val curr = window[i]
            val dt = curr.at - prev.at
            if (dt <= 0L) continue
            if (curr.kwh > prev.kwh + RECHARGE_EPS) continue
            totalSpanMs += dt
            totalConsumed += max(0.0, prev.kwh - curr.kwh)
        }

        if (totalSpanMs < MIN_WINDOW_MS) {
            val hours = (totalSpanMs / 3_600_000.0).roundToInt().coerceAtLeast(1)
            return PowerEstimate(
                sampleCount = sorted.size,
                summary = "已记录 ${sorted.size} 次（跨度 ${hours}h）· 满 24h 后估算",
            )
        }

        val dailyKwh = totalConsumed / (totalSpanMs / 86_400_000.0)
        if (!dailyKwh.isFinite() || dailyKwh < MIN_DAILY_KWH) {
            return PowerEstimate(
                dailyKwh = 0.0,
                sampleCount = sorted.size,
                summary = "近期几乎未耗电 · 暂不估算",
            )
        }

        val remain = currentKwh ?: sorted.last().kwh
        if (remain <= 0.0) {
            val todayStr = Instant.ofEpochMilli(nowAt).atZone(zone).toLocalDate().format(DATE_FMT)
            return PowerEstimate(
                dailyKwh = roundOneDecimal(dailyKwh),
                daysLeft = 0,
                depleteDate = todayStr,
                summary = "电量已耗尽 · 日均约 ${formatOne(dailyKwh)} 度",
                sampleCount = sorted.size,
            )
        }

        val daysLeft = ceil(remain / dailyKwh).toInt().coerceIn(1, 999)
        val deplete = Instant.ofEpochMilli(nowAt).atZone(zone).toLocalDate().plusDays(daysLeft.toLong())
        val dateStr = deplete.format(DATE_FMT)
        return PowerEstimate(
            dailyKwh = roundOneDecimal(dailyKwh),
            daysLeft = daysLeft,
            depleteDate = dateStr,
            summary = "预计 $dateStr 用完（约 ${daysLeft} 天 · 日均 ${formatOne(dailyKwh)} 度）",
            sampleCount = sorted.size,
        )
    }

    fun estimateAfterRecharge(
        currentKwh: Double?,
        currentMoney: Double?,
        dailyKwh: Double?,
        rechargeYuan: Double,
        nowAt: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): PowerEstimate? {
        val kwh = currentKwh?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val recharge = rechargeYuan.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val daily = dailyKwh?.takeIf { it.isFinite() && it >= MIN_DAILY_KWH } ?: return null
        val price = run {
            val money = currentMoney?.takeIf { it.isFinite() && it > 0.0 }
            val inferred = if (kwh > 0.0 && money != null) money / kwh else null
            if (inferred != null && inferred.isFinite() && inferred in MIN_PRICE_PER_KWH..MAX_PRICE_PER_KWH) {
                inferred
            } else {
                DEFAULT_PRICE_PER_KWH
            }
        }
        val totalKwh = kwh + recharge / price
        val days = ceil(totalKwh / daily).toInt().coerceIn(1, 999)
        val dateStr = Instant.ofEpochMilli(nowAt).atZone(zone).toLocalDate()
            .plusDays(days.toLong())
            .format(DATE_FMT)
        return PowerEstimate(
            dailyKwh = roundOneDecimal(daily),
            daysLeft = days,
            depleteDate = dateStr,
            summary = "充值后预计用到 $dateStr（约 $days 天）",
            sampleCount = 0,
        )
    }

    //学校电表每天凌晨 00:00~00:10 结算前一日用量，日内其它时间明细不会变化； 因此当天拉到今日记录后即走本地缓存，避免每次刷新额外阻塞 2~3 秒。
    fun shouldFetchDaily(
        cached: List<ZhydService.DailyUsage>,
        cachedRoom: String,
        cachedAt: Long,
        currentRoom: String,
        nowAt: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (cached.isEmpty() || cachedAt <= 0L) return true
        if (cachedRoom.isNotBlank() && currentRoom.isNotBlank() && cachedRoom != currentRoom) return true
        val nowTime = Instant.ofEpochMilli(nowAt).atZone(zone)
        val yesterdayStr = nowTime.toLocalDate().minusDays(1).toString()
        val latestDate = cached.maxOfOrNull { it.date }.orEmpty()
        if (latestDate >= yesterdayStr) return false

        val cachedTime = Instant.ofEpochMilli(cachedAt).atZone(zone)
        if (cachedTime.toLocalDate() != nowTime.toLocalDate()) return true
        val elapsedMs = nowAt - cachedAt
        if (elapsedMs < MIN_DEDUPE_MS) return false
        if (cachedTime.toLocalTime() < LocalTime.of(0, 30) && nowTime.toLocalTime() >= LocalTime.of(0, 15)) {
            return true
        }
        return elapsedMs >= 6 * 3_600_000L
    }

    private fun roundOneDecimal(v: Double): Double = (v * 10.0).roundToInt() / 10.0
    private fun formatOne(v: Double): String = "%.1f".format(java.util.Locale.US, roundOneDecimal(v))
}
