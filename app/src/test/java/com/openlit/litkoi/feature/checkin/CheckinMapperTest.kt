package com.openlit.litkoi.feature.checkin

import com.openlit.litkoi.model.CheckinUiState as RawCheckinUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

//这个页面最容易出的错不是画错，是把「不能签」笼统说成一句话。
//「不能签」有六种完全不同的原因，下一步动作各不相同：合成一句「暂不可签到」的结果是：请假的人天天看到红字以为系统坏了，扫码学校的人一直点一个永远失败的按钮。
class CheckinMapperTest {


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


    //cqfs == "1" 是扫码，我们代不了，只能打开官方页。
    @Test
    fun `cqfs 一为扫码`() {
        assertEquals(SignMode.QrCode, CheckinMapper.modeOf("1"))
    }

    @Test
    fun `cqfs 二为定位`() {
        assertEquals(SignMode.Location, CheckinMapper.modeOf("2"))
    }

    //接口没给的时候定位更常见；而且真去签时 CheckinController 还会再核对一次 canSign，不会误签。
    @Test
    fun `cqfs 为空按定位算`() {
        assertEquals(SignMode.Location, CheckinMapper.modeOf(""))
        assertEquals(SignMode.Location, CheckinMapper.modeOf("  "))
    }

    //其它值是未知，不能当成定位，否则会给出一个点了必失败的按钮。
    @Test
    fun `其它 cqfs 为未知`() {
        assertEquals(SignMode.Unknown, CheckinMapper.modeOf("3"))
        assertEquals(SignMode.Unknown, CheckinMapper.modeOf("qr"))
    }


    //顺序必须与 XsfwService.statusBadge() 一致，否则冷启动那一帧（读磁盘缓存） 与刷新后（读接口）会跳出两种说法。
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

    @Test
    fun `其它情况说不可签到`() {
        assertEquals("当前不可签到", CheckinMapper.statusTextOf(raw()))
    }

    @Test
    fun `接口给的徽标优先`() {
        val r = raw(canSign = true).copy(statusText = "接口说的")
        assertEquals("接口说的", CheckinMapper.of(r).statusText)
    }


    @Test
    fun `已签到带时刻`() {
        val r = raw(hasQd = true, qdsj = "21:03")
        assertEquals("今天 21:03 签到成功", CheckinMapper.statusDetailOf(r))
    }

    @Test
    fun `已签到没时刻时不说空括号`() {
        val r = raw(hasQd = true, qdsj = "")
        assertEquals("今天已完成签到", CheckinMapper.statusDetailOf(r))
    }

    //已正常归宿要说明「不用再签」，否则用户会找签到按钮。
    @Test
    fun `已正常归宿说不用再签`() {
        assertTrue(CheckinMapper.statusDetailOf(raw(isZcgs = true)).contains("不用再签"))
    }

    @Test
    fun `已记晚归说不用再签`() {
        assertTrue(CheckinMapper.statusDetailOf(raw(isWg = true)).contains("不用再签"))
    }

    @Test
    fun `请假说清状态`() {
        assertTrue(CheckinMapper.statusDetailOf(raw(isQj = true)).contains("请假"))
    }

    @Test
    fun `没加载时提示刷新`() {
        assertTrue(CheckinMapper.statusDetailOf(raw(loaded = false)).contains("下拉刷新"))
    }

    @Test
    fun `扫码签到说清去哪儿扫`() {
        val text = CheckinMapper.statusDetailOf(raw(cqfs = "1", inTime = false))
        assertTrue(text, text.contains("官方页"))
        assertTrue(text, text.contains("扫码"))
    }

    @Test
    fun `未知方式说走官方页`() {
        val text = CheckinMapper.statusDetailOf(raw(cqfs = "9"))
        assertTrue(text, text.contains("官方页"))
    }

    @Test
    fun `未到时段说到点会亮`() {
        assertTrue(CheckinMapper.statusDetailOf(raw(inTime = false)).contains("到点"))
    }

    //CheckinUiState.statusDetail 与 CheckinUiState.message 必须是两件事。
    @Test
    fun `回执不影响状态解释`() {
        val r = raw(canSign = true).copy(message = "签到失败：网络错误", messageErr = true)
        val state = CheckinMapper.of(r)
        assertEquals("签到失败：网络错误", state.message)
        assertEquals("在签到时段内，核对下面的位置后点签到", state.statusDetail)
    }


    @Test
    fun `签到中按钮说正在签到`() {
        val state = CheckinMapper.of(raw(canSign = true, signing = true))
        assertEquals("正在签到…", CheckinMapper.buttonLabelOf(state))
        assertFalse(CheckinMapper.buttonEnabledOf(state))
    }

    @Test
    fun `读取中按钮说正在读取`() {
        val state = CheckinMapper.of(raw(canSign = true, busy = true))
        assertEquals("正在读取状态…", CheckinMapper.buttonLabelOf(state))
        assertFalse(CheckinMapper.buttonEnabledOf(state))
    }

    //已签到，「今天已签到」，且不能点（点第二遍没意义）。
    @Test
    fun `已签到按钮不可点`() {
        val state = CheckinMapper.of(raw(hasQd = true))
        assertEquals("今天已签到", CheckinMapper.buttonLabelOf(state))
        assertFalse(CheckinMapper.buttonEnabledOf(state))
    }

