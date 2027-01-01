package com.openlit.litkoi.feature.bath

import com.openlit.litkoi.core.data.campus.BathAutoCancelPolicy
import com.openlit.litkoi.core.data.campus.BathService
import com.openlit.litkoi.core.data.campus.WaterValveService
import com.openlit.litkoi.model.BathUiState as RawBathUiState
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

//判断必须用结束时刻：13:50 时 13:00-14:00 那一场还能进。
//「还剩 0 分钟」也是同一类错误，必须说成空串。
class BathMapperTest {


    //固定它，避免测试跟着当天日期漂。
    private val today = LocalDate.of(2026, 12, 4)

    private fun room(
        code: String = "BH01",
        name: String = "第一浴室",
        //接口字段原样传，不传中文，夹具也要按真实取值来，否则测不到换算那一步
        sex: String = "1",
        open: String = "14:00",
        close: String = "22:00",
        slots: List<String> = listOf("13:00-14:00", "18:00-18:30", "19:00-19:30"),
    ) = BathService.Bathroom(
        code = code,
        name = name,
        sex = sex,
        openTime = open,
        closeTime = close,
        slots = slots,
    )

    private fun order(
        code: String = "482913",
        name: String = "第一浴室",
        begin: String = "18:00",
        end: String = "18:30",
        date: String = "2026-12-04",
        orderNo: String = "20261204001",
    ) = BathService.ActiveOrder(
        orderNo = orderNo,
        bathroomCode = "BH01",
        bathroomName = name,
        orderDate = date,
        beginTime = begin,
        endTime = end,
        verificationCode = code,
        verificationType = "六位预约码",
    )

    private fun history(
        name: String = "第一浴室",
        status: String = "已完成",
        date: String = "2026-12-03",
        begin: String = "19:00",
        end: String = "19:30",
        code: String = "302188",
    ) = BathService.HistoryOrder(
        bathroomName = name,
        status = status,
        orderDate = date,
        beginTime = begin,
        endTime = end,
        verificationCode = code,
    )

    private val noon = 12 * 60


