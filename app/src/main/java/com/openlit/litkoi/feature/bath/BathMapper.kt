package com.openlit.litkoi.feature.bath

import com.openlit.litkoi.core.data.campus.BathAutoCancelPolicy
import com.openlit.litkoi.model.BathUiState as RawBathUiState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

//这三类判断必须可测，所以不能留在 Composable 里。
object BathMapper {

    private val TIME_FMT = DateTimeFormatter.ofPattern("H:mm")
    private val CHECK_TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
    private val DATE_FMT = DateTimeFormatter.ofPattern("M月d日")

    const val VALVE_STALE_HINT_MS = 5 * 60_000L

    //本地开阀超过 30 分钟自动视作已结束并隐藏，避免长期滞留。
    const val VALVE_AUTO_EXPIRE_MS = 30 * 60_000L

    fun of(
        raw: RawBathUiState,
        today: LocalDate,
        nowMinute: Int,
        nowMillis: Long = System.currentTimeMillis(),
        keepAliveOn: Boolean = true,
    ): BathUiState {
        val active = raw.activeOrder?.let { order ->
            ActiveOrderUi(
                code = order.verificationCode,
                roomName = order.bathroomName,
                timeRange = rangeOf(order.beginTime, order.endTime),
                remaining = remainingOf(order.beginTime, order.endTime, nowMinute),
                dateLabel = dateLabelOf(order.orderDate, today),
                orderNo = order.orderNo,
            )
        }
        val activeValve = raw.activeValve?.let { valve ->
            val elapsedMs = (nowMillis - valve.openedAt).coerceAtLeast(0L)
            if (valve.openedAt <= 0L || elapsedMs >= VALVE_AUTO_EXPIRE_MS) {
                null
            } else {
                ActiveValveUi(
                    poscode = valve.poscode,
                    elapsedLabel = valveElapsedOf(valve.openedAt, nowMillis),
                    staleHint = elapsedMs >= VALVE_STALE_HINT_MS,
                )
            }
        }
        return BathUiState(
            bound = raw.bound,
            busy = raw.busy,
            ordering = raw.ordering,
            revoking = raw.revoking,
            terminalsBusy = raw.terminalsBusy,
            loaded = raw.loaded,
            active = active,
            selectedCode = raw.selectedCode,
            selectedSlot = raw.selectedSlot,
            defaultCode = raw.defaultCode.ifBlank { raw.selectedCode },
            bathrooms = raw.bathrooms.map { room ->
                BathroomUi(
                    code = room.code,
                    name = room.name,
                    openRange = rangeOf(room.openTime, room.closeTime),
                    slots = room.slots.filter { slot -> !slotPassed(slot, nowMinute) }
                        .ifEmpty { room.slots.takeIf { active != null }.orEmpty() },
                    isDefault = room.code == raw.defaultCode && raw.defaultCode.isNotBlank(),
                )
            },
            freeTerminals = raw.freeTerminals,
            history = raw.history.take(HISTORY_LIMIT).map { h ->
                HistoryOrderUi(
                    roomName = h.bathroomName,
                    status = h.status,
                    dateLabel = dateLabelOf(h.orderDate, today),
                    timeRange = rangeOf(h.beginTime, h.endTime),
                    code = h.verificationCode,
                    canceled = h.status.contains("取消") || h.status.contains("退"),
                )
            },
            at = raw.at,
            message = raw.message,
            messageErr = raw.messageErr,
            error = raw.error,
            boundDevices = raw.boundDevices.map { dev ->
                BoundDeviceUi(
                    poscode = dev.poscode,
                    isActive = activeValve?.poscode == dev.poscode,
                )
            },
            boundDevicesLoaded = raw.boundDevicesLoaded,
            activeValve = activeValve,
            valveOpeningCode = raw.valveOpeningCode,
            valveClosing = raw.valveClosing,
            deviceManaging = raw.deviceManaging,
            autoCancelOn = raw.autoCancelOn,
            autoCancelMode = raw.autoCancelMode,
            keepAliveOn = keepAliveOn,
            autoCancelMinutes = BathAutoCancelPolicy.sanitizeMinutes(raw.autoCancelMinutes, raw.autoCancelMode),
            autoCancelGuideSeen = raw.autoCancelGuideSeen,
            autoCancelStatusLabel = autoCancelStatusOf(raw, keepAliveOn, nowMillis),
            autoCancelLastCheckLabel = lastCheckLabelOf(raw.autoCancelLastCheckAt),
            autoCancelChecking = raw.autoCancelChecking,
            autoCancelCanCheckTrades = raw.autoCancelMode == BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN &&
                raw.activeOrder != null &&
                raw.autoCancelDetectedAt <= 0L,
            autoCancelCanRetry = raw.activeOrder != null &&
                raw.autoCancelStatus in RETRY_STATUSES &&
                (raw.autoCancelMode == BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN || raw.autoCancelDetectedAt > 0L),
        )
    }