    //这是兜底入口，不能因为 canSign == false 就灰掉。
    @Test
    fun `扫码签到按钮能点且走官方页`() {
        val state = CheckinMapper.of(raw(cqfs = "1"))
        assertEquals("打开官方查寝页扫码", CheckinMapper.buttonLabelOf(state))
        assertTrue(CheckinMapper.buttonEnabledOf(state))
        assertTrue(CheckinMapper.buttonOpensOfficial(state))
    }

    @Test
    fun `未知方式按钮走官方页`() {
        val state = CheckinMapper.of(raw(cqfs = "9"))
        assertEquals("打开官方查寝页", CheckinMapper.buttonLabelOf(state))
        assertTrue(CheckinMapper.buttonEnabledOf(state))
        assertTrue(CheckinMapper.buttonOpensOfficial(state))
    }

    @Test
    fun `定位签到按钮走应用内`() {
        assertFalse(CheckinMapper.buttonOpensOfficial(ready()))
    }

    @Test
    fun `不可签时按钮直接说原因`() {
        val state = CheckinMapper.of(raw(inTime = false))
        assertEquals("未到时段", CheckinMapper.buttonLabelOf(state))
    }

    @Test
    fun `就绪时按钮一键签到`() {
        assertEquals("一键签到", CheckinMapper.buttonLabelOf(ready()))
        assertTrue(CheckinMapper.buttonEnabledOf(ready()))
    }

    //在范围外，「不在签到范围内」，不能点。
    @Test
    fun `超出范围时按钮不可点`() {
        val state = ready(distanceMeters = 320, inRange = false)
        assertEquals("不在签到范围内", CheckinMapper.buttonLabelOf(state))
        assertFalse(CheckinMapper.buttonEnabledOf(state))
    }

    @Test
    fun `没定位时按钮提示先定位`() {
        val state = ready(distanceMeters = null, inRange = null)
        assertEquals("先获取当前位置", CheckinMapper.buttonLabelOf(state))
        assertFalse(CheckinMapper.buttonEnabledOf(state))
    }

    @Test
    fun `未绑定时按钮不可点`() {
        val state = CheckinMapper.of(raw(bound = false, canSign = true))
        assertFalse(CheckinMapper.buttonEnabledOf(state))
    }


    @Test
    fun `在范围内的距离说明`() {
        assertEquals(
            "1 号宿舍楼 · 距此 12 米（允许 100 米内）",
            ready(distanceMeters = 12, inRange = true).distanceLabel,
        )
    }

    @Test
    fun `超出范围的距离说明`() {
        assertEquals(
            "1 号宿舍楼 · 距此 320 米，超出 100 米",
            ready(distanceMeters = 320, inRange = false).distanceLabel,
        )
    }

    @Test
    fun `不知道范围时只报距离`() {
        assertEquals("1 号宿舍楼 · 距此 12 米", ready(distanceMeters = 12, inRange = null).distanceLabel)
    }

    @Test
    fun `没定位时不画距离行`() {
        assertNull(ready(distanceMeters = null, inRange = null).distanceLabel)
    }


    @Test
    fun `未绑定时底部说去绑卡`() {
        val text = CheckinMapper.footerOf(CheckinMapper.of(raw(bound = false)))
        assertTrue(text != null && text.contains("统一身份"))
    }

    @Test
    fun `已签到没有底部说明`() {
        assertNull(CheckinMapper.footerOf(CheckinMapper.of(raw(hasQd = true, qdsj = "21:03"))))
    }

    @Test
    fun `扫码签到底部说代不了`() {
        val text = CheckinMapper.footerOf(CheckinMapper.of(raw(cqfs = "1")))
        assertTrue(text != null && text.contains("代不了"))
    }

    @Test
    fun `超出范围底部说走回去`() {
        val state = ready(distanceMeters = 320, inRange = false)
        val text = CheckinMapper.footerOf(state)
        assertTrue(text != null && text.contains("100 米"))
    }

    @Test
    fun `精度差时提醒`() {
        val state = ready(accuracyMeters = 120)
        val text = CheckinMapper.footerOf(state)
        assertTrue(text != null && text.contains("精度"))
    }

    @Test
    fun `正常时没有底部说明`() {
        assertNull(CheckinMapper.footerOf(ready()))
    }


    @Test
    fun `就绪时可提交`() {
        assertTrue(ready().canSubmit)
    }

    //不是定位签到就不能「应用内提交」，哪怕 canSign 是 true。
    @Test
    fun `扫码签到不可应用内提交`() {
        val state = CheckinMapper.of(
            raw(cqfs = "1", canSign = true, distanceMeters = 12, inRange = true, allowMeters = 100),
        )
        assertFalse(state.canSubmit)
    }

    //超范围不可提交。
    @Test
    fun `超范围不可提交`() {
        assertFalse(ready(inRange = false).canSubmit)
    }

    //正在签到不可重复提交。
    @Test
    fun `签到中不可重复提交`() {
        val state = CheckinMapper.of(
            raw(canSign = true, signing = true, distanceMeters = 12, inRange = true, allowMeters = 100),
        )
        assertFalse(state.canSubmit)
    }
}