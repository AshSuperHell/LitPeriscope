package com.openlit.litkoi.core.data.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.openlit.litkoi.core.data.card.CardApi
import com.openlit.litkoi.core.data.card.CardRechargeService
import com.openlit.litkoi.core.data.net.ApiException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CardRechargeServiceTest {
    private val openId = "ABC123".repeat(16)

    @Test
    fun `充值金额接受 10 和 500 拒绝 9 和 501`() {
        val message = "充值金额须为 10–500 元整数"
        assertEquals(message, CardRechargeService.validateAmount(9))
        assertNull(CardRechargeService.validateAmount(10))
        assertNull(CardRechargeService.validateAmount(500))
        assertEquals(message, CardRechargeService.validateAmount(501))
    }

    @Test
    fun `下单请求携带金额字符串卡号和农行掌银参数`() {
        val body = CardRechargeService.buildRequestBody(10, openId, "B24000001")
        assertEquals(5, body.length())
        assertEquals("10", body.get("txamt"))
        assertEquals("2", body.get("payWay"))
        assertEquals(openId, body.get("openid"))
        assertEquals("B24000001", body.get("idserial"))
        assertEquals("JSAPI", body.get("tradetype"))
    }

    @Test
    fun `支付链接兼容 JSON 对象和字符串`() {
        val url = "https://go.abchina.com/order?ref=123"
        val data = JSONObject().put("webUrl", url)
        for (resultData in listOf(data, data.toString())) {
            val raw = JSONObject().put("success", true).put("resultData", resultData).toString()
            val parsed = CardRechargeService.parseAbcResponse(raw)
            assertTrue(parsed.ok)
            assertEquals(url, parsed.webUrl)
        }
    }

    @Test
    fun `补全相对支付地址并拒绝站外地址和应用协议`() {
        for (path in listOf("/cardpay/pay?id=123", "cardpay/pay?id=123")) {
            val parsed = CardRechargeService.parseAbcResponse("""{"success":true,"resultData":{"webUrl":"$path"}}""")
            assertEquals("${CardApi.BASE}/cardpay/pay?id=123", parsed.webUrl)
        }
        for (url in listOf(
            "bankabc://payment?id=123", "intent://pay/#Intent;end", "https://pay.example.test",
            "https://abchina.com.example.test", "https://abchina.com@evil.example", "http://go.abchina.com",
        )) {
            val parsed = CardRechargeService.parseAbcResponse(
                JSONObject().put("success", true).put("resultData", JSONObject().put("webUrl", url)).toString(),
            )
            assertFalse(url, parsed.ok)
        }
    }

    @Test
    fun `下单失败使用服务端提示且成功响应必须带支付链接`() {
        val refused = CardRechargeService.parseAbcResponse("""{"success":false,"message":"不在充值开放时间"}""")
        assertFalse(refused.ok)
        assertEquals("不在充值开放时间", refused.message)
        val missingUrl = CardRechargeService.parseAbcResponse("""{"success":true,"resultData":{}}""")
        assertFalse(missingUrl.ok)
        assertTrue(missingUrl.message.contains("支付链接"))
    }

    @Test
    fun `登录页 非 JSON 及资源受限响应判定为会话失效`() {
        val responses = listOf(
            """{"success":false,"message":"请前往 https://ids.lit.edu.cn 登录"}""",
            "<html>登录</html>",
            "{",
            """{"success":false,"message":"资源受限，请重试"}""",
        )
        for (raw in responses) {
            val failure = assertThrows(ApiException::class.java) { CardRechargeService.parseAbcResponse(raw) }
            assertTrue(failure.auth)
        }
    }

    @Test
    fun `从用水链接充值链接首页链接及两种隐藏域属性顺序提取 openid`() {
        val samples = listOf(
            """<a href="/waterpage/waterHomePage?openid=$openId&amp;id=16">用水服务</a>""",
            """<a href="/cardpay/openCardPay?displayflag=1&amp;openid=$openId&amp;id=10">充值</a>""",
            """<a href='/home/openHomePage?displayflag=1&openid=$openId'>首页</a>""",
            """<input type="hidden" id="openid" value="$openId">""",
            """<input value='$openId' type='hidden' id='openid'>""",
        )
        for (html in samples) assertEquals(openId, CardApi.extractWaterOpenId(html))
        assertEquals(openId, CardApi.extractWaterOpenId("""<input id="openid" value="other">${samples.first()}"""))
        assertEquals("", CardApi.extractWaterOpenId("""<input data-id="openid" value="$openId">"""))
        assertEquals("", CardApi.extractWaterOpenId("""<a href="/home/openHomePage?unused-openid=$openId">首页</a>"""))
    }
}
