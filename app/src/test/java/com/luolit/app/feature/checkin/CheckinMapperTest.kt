package com.luolit.app.feature.checkin

import com.luolit.app.model.CheckinUiState as RawCheckinUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 查寝 mapper 的单元测试。
 *
 * 这个页面最容易出的错不是画错，是**把「不能签」笼统说成一句话**。
 * 「不能签」有六种完全不同的原因，下一步动作各不相同：
 *
 * | 原因 | 用户该做什么 |
 * |---|---|
 * | 已签到 / 已正常归宿 / 已记晚归 | 什么都不用做 |
 * | 离校请假 | 什么都不用做 |
 * | 非考勤日 | 什么都不用做 |
 * | 未到时段 | 等到点 |
 * | 扫码签到 | 到现场用官方页扫 |
 * | 不在范围内 | 走到范围内 |
 *
 * 合成一句「暂不可签到」的结果是：请假的人天天看到红字以为系统坏了，
 * 扫码学校的人一直点一个永远失败的按钮。
 */
class CheckinMapperTest {

    // -- 夹具 ------------------------------------------------------------- //

    private fun raw(
        bound: Boolean = true,
        busy: Boolean = false,
        locating: Boolean = false,
        signing: Boolean = false,
        loaded: Boolean = true,
        cqfs: String = "2",
        inDate: Boolean = true,
        inTime: Boolean = true,
        hasQd: Boolean = false,
        qdsj: String = "",
        isZcgs: Boolean = false,
        isWg: Boolean = false,
        isQj: Boolean = false,
        isCqmd: Boolean = true,
        canSign: Boolean = false,
        nearestName: String = "1 号宿舍楼",
        distanceMeters: Int? = null,
        allowMeters: Int? = null,
        inRange: Boolean? = null,
        accuracyMeters: Int? = null,
    ) = RawCheckinUiState(
        bound = bound,
        busy = busy,
        locating = locating,
        signing = signing,
        loaded = loaded,
        cqfs = cqfs,
        inDate = inDate,
        inTime = inTime,
        hasQd = hasQd,
        qdsj = qdsj,
        isZcgs = isZcgs,
        isWg = isWg,
        isQj = isQj,
        isCqmd = isCqmd,
        canSign = canSign,
        nearestName = nearestName,
        distanceMeters = distanceMeters,
        allowMeters = allowMeters,
        inRange = inRange,
        accuracyMeters = accuracyMeters,
    )

    /** 一切就绪、可以签。 */
    private fun ready(
        distanceMeters: Int? = 12,
        inRange: Boolean? = true,
        accuracyMeters: Int? = 8,
    ) = CheckinMapper.of(
        raw(
            canSign = true,
            distanceMeters = distanceMeters,
            allowMeters = 100,
            inRange = inRange,
            accuracyMeters = accuracyMeters,
        ),
    )

    // -- 签到方式 ---------------------------------------------------------- //

    /** `cqfs == "1"` 是扫码 —— 我们代不了，只能打开官方页。 */
    @Test
    fun `cqfs 一为扫码`() {
        assertEquals(SignMode.QrCode, CheckinMapper.modeOf("1"))
    }

    /** `cqfs == "2"` 是定位 —— 能在应用内一键完成。 */
    @Test
    fun `cqfs 二为定位`() {
        assertEquals(SignMode.Location, CheckinMapper.modeOf("2"))
    }

    /**
     * 空 `cqfs` 按定位算。
     *
     * 接口没给的时候定位更常见；而且真去签时 `CheckinController` 还会再核对
     * 一次 `canSign`，不会误签。
     */
    @Test
    fun `cqfs 为空按定位算`() {
        assertEquals(SignMode.Location, CheckinMapper.modeOf(""))
        assertEquals(SignMode.Location, CheckinMapper.modeOf("  "))
    }

    /** 其它值是未知 —— 不能当成定位，否则会给出一个点了必失败的按钮。 */
    @Test
    fun `其它 cqfs 为未知`() {
        assertEquals(SignMode.Unknown, CheckinMapper.modeOf("3"))
        assertEquals(SignMode.Unknown, CheckinMapper.modeOf("qr"))
    }

    // -- 状态徽标：顺序不能换 ------------------------------------------------ //

