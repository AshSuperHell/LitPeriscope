package com.luolit.app.feature.bath

import com.luolit.app.core.data.campus.BathService
import com.luolit.app.core.data.campus.WaterValveService
import com.luolit.app.model.BathUiState as RawBathUiState
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 澡堂 mapper 的单元测试。
 *
 * 这一层不画像素，但它决定页面**说什么话**，而澡堂页最容易在这三处骗人：
 *
 *  1. **过期时段还给选** —— 点了必然下单失败，还把「现在能约什么」搞乱。
 *     判断必须用**结束时刻**：13:50 时 13:00-14:00 那一场还能进。
 *  2. **过期的用水码还摆着** —— 用户拿着刷不开的码去澡堂，比页面空着更糟。
 *     「还剩 0 分钟」也是同一类错误，必须说成空串。
 *  3. **「今天约不了」和「没登录」说成同一句** —— 前者等明天，后者去绑定，
 *     下一步动作完全不同。
 *
 * 时间一律从参数传入，所以这些都能断言。
 */
class BathMapperTest {

    // -- 夹具 ------------------------------------------------------------- //

    /** 2026-12-04 是周五。固定它，避免测试跟着当天日期漂。 */
    private val today = LocalDate.of(2026, 12, 4)

    private fun room(
        code: String = "BH01",
        name: String = "第一浴室",
        // 接口字段原样传，不传中文 —— 夹具也要按真实取值来，否则测不到换算那一步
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

    /** 12:00 —— 上午，三条时段都还没到。 */
    private val noon = 12 * 60

    // -- 时段过滤：用结束时刻判 --------------------------------------------- //

    /**
     * 13:50 时「13:00-14:00」必须还在列表里。
     *
     * 这是最容易写错的一条：按开始时刻判会把它藏起来，而它恰恰是当下唯一能用的那一场。
     */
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

    /** 14:00 整点，13:00-14:00 已经结束，必须藏掉。 */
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

    /**
     * 全天时段都过了、且没有进行中的订单时，列表为空。
     *
     * 空列表是「今天约不了」的信号，`summaryOf` 靠它说话 —— 不能留一两个已过时段
     * 让用户以为还能点。
     */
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

    /**
     * 有进行中的订单时，即使时段都过了也保留原始列表。
     *
     * 理由：那张用水码对应的时段就在这个列表里，藏掉它会让「用水码是哪一场」
     * 无处可查。这一条是刻意的例外，不是漏判。
     */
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

    /** 解析不了的时段串不该被误判成「已过」—— 脏数据不该让整行消失。 */
    @Test
    fun `时段格式不对时不隐藏`() {
        assertFalse(BathMapper.slotPassed("全天", noon))
        assertFalse(BathMapper.slotPassed("18:00", noon))
    }

    // -- 剩余时间：三条早退都要给空串 --------------------------------------- //

    /**
     * 还没开始 → 空串。
     *
     * 在澡堂门口等的时候，「还剩 40 分钟」是废话；那一行已经写了时段本身。
     */
    @Test
    fun `还没开始不给剩余时间`() {
        assertEquals("", BathMapper.remainingOf("18:00", "18:30", noon))
    }

    /**
     * 已经结束 → 空串，**不是「还剩 0 分钟」**。
     *
     * 「还剩 0 分钟」会让人以为还能刷。这一条是这一层的核心断言。
     */
    @Test
    fun `已结束不说还剩零分钟`() {
        val at19h00 = 19 * 60
        assertEquals("", BathMapper.remainingOf("18:00", "18:30", at19h00))
        // 结束时刻那一刻同样算结束
        assertEquals("", BathMapper.remainingOf("18:00", "18:30", 18 * 60 + 30))
    }

    /** 时间串解析不了 → 空串，不猜。 */
    @Test
    fun `时间解析不了不给剩余时间`() {
        assertEquals("", BathMapper.remainingOf("", "18:30", noon))
        assertEquals("", BathMapper.remainingOf("18:00", "abc", noon))
    }

    /** 进行中 → 「还剩 N 分钟」。 */
    @Test
    fun `进行中给分钟数`() {
        val at18h10 = 18 * 60 + 10
        assertEquals("还剩 20 分钟", BathMapper.remainingOf("18:00", "18:30", at18h10))
    }

    /** 超过一小时说「N 小时 M 分」，不说「还剩 90 分钟」。 */
    @Test
    fun `超过一小时给小时与分钟`() {
        val at18h00 = 18 * 60
        assertEquals("还剩 1 小时 30 分", BathMapper.remainingOf("18:00", "19:30", at18h00))
    }

    // -- 展示用时段格式化 -------------------------------------------------- //

    /** 展示用 en dash，接口传的那份仍是短横线（在 data 层，不在这里改）。 */
    @Test
    fun `时段用 en dash 连接`() {
        assertEquals("14:00 – 14:30", BathMapper.rangeOf("14:00", "14:30"))
        assertEquals("14:00 – 14:30", BathMapper.rangeOf("14:00:00", "14:30:00"))
    }

    /** 单边缺失时只给一边，不硬拼成「– 14:30」。 */
    @Test
    fun `时段只有一边时只给一边`() {
        assertEquals("14:30", BathMapper.rangeOf("", "14:30"))
        assertEquals("14:00", BathMapper.rangeOf("14:00", ""))
        assertEquals("", BathMapper.rangeOf("", ""))
    }

    /** 带前导零的时间保持两位小时，不写成「9:05」。 */
    @Test
    fun `小时补零`() {
        assertEquals("09:05 – 09:35", BathMapper.rangeOf("9:05", "9:35"))
    }

    // -- 日期标签 ---------------------------------------------------------- //

    @Test
    fun `日期标签认今天明天昨天`() {
        assertEquals("今天", BathMapper.dateLabelOf("2026-12-04", today))
        assertEquals("明天", BathMapper.dateLabelOf("2026-12-05", today))
        assertEquals("昨天", BathMapper.dateLabelOf("2026-12-03", today))
        assertEquals("12月1日", BathMapper.dateLabelOf("2026-12-01", today))
    }

    /**
     * 解析不了的日期原样给。
     *
     * 不能假装是今天 —— 那会让一条 11 月的旧预约看起来正当期。
     */
    @Test
    fun `脏日期原样返回`() {
        assertEquals("", BathMapper.dateLabelOf("", today))
        assertEquals("下周三", BathMapper.dateLabelOf("下周三", today))
    }

    /** 带时间的日期串只取前 10 位。 */
    @Test
    fun `带时间的日期只认日期部分`() {
        assertEquals("今天", BathMapper.dateLabelOf("2026-12-04 18:00:00", today))
    }

    // -- 历史限制 ---------------------------------------------------------- //

    /** 历史最多 6 条：更早的没有操作价值，只会把页面撑长。 */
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

    /** 「取消」与「退订」都算已取消 —— 那一行要换颜色。 */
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

    // -- 顶部摘要：六种情况六种说法 ------------------------------------------ //

    /** 没登录 → 说去绑定，而不是「暂无可预约时段」。 */
    @Test
    fun `未绑定时摘要说绑定`() {
        assertTrue(BathMapper.summaryOf(BathUiState(bound = false), noon).contains("绑定"))
    }

    /** 有进行中的订单 → 说正在使用，别劝人再约一场。 */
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

    /** 还没拉到过列表 → 说还没读到，不能说「今天没有开放的浴室」。 */
    @Test
    fun `没加载时摘要说还没读到`() {
        assertTrue(BathMapper.summaryOf(BathUiState(bound = true, loaded = false), noon).contains("还没读到"))
    }

    /** 拉到过、但列表为空 → 今天没有开放的浴室。 */
    @Test
    fun `列表为空时摘要说没开放`() {
        assertTrue(BathMapper.summaryOf(BathUiState(bound = true, loaded = true), noon).contains("没有开放"))
    }

    /** 全天时段都过 → 说都过了，并带上明天什么时候开。 */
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

    /** 选中了浴室、空位还没查回来 → 说正在查，不说 0 个空位。 */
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

    /** 空位为 0 → 说满了。 */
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

    /**
     * **摘要里不报空位数字。**
     *
     * 横幅在页面最上面、`maxLines = 1`。曾经把「18:00 – 18:30 这一场还有 126 个空位」
     * 塞进这一行，真机上被截成「00:00 – 23:59 这一场还有 126 …」——
     * 数字没读到，那串时间反倒像开放时间。空位数改由 [BathMapper.emptyStateOf]
     * 挂在时段行上。
     */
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

    /** 空位数字改由时段行说，而且带上单位。 */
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

    /** 满了时说满了，不说「还有 0 个空位」。 */
    @Test
    fun `空位为零时专门文案说满了`() {
        val state = BathUiState(selectedCode = "BH01", selectedSlot = "18:00-18:30", freeTerminals = 0)
        assertEquals("这一场满了", BathMapper.emptyStateOf(state))
    }

    /** 正在查时说正在查。 */
    @Test
    fun `查空位时专门文案说正在查`() {
        val state = BathUiState(selectedCode = "BH01", selectedSlot = "18:00-18:30", terminalsBusy = true)
        assertTrue(BathMapper.emptyStateOf(state).contains("正在查"))
    }

    /** 还没查过（freeTerminals 为 null）时给空串，界面据此不画副标题。 */
    @Test
    fun `没查过空位时不给文案`() {
        val state = BathUiState(selectedCode = "BH01", selectedSlot = "18:00-18:30")
        assertEquals("", BathMapper.emptyStateOf(state))
    }

    // -- 默认浴室与选中项 -------------------------------------------------- //

    /** 落盘默认为空时，用当前选中项顶上，避免那一行没有任何一颗星是亮的。 */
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

    /** 只有与默认码相等的才亮星。 */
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

    /** 默认码空串时没有任何一间是默认 —— 不能靠「code 也是空串」蒙对。 */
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

    // -- 当前订单 ---------------------------------------------------------- //

    /** 用水码原样搬过来，不做格式化 —— 那是要照着念的六位数字。 */
    @Test
    fun `用水码原样保留`() {
        val raw = RawBathUiState(bound = true, loaded = true, activeOrder = order(code = "482913"))
        val state = BathMapper.of(raw, today, noon)
        assertEquals("482913", state.active?.code)
        assertEquals("20261204001", state.active?.orderNo)
        assertEquals("第一浴室", state.active?.roomName)
    }

    /** 没有订单时 active 是 null，不是空壳对象。 */
    @Test
    fun `没有订单时为空`() {
        val raw = RawBathUiState(bound = true, loaded = true)
        assertNull(BathMapper.of(raw, today, noon).active)
    }

    // -- 浴室的性别不上界面 -------------------------------------------------- //
    //
    // 界面模型里**没有**性别字段，这条测试守住它：接口的 `sex` 是 "0"/"1" 这种码，
    // 界面上没法自查，标错了会把用户引到错误的浴室 —— 真机上就有人照着
    // 「开元校区第二浴池 · 女」去找男浴，而那一间的名字里根本没写性别。
    //
    // 用反射读字段，比「现在没人读它」这种口头约定更硬：以后谁再把 sex 加回
    // BathroomUi 想画到界面上，这条会立刻红。

    @Test
    fun `浴室界面模型不带性别字段`() {
        val names = BathroomUi::class.java.declaredFields.map { it.name }
        assertFalse("BathroomUi 不该有性别字段：$names", names.any { it.contains("sex", ignoreCase = true) })
    }

    /** 浴室行展示的只有名字、开放时间、场次 —— 名字里的男女由名字自身承担。 */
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

    // -- 绑定设备与远程开阀状态 -------------------------------------------- //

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
}