package com.openlit.litkoi.data.campus

import com.openlit.litkoi.data.CasAutoAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SsoRenewTest {

    @Test
    fun `冷却与防抖跳过不判登录失效`() {
        val cooldown = skippedRenewException(reason = "cooldown", transient = true, blockedReason = "")
        assertFalse(cooldown.auth)
        assertTrue(cooldown.message.orEmpty().contains("冷却"))

        val burst = skippedRenewException(reason = "burst-dedup", transient = true, blockedReason = "")
        assertFalse(burst.auth)
        assertTrue(burst.message.orEmpty().contains("冷却"))

        val recentOk = skippedRenewException(reason = "recent-ok", transient = true, blockedReason = "")
        assertFalse(recentOk.auth)
        assertTrue(recentOk.message.orEmpty().contains("稍后再试"))
    }

    @Test
    fun `当日失败达上限保留真实原因并提示重新登录`() {
        val capMsg = "今天自动重登失败已达上限（8 次），请手动登录"
        val err = skippedRenewException(reason = capMsg, transient = true, blockedReason = "")
        assertTrue(err.auth)
        assertEquals(capMsg, err.message)
    }

    @Test
    fun `风控熔断或无凭证时按登录失效处理`() {
        val dynamic = skippedRenewException(
            reason = CasAutoAuth.BLOCKED_DYNAMIC_CODE,
            transient = false,
            blockedReason = CasAutoAuth.BLOCKED_DYNAMIC_CODE,
        )
        assertTrue(dynamic.auth)
        assertEquals(CasAutoAuth.blockedMessage(CasAutoAuth.BLOCKED_DYNAMIC_CODE), dynamic.message)

        val noCreds = skippedRenewException(reason = "no-creds", transient = false, blockedReason = "")
        assertTrue(noCreds.auth)
        assertEquals("校园卡登录已失效，请重新绑定", noCreds.message)
    }
}
