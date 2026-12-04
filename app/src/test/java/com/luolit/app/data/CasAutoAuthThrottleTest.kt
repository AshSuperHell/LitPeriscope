package com.luolit.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动重登的节流判据。
 *
 * 背景：熔断（动态码 / 密码错）只管「明确的坏消息」。真正难挡的是
 * **登录成功、会话却没粘住** —— 学校刚发完票就把它踢了，于是每 15 分钟的探针
 * 各登一次，一天 96 次，每次都真解一遍滑块，而这条路上没有任何坏消息能触发熔断。
 *
 * 这两个纯函数就是那层兜底，所以单独测：它们一旦写反，表现是「悄悄登得太多」，
 * 界面上完全看不出来（只有诊断页的次数会涨）。
 */
class CasAutoAuthThrottleTest {

    private val now = 1_000_000_000L

    /* ---------------- 两次成功之间的最小间隔 ---------------- */

    @Test
    fun `刚成功过就不再登`() {
        assertTrue(CasAutoAuth.withinOkGap(now, now - 60_000L))
        assertTrue(CasAutoAuth.withinOkGap(now, now))
    }

    @Test
    fun `过了最小间隔才放行`() {
        // 边界取「恰好 20 分钟」：这个点必须放行，否则探针每 15 分钟一轮会被永久跳过
        assertFalse(CasAutoAuth.withinOkGap(now, now - CasAutoAuth.MIN_OK_GAP_MS))
        assertFalse(CasAutoAuth.withinOkGap(now, now - CasAutoAuth.MIN_OK_GAP_MS - 1))
    }

    @Test
    fun `没成功过不受限制`() {
        // lastOkAt 为 0 是「还没成功过」，不是「刚刚成功过」——
        // 这里写反会让全新安装的用户永远登不上
        assertFalse(CasAutoAuth.withinOkGap(now, 0L))
    }

    @Test
    fun `时钟回拨不算太近`() {
        // 差值为负说明系统时间被改过。按「太近」处理会让自动重登彻底停摆，
        // 按「不近」处理最多多登一次 —— 后者是可以接受的坏法
        assertFalse(CasAutoAuth.withinOkGap(now, now + 5 * 60_000L))
    }

    /* ---------------- 日上限 ---------------- */

    @Test
    fun `当天用满额度就停手`() {
        val today = "2026-12-05"
        assertTrue(CasAutoAuth.dailyCapReached(today, CasAutoAuth.MAX_LOGINS_PER_DAY, today))
        assertTrue(CasAutoAuth.dailyCapReached(today, CasAutoAuth.MAX_LOGINS_PER_DAY + 3, today))
    }

    @Test
    fun `没满还能试`() {
        val today = "2026-12-05"
        assertFalse(CasAutoAuth.dailyCapReached(today, CasAutoAuth.MAX_LOGINS_PER_DAY - 1, today))
        assertFalse(CasAutoAuth.dailyCapReached(today, 0, today))
    }

    @Test
    fun `换天自动恢复`() {
        // 记的是昨天，计数再大也不该挡住今天 —— 这条不成立的话，
        // 用户撞一次上限就永久失去自动重登，而界面上只会显示「已失效」
        assertFalse(CasAutoAuth.dailyCapReached("2026-12-04", 99, "2026-12-05"))
        // 从没写过（空串）也当作「不是今天」
        assertFalse(CasAutoAuth.dailyCapReached("", 99, "2026-12-05"))
    }

    @Test
    fun `上限是 8 次`() {
        // 正常一天 TGC 到期 2~3 次，8 次留足重试余量，同时把「成功却立刻掉线」
        // 那种死循环压到不可能。改这个数要同时想清楚探针频率（15 分钟一轮）
        assertTrue(CasAutoAuth.MAX_LOGINS_PER_DAY == 8)
        assertTrue(CasAutoAuth.MIN_OK_GAP_MS == 20 * 60_000L)
    }
}