    /**
     * 「已签到」压过一切。
     *
     * 签到成功后接口常同时给 `hasQd` 与 `isZcgs`，先说哪一个决定用户看到什么。
     * 顺序必须与 `XsfwService.statusBadge()` 一致，否则冷启动那一帧（读磁盘缓存）
     * 与刷新后（读接口）会跳出两种说法。
     */
    @Test
    fun `已签到优先于正常归宿`() {
        val r = raw(hasQd = true, isZcgs = true)
        assertEquals("已签到", CheckinMapper.statusTextOf(r))
    }

    @Test
    fun `已正常归宿`() {
        assertEquals("已正常归宿", CheckinMapper.statusTextOf(raw(isZcgs = true)))
    }

    @Test
    fun `已记晚归`() {
        assertEquals("已记晚归", CheckinMapper.statusTextOf(raw(isWg = true)))
    }

    @Test
    fun `离校请假`() {
        assertEquals("离校请假", CheckinMapper.statusTextOf(raw(isQj = true)))
    }

    /** 还没读到状态时不能说「今天不用签」—— 那是没读到，不是不用签。 */
    @Test
    fun `没加载时不说不用签`() {
        assertEquals("还没读到状态", CheckinMapper.statusTextOf(raw(loaded = false)))
    }

    @Test
    fun `非考勤日`() {
        assertEquals("非考勤日", CheckinMapper.statusTextOf(raw(inDate = false)))
    }

    @Test
    fun `不在名单`() {
        val r = raw(isCqmd = false)
        assertEquals("不在名单", CheckinMapper.statusTextOf(r))
        assertTrue(CheckinMapper.statusDetailOf(r).contains("不在查寝名单"))
    }

    @Test
    fun `未到时段`() {
        assertEquals("未到时段", CheckinMapper.statusTextOf(raw(inTime = false)))
    }

    @Test
    fun `可立即签到`() {
        assertEquals("可立即签到", CheckinMapper.statusTextOf(raw(canSign = true)))
    }

    /** 都不是、也不能签 —— 兜底那一句。 */
    @Test
    fun `其它情况说不可签到`() {
        assertEquals("当前不可签到", CheckinMapper.statusTextOf(raw()))
    }

    /** 接口自己给了 statusText 时用它，不覆盖。 */
    @Test
    fun `接口给的徽标优先`() {
        val r = raw(canSign = true).copy(statusText = "接口说的")
        assertEquals("接口说的", CheckinMapper.of(r).statusText)
    }

    // -- 状态解释：与回执严格分开 -------------------------------------------- //

    /** 已签到时带上时刻，让用户确认「几点签的」。 */
    @Test
    fun `已签到带时刻`() {
        val r = raw(hasQd = true, qdsj = "21:03")
        assertEquals("今天 21:03 签到成功", CheckinMapper.statusDetailOf(r))
    }

    /** 有签到标记但没有时刻时说「已完成」，不硬拼一个空括号。 */
    @Test
    fun `已签到没时刻时不说空括号`() {
        val r = raw(hasQd = true, qdsj = "")
        assertEquals("今天已完成签到", CheckinMapper.statusDetailOf(r))
    }

    /** 已正常归宿要说明「不用再签」—— 否则用户会找签到按钮。 */
    @Test
    fun `已正常归宿说不用再签`() {
        assertTrue(CheckinMapper.statusDetailOf(raw(isZcgs = true)).contains("不用再签"))
    }

    /** 晚归同样不用再签。 */
    @Test
    fun `已记晚归说不用再签`() {
        assertTrue(CheckinMapper.statusDetailOf(raw(isWg = true)).contains("不用再签"))
    }

    /** 请假要说清是「请假状态」，不是系统故障。 */
    @Test
    fun `请假说清状态`() {
        assertTrue(CheckinMapper.statusDetailOf(raw(isQj = true)).contains("请假"))
    }

    /** 没加载时提示下拉刷新，这是唯一的用户动作。 */
    @Test
    fun `没加载时提示刷新`() {
        assertTrue(CheckinMapper.statusDetailOf(raw(loaded = false)).contains("下拉刷新"))
    }

    /** 扫码签到要说清「要到现场用官方页扫」，这是唯一的用户动作。 */
    @Test
    fun `扫码签到说清去哪儿扫`() {
        val text = CheckinMapper.statusDetailOf(raw(cqfs = "1", inTime = false))
        assertTrue(text, text.contains("官方页"))
        assertTrue(text, text.contains("扫码"))
    }

    /** 未知方式说走官方页。 */
    @Test
    fun `未知方式说走官方页`() {
        val text = CheckinMapper.statusDetailOf(raw(cqfs = "9"))
        assertTrue(text, text.contains("官方页"))
    }