    //13:50 时「13:00-14:00」必须还在列表里。
    @Test
    fun `还在进行中的时段不隐藏`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            bathrooms = listOf(room(slots = listOf("13:00-14:00", "18:00-18:30"))),
        )
        val at13h50 = 13 * 60 + 50
        val state = BathMapper.of(raw, today, at13h50)
        assertEquals(listOf("13:00-14:00", "18:00-18:30"), state.bathrooms.single().slots)
    }

    //14:00 整点，13:00-14:00 已经结束，必须藏掉。
    @Test
    fun `结束时刻一到就隐藏`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            bathrooms = listOf(room(slots = listOf("13:00-14:00", "18:00-18:30"))),
        )
        val at14h00 = 14 * 60
        val state = BathMapper.of(raw, today, at14h00)
        assertEquals(listOf("18:00-18:30"), state.bathrooms.single().slots)
    }

    //空列表是「今天约不了」的信号，summaryOf 靠它说话，不能留一两个已过时段让用户以为还能点。
    @Test
    fun `时段全过之后列表为空`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            bathrooms = listOf(room(slots = listOf("13:00-14:00", "18:00-18:30"))),
        )
        val lateNight = 23 * 60
        val state = BathMapper.of(raw, today, lateNight)
        assertTrue(state.bathrooms.single().slots.isEmpty())
    }

    @Test
    fun `有当前订单时保留原始时段表`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            bathrooms = listOf(room(slots = listOf("13:00-14:00"))),
            activeOrder = order(begin = "13:00", end = "14:00"),
        )
        val lateNight = 23 * 60
        val state = BathMapper.of(raw, today, lateNight)
        assertEquals(listOf("13:00-14:00"), state.bathrooms.single().slots)
    }

    //解析不了的时段串不该被误判成「已过」，脏数据不该让整行消失。
    @Test
    fun `时段格式不对时不隐藏`() {
        assertFalse(BathMapper.slotPassed("全天", noon))
        assertFalse(BathMapper.slotPassed("18:00", noon))
    }


    @Test
    fun `还没开始不给剩余时间`() {
        assertEquals("", BathMapper.remainingOf("18:00", "18:30", noon))
    }

    @Test
    fun `已结束不说还剩零分钟`() {
        val at19h00 = 19 * 60
        assertEquals("", BathMapper.remainingOf("18:00", "18:30", at19h00))
        assertEquals("", BathMapper.remainingOf("18:00", "18:30", 18 * 60 + 30))
    }

    @Test
    fun `时间解析不了不给剩余时间`() {
        assertEquals("", BathMapper.remainingOf("", "18:30", noon))
        assertEquals("", BathMapper.remainingOf("18:00", "abc", noon))
    }

    @Test
    fun `进行中给分钟数`() {
        val at18h10 = 18 * 60 + 10
        assertEquals("还剩 20 分钟", BathMapper.remainingOf("18:00", "18:30", at18h10))
    }

    @Test
    fun `超过一小时给小时与分钟`() {
        val at18h00 = 18 * 60
        assertEquals("还剩 1 小时 30 分", BathMapper.remainingOf("18:00", "19:30", at18h00))
    }


    @Test
    fun `时段用 en dash 连接`() {
        assertEquals("14:00 – 14:30", BathMapper.rangeOf("14:00", "14:30"))
        assertEquals("14:00 – 14:30", BathMapper.rangeOf("14:00:00", "14:30:00"))
    }

    @Test
    fun `时段只有一边时只给一边`() {
        assertEquals("14:30", BathMapper.rangeOf("", "14:30"))
        assertEquals("14:00", BathMapper.rangeOf("14:00", ""))
        assertEquals("", BathMapper.rangeOf("", ""))
    }

    @Test
    fun `小时补零`() {
        assertEquals("09:05 – 09:35", BathMapper.rangeOf("9:05", "9:35"))
    }


    @Test
    fun `日期标签认今天明天昨天`() {
        assertEquals("今天", BathMapper.dateLabelOf("2026-12-04", today))
        assertEquals("明天", BathMapper.dateLabelOf("2026-12-05", today))
        assertEquals("昨天", BathMapper.dateLabelOf("2026-12-03", today))
        assertEquals("12月1日", BathMapper.dateLabelOf("2026-12-01", today))
    }

    //不能假装是今天，那会让一条 11 月的旧预约看起来正当期。
    @Test
    fun `脏日期原样返回`() {
        assertEquals("", BathMapper.dateLabelOf("", today))
        assertEquals("下周三", BathMapper.dateLabelOf("下周三", today))
    }

    @Test
    fun `带时间的日期只认日期部分`() {
        assertEquals("今天", BathMapper.dateLabelOf("2026-12-04 18:00:00", today))
    }


    @Test
    fun `历史最多六条`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            history = (1..10).map { history(code = "30218$it") },
        )
        val state = BathMapper.of(raw, today, noon)
        assertEquals(BathMapper.HISTORY_LIMIT, state.history.size)
        assertEquals(6, state.history.size)
    }

    @Test
    fun `取消过的历史标出来`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            history = listOf(
                history(status = "已取消"),
                history(status = "用户退订"),
                history(status = "已完成"),
            ),
        )
        val state = BathMapper.of(raw, today, noon)
        assertTrue(state.history[0].canceled)
        assertTrue(state.history[1].canceled)
        assertFalse(state.history[2].canceled)
    }


    @Test
    fun `未绑定时摘要说绑定`() {
        assertTrue(BathMapper.summaryOf(BathUiState(bound = false), noon).contains("绑定"))
    }

    @Test
    fun `有订单时摘要说正在使用`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            bathrooms = listOf(room()),
            activeOrder = order(),
        )
        val state = BathMapper.of(raw, today, noon)
        assertTrue(BathMapper.summaryOf(state, noon).contains("正在使用"))
    }

    @Test
    fun `没加载时摘要说还没读到`() {
        assertTrue(BathMapper.summaryOf(BathUiState(bound = true, loaded = false), noon).contains("还没读到"))
    }

    @Test
    fun `列表为空时摘要说没开放`() {
        assertTrue(BathMapper.summaryOf(BathUiState(bound = true, loaded = true), noon).contains("没有开放"))
    }

    @Test
    fun `时段全过时摘要说都过了`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            bathrooms = listOf(room(slots = listOf("13:00-14:00"))),
        )
        val state = BathMapper.of(raw, today, 23 * 60)
        val text = BathMapper.summaryOf(state, 23 * 60)
        assertTrue(text, text.contains("都过了"))
        assertTrue(text, text.contains("第一浴室"))
    }

    @Test
    fun `空位未查到时摘要说正在查`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            selectedCode = "BH01",
            selectedSlot = "18:00-18:30",
            bathrooms = listOf(room()),
            freeTerminals = null,
            terminalsBusy = true,
        )
        val state = BathMapper.of(raw, today, noon)
        assertTrue(BathMapper.summaryOf(state, noon).contains("正在查"))
    }

    @Test
    fun `空位为零时摘要说满了`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            selectedCode = "BH01",
            selectedSlot = "18:00-18:30",
            bathrooms = listOf(room()),
            freeTerminals = 0,
        )
        val state = BathMapper.of(raw, today, noon)
        assertTrue(BathMapper.summaryOf(state, noon).contains("满"))
    }

    @Test
    fun `摘要不报空位数字`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            selectedCode = "BH01",
            selectedSlot = "18:00-18:30",
            bathrooms = listOf(room()),
            freeTerminals = 126,
        )
        val text = BathMapper.summaryOf(BathMapper.of(raw, today, noon), noon)
        assertFalse("摘要里不该出现空位数：$text", text.contains("126"))
        assertFalse("摘要里不该出现「个空位」：$text", text.contains("个空位"))
    }

    @Test
    fun `空位数由专门的文案给出`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            selectedCode = "BH01",
            selectedSlot = "18:00-18:30",
            bathrooms = listOf(room()),
            freeTerminals = 126,
        )
        val state = BathMapper.of(raw, today, noon)
        assertEquals("还有 126 个空位", BathMapper.emptyStateOf(state))
    }

    @Test
    fun `空位为零时专门文案说满了`() {
        val state = BathUiState(selectedCode = "BH01", selectedSlot = "18:00-18:30", freeTerminals = 0)
        assertEquals("这一场满了", BathMapper.emptyStateOf(state))
    }

    @Test
    fun `查空位时专门文案说正在查`() {
        val state = BathUiState(selectedCode = "BH01", selectedSlot = "18:00-18:30", terminalsBusy = true)
        assertTrue(BathMapper.emptyStateOf(state).contains("正在查"))
    }

    @Test
    fun `没查过空位时不给文案`() {
        val state = BathUiState(selectedCode = "BH01", selectedSlot = "18:00-18:30")
        assertEquals("", BathMapper.emptyStateOf(state))
    }


    //落盘默认为空时，用当前选中项顶上，避免那一行没有任何一颗星是亮的。
    @Test
    fun `默认浴室为空时沿用选中项`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            defaultCode = "",
            selectedCode = "BH02",
            bathrooms = listOf(room(code = "BH01"), room(code = "BH02", name = "第二浴室")),
        )
        val state = BathMapper.of(raw, today, noon)
        assertEquals("BH02", state.defaultCode)
    }

    @Test
    fun `只有默认浴室亮星`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            defaultCode = "BH02",
            selectedCode = "BH01",
            bathrooms = listOf(room(code = "BH01"), room(code = "BH02", name = "第二浴室")),
        )
        val state = BathMapper.of(raw, today, noon)
        assertFalse(state.bathrooms.first { it.code == "BH01" }.isDefault)
        assertTrue(state.bathrooms.first { it.code == "BH02" }.isDefault)
    }

    //默认码空串时没有任何一间是默认，不能靠「code 也是空串」蒙对。
    @Test
    fun `默认码为空时没有默认浴室`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            defaultCode = "",
            selectedCode = "BH01",
            bathrooms = listOf(room(code = "BH01")),
        )
        val state = BathMapper.of(raw, today, noon)
        assertFalse(state.bathrooms.single().isDefault)
    }


    @Test
    fun `用水码原样保留`() {
        val raw = RawBathUiState(bound = true, loaded = true, activeOrder = order(code = "482913"))
        val state = BathMapper.of(raw, today, noon)
        assertEquals("482913", state.active?.code)
        assertEquals("20261204001", state.active?.orderNo)
        assertEquals("第一浴室", state.active?.roomName)
    }

    @Test
    fun `没有订单时为空`() {
        val raw = RawBathUiState(bound = true, loaded = true)
        assertNull(BathMapper.of(raw, today, noon).active)
    }

    //界面上没法自查，标错了会把用户引到错误的浴室，真机上就有人照着

    @Test
    fun `浴室界面模型不带性别字段`() {
        val names = BathroomUi::class.java.declaredFields.map { it.name }
        assertFalse("BathroomUi 不该有性别字段：$names", names.any { it.contains("sex", ignoreCase = true) })
    }

    @Test
    fun `浴室只保留可直接对照的字段`() {
        val raw = RawBathUiState(
            bound = true,
            loaded = true,
            bathrooms = listOf(room(code = "109", name = "开元校区第二浴池", sex = "0")),
        )
        val ui = BathMapper.of(raw, today, noon).bathrooms.single()
        assertEquals("开元校区第二浴池", ui.name)
        assertEquals("14:00 – 22:00", ui.openRange)
        assertTrue("夹具默认给了 3 个时段，不应被过滤掉", ui.slots.isNotEmpty())
    }


    @Test
    fun `开阀时长文案与五分钟提醒标记`() {
        val now = 1_000_000_000L
        assertEquals("刚刚开启", BathMapper.valveElapsedOf(now - 20_000L, now))
        assertEquals("已开启 4 分钟", BathMapper.valveElapsedOf(now - 4 * 60_000L, now))
        assertEquals("已开启 1 小时 5 分", BathMapper.valveElapsedOf(now - 65 * 60_000L, now))

        val raw = RawBathUiState(
            bound = true,
            boundDevices = listOf(
                WaterValveService.BoundDevice("123456"),
                WaterValveService.BoundDevice("654321"),
            ),
            boundDevicesLoaded = true,
            activeValve = WaterValveService.ActiveValve(
                poscode = "123456",
                openedAt = now - 6 * 60_000L,
            ),
        )
        val ui = BathMapper.of(raw, today, noon, nowMillis = now)
        assertEquals("123456", ui.activeValve?.poscode)
        assertEquals("已开启 6 分钟", ui.activeValve?.elapsedLabel)
        assertTrue(ui.activeValve?.staleHint == true)
        assertTrue(ui.boundDevices.first { it.poscode == "123456" }.isActive)
        assertFalse(ui.boundDevices.first { it.poscode == "654321" }.isActive)
    }

    @Test
    fun `本地开阀超过三十分钟自动视作已结束`() {
        val now = 1_000_000_000L
        val raw = RawBathUiState(
            bound = true,
            boundDevices = listOf(WaterValveService.BoundDevice("123456")),
            activeValve = WaterValveService.ActiveValve(
                poscode = "123456",
                openedAt = now - BathMapper.VALVE_AUTO_EXPIRE_MS,
            ),
        )
        val ui = BathMapper.of(raw, today, noon, nowMillis = now)
        assertNull(ui.activeValve)
        assertFalse(ui.boundDevices.single().isActive)
    }

    @Test
    fun `自动取消双倒计时模式状态文案与操作标记`() {
        val now = 1_000_000_000L
        assertEquals(
            "",
            BathMapper.autoCancelStatusOf(RawBathUiState(autoCancelOn = false), keepAliveOn = true, nowMillis = now),
        )
        assertEquals(
            "后台保活未开启",
            BathMapper.autoCancelStatusOf(RawBathUiState(autoCancelOn = true), keepAliveOn = false, nowMillis = now),
        )
        assertEquals(
            "预约后 45 分钟自动取消",
            BathMapper.autoCancelStatusOf(
                RawBathUiState(
                    autoCancelOn = true,
                    autoCancelMode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                    autoCancelMinutes = 45,
                ),
                keepAliveOn = true,
                nowMillis = now,
            ),
        )
        val active = order()
        assertEquals(
            "约 30 分钟后自动取消",
            BathMapper.autoCancelStatusOf(
                RawBathUiState(
                    autoCancelOn = true,
                    autoCancelMode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                    autoCancelMinutes = 45,
                    activeOrder = active,
                    activeOrderAt = now - 15 * 60_000L,
                ),
                keepAliveOn = true,
                nowMillis = now,
            ),
        )
        assertEquals(
            "约 1 小时 15 分后自动取消",
            BathMapper.autoCancelStatusOf(
                RawBathUiState(
                    autoCancelOn = true,
                    autoCancelMode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                    autoCancelMinutes = 90,
                    activeOrder = active,
                    activeOrderAt = now - 15 * 60_000L,
                ),
                keepAliveOn = true,
                nowMillis = now,
            ),
        )
        assertEquals(
            "即将自动取消",
            BathMapper.autoCancelStatusOf(
                RawBathUiState(
                    autoCancelOn = true,
                    autoCancelMode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
                    autoCancelMinutes = 45,
                    activeOrder = active,
                    activeOrderAt = now - 45 * 60_000L,
                ),
                keepAliveOn = true,
                nowMillis = now,
            ),
        )
        assertEquals(
            "洗完澡后 15 分钟自动取消",
            BathMapper.autoCancelStatusOf(
                RawBathUiState(
                    autoCancelOn = true,
                    autoCancelMode = BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN,
                    autoCancelMinutes = 15,
                ),
                keepAliveOn = true,
                nowMillis = now,
            ),
        )
        val waitingShowerRaw = RawBathUiState(
            autoCancelOn = true,
            autoCancelMode = BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN,
            autoCancelMinutes = 15,
            activeOrder = active,
        )
        assertEquals("等待第 1 笔浴室流水", BathMapper.autoCancelStatusOf(waitingShowerRaw, keepAliveOn = true, nowMillis = now))
        val waitingShowerUi = BathMapper.of(waitingShowerRaw, today, noon, nowMillis = now, keepAliveOn = true)
        assertTrue(waitingShowerUi.autoCancelCanCheckTrades)
        assertFalse(waitingShowerUi.autoCancelCanRetry)

        val showerCountdownRaw = waitingShowerRaw.copy(autoCancelDetectedAt = now - 5 * 60_000L)
        assertEquals(
            "已洗完澡 · 约 10 分钟后自动取消",
            BathMapper.autoCancelStatusOf(showerCountdownRaw, keepAliveOn = true, nowMillis = now),
        )
        val showerCountdownUi = BathMapper.of(showerCountdownRaw, today, noon, nowMillis = now, keepAliveOn = true)
        assertFalse(showerCountdownUi.autoCancelCanCheckTrades)
        assertFalse(showerCountdownUi.autoCancelCanRetry)

        val showerRetryRaw = showerCountdownRaw.copy(autoCancelStatus = "network-gate")
        assertEquals("需切移动数据执行取消", BathMapper.autoCancelStatusOf(showerRetryRaw, keepAliveOn = true, nowMillis = now))
        assertTrue(BathMapper.of(showerRetryRaw, today, noon, nowMillis = now, keepAliveOn = true).autoCancelCanRetry)

        val orderRetryRaw = RawBathUiState(
            autoCancelOn = true,
            autoCancelMode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN,
            autoCancelMinutes = 45,
            activeOrder = active,
            activeOrderAt = now - 50 * 60_000L,
            autoCancelStatus = "network-gate",
        )
        assertEquals("需切移动数据执行取消", BathMapper.autoCancelStatusOf(orderRetryRaw, keepAliveOn = true, nowMillis = now))
        assertTrue(BathMapper.of(orderRetryRaw, today, noon, nowMillis = now, keepAliveOn = true).autoCancelCanRetry)
        assertFalse(BathMapper.of(orderRetryRaw, today, noon, nowMillis = now, keepAliveOn = true).autoCancelCanCheckTrades)

        val pollErrRaw = waitingShowerRaw.copy(autoCancelStatus = "network-gate")
        assertEquals("需切移动数据查流水", BathMapper.autoCancelStatusOf(pollErrRaw, keepAliveOn = true, nowMillis = now))
        assertFalse(BathMapper.of(pollErrRaw, today, noon, nowMillis = now, keepAliveOn = true).autoCancelCanRetry)
        assertTrue(BathMapper.of(pollErrRaw, today, noon, nowMillis = now, keepAliveOn = true).autoCancelCanCheckTrades)

        assertTrue(BathMapper.lastCheckLabelOf(now).startsWith("上次检查 "))
        assertEquals("", BathMapper.lastCheckLabelOf(0L))
    }
}