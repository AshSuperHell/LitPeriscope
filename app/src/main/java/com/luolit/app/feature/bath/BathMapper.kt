package com.luolit.app.feature.bath

import com.luolit.app.model.BathUiState as RawBathUiState
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * 澡堂页的纯逻辑：把 `data` 层的原始状态翻成「画得出来的文字」。
 *
 * **全是纯函数**，时间用参数传进来（`nowMinute` / `today`），所以能在 JVM 单测里跑。
 * 这个页面最容易出的错不是画错，是**说错话**：
 *  - 用水码已经过期了还摆在那儿当有效码，用户拿着去澡堂刷不开；
 *  - 时段已经过了还劝人「预约」，点了必然失败；
 *  - 「还剩 3 分钟」算成「还剩 -3 分钟」。
 *
 * 这三类判断必须可测，所以不能留在 Composable 里。与 `OverviewMapper` 同一套分工。
 */
object BathMapper {

    private val TIME_FMT = DateTimeFormatter.ofPattern("H:mm")
    private val DATE_FMT = DateTimeFormatter.ofPattern("M月d日")

    /** 本地开阀超过 5 分钟就轻声提醒「如已在机器上关水可清除」。 */
    const val VALVE_STALE_HINT_MS = 5 * 60_000L

    /** 本地开阀超过 30 分钟自动视作已结束并隐藏，避免长期滞留。 */
    const val VALVE_AUTO_EXPIRE_MS = 30 * 60_000L

    /**
     * 把原始状态翻成页面状态。
     *
     * @param raw `data` 层 `BathController` 产出的状态
     * @param today 今天（界面每次重组都会传 `LocalDate.now()`，单测里传固定值）
     * @param nowMinute 现在几点几分（0~1439），用来算「还剩几分钟」与时段是否已过
     * @param nowMillis 当前时间戳，用来算水阀已开启时长与自动过期
     */
    fun of(
        raw: RawBathUiState,
        today: LocalDate,
        nowMinute: Int,
        nowMillis: Long = System.currentTimeMillis(),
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
                    // 已过的时段不给选：选了也只会下单失败，还把「现在能约什么」搞乱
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
        )
    }

    /** 「刚刚开启」/「已开启 N 分钟」/「已开启 H 小时 M 分」。 */
    fun valveElapsedOf(openedAt: Long, nowMillis: Long): String {
        if (openedAt <= 0L) return ""
        val minutes = ((nowMillis - openedAt).coerceAtLeast(0L) / 60_000L).toInt()
        return when {
            minutes < 1 -> "刚刚开启"
            minutes < 60 -> "已开启 $minutes 分钟"
            else -> "已开启 ${minutes / 60} 小时 ${minutes % 60} 分"
        }
    }

    /** 历史记录最多列几条：更早的预约没有操作价值，只是把页面撑长。 */
    const val HISTORY_LIMIT = 6

    /**
     * 「14:00 - 14:30」。
     *
     * 用 en dash 而不是短横线：这是给人看的时段，不是给接口传的参数
     * （传回去的那份在 `data` 层，原样保留 `14:00-14:30`）。
     */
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

    /**
     * 离这一场结束还剩多少分钟。
     *
     * 还没开始就返回空串（在澡堂门口等的时候不需要「还剩 40 分钟」，
     * 需要的是时段本身，那一行已经写了）；结束后也说空串，**不能说「还剩 0 分钟」** ——
     * 那会让人以为还能刷。
     */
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

    /**
     * 这个时段是否已经过去（或者只剩不到一分钟）。
     *
     * 用结束时刻判，不是开始时刻：13:50 时 13:00-14:00 这一场还能进去，
     * 按开始时刻判会把它藏起来 —— 而它恰恰是当下唯一能用的那一场。
     */
    fun slotPassed(slot: String, nowMinute: Int): Boolean {
        val parts = slot.split('-')
        if (parts.size != 2) return false
        val from = minutesOf(parts[0])
        val to = minutesOf(parts[1])
        if (from < 0 || to < 0) return false
        val endAbs = if (to < from) to + 24 * 60 else to
        return nowMinute >= endAbs
    }

    /**
     * 「今天 / 明天 / 昨天 / 12月5日」。
     *
     * 解析不了就原样给 —— 脏数据不该让整张卡消失，但也不能假装是今天。
     */
    fun dateLabelOf(date: String, today: LocalDate): String {
        val parsed = runCatching { LocalDate.parse(date.take(10)) }.getOrNull() ?: return date
        return when (parsed) {
            today -> "今天"
            today.plusDays(1) -> "明天"
            today.minusDays(1) -> "昨天"
            else -> parsed.format(DATE_FMT)
        }
    }

    /** 「18:00」这种写法统一成「18:00」；带秒的「18:00:00」也认。 */
    private fun normaliseTime(raw: String): String {
        val m = minutesOf(raw)
        if (m < 0) return raw.trim()
        return LocalTime.of(m / 60 % 24, m % 60).format(TIME_FMT).let { label ->
            // H:mm 会把 18:00 写成 18:00，但 09:05 会写成 9:05。时段表里统一补零更好读
            if (label.contains(':') && label.substringBefore(':').length == 1) "0$label" else label
        }
    }

    /** 把「14:30」或「14:30:00」解析成分钟数；解析不了返回 -1。 */
    fun minutesOf(raw: String): Int {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return -1
        val parts = cleaned.split(':')
        val h = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return -1
        val m = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: return -1
        if (h !in 0..23 || m !in 0..59) return -1
        return h * 60 + m
    }

    /** 现在几点几分。页面用它填 [of] 的 `nowMinute`；抽出来只为一处口径。 */
    fun nowMinuteOf(time: LocalTime): Int = time.hour * 60 + time.minute

    /**
     * 页面顶部那句「现在能不能约」。
     *
     * 三种情况说法必须分开：没登录（去绑定）、有进行中的订单（先用水码）、
     * 当前浴室全天时段都过了（今天约不了）。合成一句「暂无可预约时段」等于什么都没说。
     *
     * **只说状态，不报时段、也不报空位数。** 这一行是 `maxLines = 1`，
     * 时间串加数字上去必被省略 —— 真机上曾经显示成「00:00 – 23:59 这一场还有 126 …」，
     * 数字没读到，那串时间反倒像开放时间。空位数由 [emptyStateOf] 挂在时段行上，
     * 那里空间够，而且就在「哪一场」旁边。
     */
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

    /**
     * 空位数那半句，单独给时段行当副标题。
     *
     * 拆成两句是因为横幅一行放不下：`MochiListRow` 的标题是 `maxLines = 1`，
     * 时间串加上「这一场还有 126 个空位」必被省略。放时段行里就没有长度问题。
     */
    fun emptyStateOf(state: BathUiState): String {
        if (state.terminalsBusy) return "正在查空位…"
        val n = state.freeTerminals ?: return ""
        return if (n == 0) "这一场满了" else "还有 $n 个空位"
    }

    /** 「18:00-18:30」→「18:00 – 18:30」；页面与 [emptyStateOf] 共用这一份口径。 */
    fun slotLabelOf(slot: String): String {
        if (!slot.contains('-')) return slot.trim()
        return rangeOf(slot.substringBefore('-'), slot.substringAfter('-', ""))
            .ifBlank { slot.trim() }
    }
}