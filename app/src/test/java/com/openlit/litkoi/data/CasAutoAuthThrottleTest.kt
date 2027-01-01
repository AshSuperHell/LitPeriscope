package com.openlit.litkoi.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

//这两个纯函数就是那层兜底，所以单独测：它们一旦写反，表现是「悄悄登得太多」，界面上完全看不出来（只有诊断页的次数会涨）。
class CasAutoAuthThrottleTest {

    private val now = 1_000_000_000L


    @Test
    fun `刚成功过就不再登`() {
        assertTrue(CasAutoAuth.withinOkGap(now, now - 60_000L))
        assertTrue(CasAutoAuth.withinOkGap(now, now))
    }

    @Test
    fun `过了最小间隔才放行`() {
        //边界取「恰好 20 分钟」：这个点必须放行，否则探针每 15 分钟一轮会被永久跳过
        assertFalse(CasAutoAuth.withinOkGap(now, now - CasAutoAuth.MIN_OK_GAP_MS))
        assertFalse(CasAutoAuth.withinOkGap(now, now - CasAutoAuth.MIN_OK_GAP_MS - 1))
    }

    @Test
    fun `没成功过不受限制`() {
        assertFalse(CasAutoAuth.withinOkGap(now, 0L))
    }

    @Test
    fun `时钟回拨不算太近`() {
        assertFalse(CasAutoAuth.withinOkGap(now, now + 5 * 60_000L))
    }


    @Test
    fun `当天失败满额度就停手`() {
        val today = "2026-12-05"
        assertTrue(CasAutoAuth.dailyCapReached(today, CasAutoAuth.MAX_FAILED_LOGINS_PER_DAY, today))
        assertTrue(CasAutoAuth.dailyCapReached(today, CasAutoAuth.MAX_FAILED_LOGINS_PER_DAY + 3, today))
    }

    @Test
    fun `没满还能试`() {
        val today = "2026-12-05"
        assertFalse(CasAutoAuth.dailyCapReached(today, CasAutoAuth.MAX_FAILED_LOGINS_PER_DAY - 1, today))
        assertFalse(CasAutoAuth.dailyCapReached(today, 0, today))
    }

    @Test
    fun `换天自动恢复`() {
        assertFalse(CasAutoAuth.dailyCapReached("2026-12-04", 99, "2026-12-05"))
        assertFalse(CasAutoAuth.dailyCapReached("", 99, "2026-12-05"))
    }

    @Test
    fun `失败上限是 8 次`() {
        assertTrue(CasAutoAuth.MAX_FAILED_LOGINS_PER_DAY == 8)
        assertTrue(CasAutoAuth.MIN_OK_GAP_MS == 20 * 60_000L)
    }


    @Test
    fun `残留的旧会话未变化时不许复用`() {
        //协程自己刚拿到锁时两个值都没变，绝不能误判成「已有有效会话」
        assertFalse(
            CasAutoAuth.shouldReuseSessionAfterLock(
                okAtBeforeLock = now - 3_600_000L,
                currentOkAt = now - 3_600_000L,
                cardCookieBeforeLock = "JSESSIONID=old-expired",
                currentCardCookie = "JSESSIONID=old-expired",
            ),
        )
    }

    @Test
    fun `等锁期间别的协程完成自动重登时允许复用`() {
        assertTrue(
            CasAutoAuth.shouldReuseSessionAfterLock(
                okAtBeforeLock = now - 3_600_000L,
                currentOkAt = now,
                cardCookieBeforeLock = "JSESSIONID=old-expired",
                currentCardCookie = "JSESSIONID=old-expired",
            ),
        )
    }

    @Test
    fun `等锁期间别的协程换出新会话时允许复用`() {
        assertTrue(
            CasAutoAuth.shouldReuseSessionAfterLock(
                okAtBeforeLock = 0L,
                currentOkAt = 0L,
                cardCookieBeforeLock = "JSESSIONID=old-expired",
                currentCardCookie = "JSESSIONID=fresh-session",
            ),
        )
    }

    @Test
    fun `等锁期间会话被清空或无效时不复用`() {
        assertFalse(
            CasAutoAuth.shouldReuseSessionAfterLock(
                okAtBeforeLock = 0L,
                currentOkAt = 0L,
                cardCookieBeforeLock = "JSESSIONID=old-expired",
                currentCardCookie = "",
            ),
        )
        assertFalse(
            CasAutoAuth.shouldReuseSessionAfterLock(
                okAtBeforeLock = 0L,
                currentOkAt = 0L,
                cardCookieBeforeLock = "",
                currentCardCookie = "theme=light",
            ),
        )
    }


    @Test
    fun `未提交表单且无 TGC 时不把落地首页判成自动登录成功`() {
        assertFalse(CasAutoAuth.isVerifiedAutoLoginLanding(submitted = false, hasTgc = false))
        assertTrue(CasAutoAuth.isVerifiedAutoLoginLanding(submitted = true, hasTgc = false))
        assertTrue(CasAutoAuth.isVerifiedAutoLoginLanding(submitted = false, hasTgc = true))
        assertTrue(CasAutoAuth.isVerifiedAutoLoginLanding(submitted = true, hasTgc = true))
    }
}