    /** 未到时段要说「到点后会亮」，让用户知道可以等。 */
    @Test
    fun `未到时段说到点会亮`() {
        assertTrue(CheckinMapper.statusDetailOf(raw(inTime = false)).contains("到点"))
    }

    /**
     * [CheckinUiState.statusDetail] 与 [CheckinUiState.message] 必须是两件事。
     *
     * `message` 是上一次操作的回执（会一直留着），`statusDetail` 是当下客观状态。
     * 混用会出现「签到成功」下面还写着「未到时段」这种自相矛盾的画面。
     */
    @Test
    fun `回执不影响状态解释`() {
        val r = raw(canSign = true).copy(message = "签到失败：网络错误", messageErr = true)
        val state = CheckinMapper.of(r)
        assertEquals("签到失败：网络错误", state.message)
        assertEquals("在签到时段内，核对下面的位置后点签到", state.statusDetail)
    }

    // -- 按钮：六种状态六种说法 ---------------------------------------------- //

    /** 正在签到。 */
    @Test
    fun `签到中按钮说正在签到`() {
        val state = CheckinMapper.of(raw(canSign = true, signing = true))
        assertEquals("正在签到…", CheckinMapper.buttonLabelOf(state))
        assertFalse(CheckinMapper.buttonEnabledOf(state))
    }

    /** 正在读状态。 */
    @Test
    fun `读取中按钮说正在读取`() {
        val state = CheckinMapper.of(raw(canSign = true, busy = true))
        assertEquals("正在读取状态…", CheckinMapper.buttonLabelOf(state))
        assertFalse(CheckinMapper.buttonEnabledOf(state))
    }

    /** 已签到 → 「今天已签到」，且不能点（点第二遍没意义）。 */
    @Test
    fun `已签到按钮不可点`() {
        val state = CheckinMapper.of(raw(hasQd = true))
        assertEquals("今天已签到", CheckinMapper.buttonLabelOf(state))
        assertFalse(CheckinMapper.buttonEnabledOf(state))
    }

    /**
     * 扫码签到 → 「打开官方查寝页扫码」，且**能点**。
     *
     * 这是兜底入口，不能因为 `canSign == false` 就灰掉。
     */
    @Test
    fun `扫码签到按钮能点且走官方页`() {
        val state = CheckinMapper.of(raw(cqfs = "1"))
        assertEquals("打开官方查寝页扫码", CheckinMapper.buttonLabelOf(state))
        assertTrue(CheckinMapper.buttonEnabledOf(state))
        assertTrue(CheckinMapper.buttonOpensOfficial(state))
    }

    /** 未知方式同样走官方页。 */
    @Test
    fun `未知方式按钮走官方页`() {
        val state = CheckinMapper.of(raw(cqfs = "9"))
        assertEquals("打开官方查寝页", CheckinMapper.buttonLabelOf(state))
        assertTrue(CheckinMapper.buttonEnabledOf(state))
        assertTrue(CheckinMapper.buttonOpensOfficial(state))
    }

    /** 定位签到走应用内。 */
    @Test
    fun `定位签到按钮走应用内`() {
        assertFalse(CheckinMapper.buttonOpensOfficial(ready()))
    }

    /** 不在时段内时，按钮文字就是那个原因，不是笼统的「签到」。 */
    @Test
    fun `不可签时按钮直接说原因`() {
        val state = CheckinMapper.of(raw(inTime = false))
        assertEquals("未到时段", CheckinMapper.buttonLabelOf(state))
    }

    /** 在范围内 + 时段内 → 「一键签到」，能点。 */
    @Test
    fun `就绪时按钮一键签到`() {
        assertEquals("一键签到", CheckinMapper.buttonLabelOf(ready()))
        assertTrue(CheckinMapper.buttonEnabledOf(ready()))
    }

    /** 在范围外 → 「不在签到范围内」，不能点。让用户白点一次再报错不如先说清。 */
    @Test
    fun `超出范围时按钮不可点`() {
        val state = ready(distanceMeters = 320, inRange = false)
        assertEquals("不在签到范围内", CheckinMapper.buttonLabelOf(state))
        assertFalse(CheckinMapper.buttonEnabledOf(state))
    }

    /** 还没定位 → 「先获取当前位置」，不能点（不能盲签）。 */
    @Test
    fun `没定位时按钮提示先定位`() {
        val state = ready(distanceMeters = null, inRange = null)
        assertEquals("先获取当前位置", CheckinMapper.buttonLabelOf(state))
        assertFalse(CheckinMapper.buttonEnabledOf(state))
    }