    private val RETRY_STATUSES = setOf("network-gate", "auth-expired", "net-err")

    private fun formatCountdownLeft(leftMs: Long, prefix: String = ""): String {
        if (leftMs <= 0L) return "即将自动取消"
        val ceilMin = ((leftMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
        val body = if (ceilMin >= 60) {
            val h = ceilMin / 60
            val m = ceilMin % 60
            if (m == 0) "约 $h 小时后自动取消" else "约 $h 小时 $m 分后自动取消"
        } else {
            "约 $ceilMin 分钟后自动取消"
        }
        return if (prefix.isEmpty()) body else "$prefix · $body"
    }

    fun autoCancelStatusOf(
        raw: RawBathUiState,
        keepAliveOn: Boolean,
        nowMillis: Long,
    ): String {
        if (!raw.autoCancelOn) return ""
        if (!keepAliveOn) return "后台保活未开启"
        val minutes = BathAutoCancelPolicy.sanitizeMinutes(raw.autoCancelMinutes, raw.autoCancelMode)
        return when (raw.autoCancelMode) {
            BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN -> {
                if (raw.activeOrder == null) return "预约后 $minutes 分钟自动取消"
                if (raw.autoCancelStatus == "stopped-timeout") return "已超时停止自动取消"
                when (raw.autoCancelStatus) {
                    "network-gate" -> "需切移动数据执行取消"
                    "auth-expired" -> "校园卡会话失效，请刷新"
                    "net-err" -> "自动取消失败，稍后重试"
                    else -> {
                        val anchor = if (raw.activeOrderAt > 0L) raw.activeOrderAt else nowMillis
                        val deadline = BathAutoCancelPolicy.deadlineMillis(anchor, minutes, raw.autoCancelMode)
                        formatCountdownLeft(deadline - nowMillis)
                    }
                }
            }

            BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN -> {
                if (raw.activeOrder == null) return "洗完澡后 $minutes 分钟自动取消"
                if (raw.autoCancelStatus == "stopped-timeout") return "已超时停止监测"
                val inCountdown = raw.autoCancelDetectedAt > 0L
                when (raw.autoCancelStatus) {
                    "network-gate" -> if (inCountdown) "需切移动数据执行取消" else "需切移动数据查流水"
                    "auth-expired" -> "校园卡会话失效，请刷新"
                    "net-err" -> if (inCountdown) "自动取消失败，稍后重试" else "上次查流水失败，稍后重试"
                    else -> if (inCountdown) {
                        val deadline = BathAutoCancelPolicy.deadlineMillis(
                            raw.autoCancelDetectedAt,
                            minutes,
                            raw.autoCancelMode,
                        )
                        formatCountdownLeft(deadline - nowMillis, prefix = "已洗完澡")
                    } else {
                        "等待第 1 笔浴室流水"
                    }
                }
            }
        }
    }

    fun lastCheckLabelOf(
        lastCheckAt: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (lastCheckAt <= 0L) return ""
        val time = Instant.ofEpochMilli(lastCheckAt).atZone(zone).toLocalTime()
        return "上次检查 ${time.format(CHECK_TIME_FMT)}"
    }

    fun valveElapsedOf(openedAt: Long, nowMillis: Long): String {
        if (openedAt <= 0L) return ""
        val minutes = ((nowMillis - openedAt).coerceAtLeast(0L) / 60_000L).toInt()
        return when {
            minutes < 1 -> "刚刚开启"
            minutes < 60 -> "已开启 $minutes 分钟"
            else -> "已开启 ${minutes / 60} 小时 ${minutes % 60} 分"
        }
    }

    const val HISTORY_LIMIT = 6

    fun rangeOf(begin: String, end: String): String {
        val b = normaliseTime(begin)
        val e = normaliseTime(end)
        return when {
            b.isBlank() && e.isBlank() -> ""
            b.isBlank() -> e
            e.isBlank() -> b
            else -> "$b – $e"
        }
    }

    fun remainingOf(begin: String, end: String, nowMinute: Int): String {
        val from = minutesOf(begin)
        val to = minutesOf(end)
        if (from < 0 || to < 0) return ""
        val endAbs = if (to < from) to + 24 * 60 else to
        val left = endAbs - nowMinute
        if (left <= 0) return ""
        if (nowMinute < from) return ""
        return if (left >= 60) "还剩 ${left / 60} 小时 ${left % 60} 分" else "还剩 $left 分钟"
    }

    fun slotPassed(slot: String, nowMinute: Int): Boolean {
        val parts = slot.split('-')
        if (parts.size != 2) return false
        val from = minutesOf(parts[0])
        val to = minutesOf(parts[1])
        if (from < 0 || to < 0) return false
        val endAbs = if (to < from) to + 24 * 60 else to
        return nowMinute >= endAbs
    }

    //解析不了就原样给，脏数据不该让整张卡消失，但也不能假装是今天。
    fun dateLabelOf(date: String, today: LocalDate): String {
        val parsed = runCatching { LocalDate.parse(date.take(10)) }.getOrNull() ?: return date
        return when (parsed) {
            today -> "今天"
            today.plusDays(1) -> "明天"
            today.minusDays(1) -> "昨天"
            else -> parsed.format(DATE_FMT)
        }
    }

    private fun normaliseTime(raw: String): String {
        val m = minutesOf(raw)
        if (m < 0) return raw.trim()
        return LocalTime.of(m / 60 % 24, m % 60).format(TIME_FMT).let { label ->
            if (label.contains(':') && label.substringBefore(':').length == 1) "0$label" else label
        }
    }

    fun minutesOf(raw: String): Int {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return -1
        val parts = cleaned.split(':')
        val h = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return -1
        val m = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: return -1
        if (h !in 0..23 || m !in 0..59) return -1
        return h * 60 + m
    }

    fun nowMinuteOf(time: LocalTime): Int = time.hour * 60 + time.minute

    //三种情况说法必须分开：没登录（去绑定）、有进行中的订单（先用水码）、 当前浴室全天时段都过了（今天约不了）。
    fun summaryOf(state: BathUiState, nowMinute: Int): String = when {
        !state.bound -> "还没绑定统一身份，绑好后才能预约"
        state.active != null -> "正在使用中，结束后可以约下一场"
        !state.loaded -> "还没读到浴室开放情况"
        state.bathrooms.isEmpty() -> "今天没有开放的浴室"
        state.bathrooms.all { it.slots.isEmpty() } -> {
            val next = state.bathrooms.firstOrNull { it.openRange.isNotBlank() }
            if (next != null) "今天的时段都过了，${next.name} 明天 ${next.openRange} 再开" else "今天的时段都过了"
        }

        state.selectedCode.isBlank() -> "选一间浴室看看空位"
        state.selectedSlot.isBlank() -> "选一个时段看看空位"
        state.terminalsBusy -> "正在查空闲位置…"
        state.freeTerminals == null -> "点一下时段就能看到空位"
        state.freeTerminals == 0 -> "这个时段满了，换一个试试"
        else -> "这个时段有位，往下看就能预约"
    }

    fun emptyStateOf(state: BathUiState): String {
        if (state.terminalsBusy) return "正在查空位…"
        val n = state.freeTerminals ?: return ""
        return if (n == 0) "这一场满了" else "还有 $n 个空位"
    }

    fun slotLabelOf(slot: String): String {
        if (!slot.contains('-')) return slot.trim()
        return rangeOf(slot.substringBefore('-'), slot.substringAfter('-', ""))
            .ifBlank { slot.trim() }
    }
}