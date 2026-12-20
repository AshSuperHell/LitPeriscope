package com.luolit.app.core.data.card

import com.luolit.app.core.data.net.ApiException
import java.time.LocalDate
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardTradeServiceTest {

    @Test
    fun `构建请求体包含起止日期与默认500条`() {
        val body = CardTradeService.buildRequestBody(
            openId = "OPENID_DEMO",
            beginDate = LocalDate.of(2026, 11, 15),
            endDate = LocalDate.of(2026, 12, 15),
        )
        assertEquals("2026-11-15", body["beginDate"]?.jsonPrimitive?.content)
        assertEquals("2026-12-15", body["endDate"]?.jsonPrimitive?.content)
        assertEquals("OPENID_DEMO", body["openid"]?.jsonPrimitive?.content)
        assertEquals("500", body["pageSize"]?.jsonPrimitive?.content)
        assertEquals("-1", body["tradeType"]?.jsonPrimitive?.content)
    }

    @Test
    fun `解析真实流水响应并按时间倒序`() {
        val sample = """
            {
              "message": "成功",
              "resultData": [
                {
                  "acctype": null,
                  "mername": "子衿二楼",
                  "tradetype": null,
                  "txamt": "-13.00",
                  "txdate": "2026-12-14 11:36:25"
                },
                {
                  "acctype": null,
                  "mername": "开元校区第二浴池",
                  "tradetype": null,
                  "txamt": "-0.26",
                  "txdate": "2026-12-14 16:37:27"
                },
                {
                  "acctype": null,
                  "mername": "农行圈存充值",
                  "tradetype": null,
                  "txamt": "10.00",
                  "txdate": "2026-12-09 19:27:11"
                }
              ]
            }
        """.trimIndent()

        val list = CardTradeService.parse(sample)
        assertEquals(3, list.size)
        assertEquals("开元校区第二浴池", list[0].merchant)
        assertEquals("-0.26", list[0].amountText)
        assertFalse(list[0].isIncome)
        assertEquals("2026-12-14", list[0].dateKey)
        assertEquals("16:37", list[0].clockLabel)

        assertEquals("子衿二楼", list[1].merchant)
        assertEquals("-13.00", list[1].amountText)

        assertEquals("农行圈存充值", list[2].merchant)
        assertEquals("+10.00", list[2].amountText)
        assertTrue(list[2].isIncome)
    }

    @Test
    fun `返回登录页HTML时判定为会话失效`() {
        val err = runCatching {
            CardTradeService.parse("<html><body>http://ids.lit.edu.cn/authserver/login</body></html>")
        }.exceptionOrNull() as? ApiException
        assertTrue(err != null && err.auth)
    }

    @Test
    fun `服务端显式返回失败时抛出业务错误`() {
        val err = runCatching {
            CardTradeService.parse("""{"success":false,"message":"服务异常"}""")
        }.exceptionOrNull() as? ApiException
        assertTrue(err != null && !err.auth)
        assertEquals("服务异常", err?.message)
    }

    @Test
    fun `返回微信客户端限制时按网络门禁提示且不误判登录失效`() {
        val jsonErr = runCatching {
            CardTradeService.parse("""{"success":false,"message":"请使用微信客户端访问"}""")
        }.exceptionOrNull() as? ApiException
        assertTrue(jsonErr != null && !jsonErr.auth)
        assertEquals("校园网无法访问流水服务，请切换移动数据", jsonErr?.message)

        val htmlErr = runCatching {
            CardTradeService.parse("<html><body>请使用微信客户端访问</body></html>")
        }.exceptionOrNull() as? ApiException
        assertTrue(htmlErr != null && !htmlErr.auth)
        assertEquals("校园网无法访问流水服务，请切换移动数据", htmlErr?.message)
    }
}