    /** 未绑定 → 能签也不给点（会话都没有）。 */
    @Test
    fun `未绑定时按钮不可点`() {
        val state = CheckinMapper.of(raw(bound = false, canSign = true))
        assertFalse(CheckinMapper.buttonEnabledOf(state))
    }

    // -- 距离文案 ---------------------------------------------------------- //

    /** 在范围内 → 说清允许多少米。 */
    @Test
    fun `在范围内的距离说明`() {
        assertEquals(
            "1 号宿舍楼 · 距此 12 米（允许 100 米内）",
            ready(distanceMeters = 12, inRange = true).distanceLabel,
        )
    }

    /** 超范围 → 不说「允许 100 米内」那种像鼓励的话，直接说超出多少。 */
    @Test
    fun `超出范围的距离说明`() {
        assertEquals(
            "1 号宿舍楼 · 距此 320 米，超出 100 米",
            ready(distanceMeters = 320, inRange = false).distanceLabel,
        )
    }

    /** 不知道在不在范围内时只报距离，不猜。 */
    @Test
    fun `不知道范围时只报距离`() {
        assertEquals("1 号宿舍楼 · 距此 12 米", ready(distanceMeters = 12, inRange = null).distanceLabel)
    }

    /** 没定位时整行不画（null），不摆一个「距此 — 米」的空壳。 */
    @Test
    fun `没定位时不画距离行`() {
        assertNull(ready(distanceMeters = null, inRange = null).distanceLabel)
    }

    // -- 底部说明 ---------------------------------------------------------- //

    /** 未绑定要说清去哪儿绑。 */
    @Test
    fun `未绑定时底部说去绑卡`() {
        val text = CheckinMapper.footerOf(CheckinMapper.of(raw(bound = false)))
        assertTrue(text != null && text.contains("统一身份"))
    }

    /** 已签完就不再劝人做任何事 —— 那是噪音，还会让人怀疑没签上。 */
    @Test
    fun `已签到没有底部说明`() {
        assertNull(CheckinMapper.footerOf(CheckinMapper.of(raw(hasQd = true, qdsj = "21:03"))))
    }

    /** 扫码签到要说清「应用里代不了」。 */
    @Test
    fun `扫码签到底部说代不了`() {
        val text = CheckinMapper.footerOf(CheckinMapper.of(raw(cqfs = "1")))
        assertTrue(text != null && text.contains("代不了"))
    }

    /** 超范围要说清允许范围，给出可执行的下一步。 */
    @Test
    fun `超出范围底部说走回去`() {
        val state = ready(distanceMeters = 320, inRange = false)
        val text = CheckinMapper.footerOf(state)
        assertTrue(text != null && text.contains("100 米"))
    }

    /** 定位精度太差要提醒 —— 这解释「明明在楼里却说到范围外」。 */
    @Test
    fun `精度差时提醒`() {
        val state = ready(accuracyMeters = 120)
        val text = CheckinMapper.footerOf(state)
        assertTrue(text != null && text.contains("精度"))
    }

    /** 一切正常时没有底部说明，页面干净。 */
    @Test
    fun `正常时没有底部说明`() {
        assertNull(CheckinMapper.footerOf(ready()))
    }

    // -- canSubmit：页面自己不再判一遍 ---------------------------------------- //

    /**
     * 端到端可提交：绑定 + 能签 + 定位签到 + 在范围内。
     *
     * 这个字段是给页面的「按钮亮不亮」用的；`CheckinController` 提交前仍会再核一遍
     * （缓存的坐标可能是十分钟前的），两处判断是有意的冗余。
     */
    @Test
    fun `就绪时可提交`() {
        assertTrue(ready().canSubmit)
    }

    /** 不是定位签到就不能「应用内提交」，哪怕 canSign 是 true。 */
    @Test
    fun `扫码签到不可应用内提交`() {
        val state = CheckinMapper.of(
            raw(cqfs = "1", canSign = true, distanceMeters = 12, inRange = true, allowMeters = 100),
        )
        assertFalse(state.canSubmit)
    }

    /** 超范围不可提交。 */
    @Test
    fun `超范围不可提交`() {
        assertFalse(ready(inRange = false).canSubmit)
    }

    /** 正在签到不可重复提交。 */
    @Test
    fun `签到中不可重复提交`() {
        val state = CheckinMapper.of(
            raw(canSign = true, signing = true, distanceMeters = 12, inRange = true, allowMeters = 100),
        )
        assertFalse(state.canSubmit)
    }
}