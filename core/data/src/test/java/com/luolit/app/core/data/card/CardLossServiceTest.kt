package com.luolit.app.core.data.card

import com.luolit.app.core.data.net.ApiException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardLossServiceTest {

    @Test
    fun `解析挂失表单页面提取只读字段与openid`() {
        val html = """
            <html>
            <body>
              <input id="openid" value="TOP_OPENID" type="hidden">
              <form id="fm" method="post" action="/losscard/cardReportLoss">
                <input id="idserial" name="idserial" value="20240001" readonly type="text">
                <input id="username" name="username" value="张三" readonly type="text">
                <input id="accstatusStr" name="accstatusStr" value="正常" readonly type="text">
                <input name="openid" value="FORM_OPENID" type="hidden">
              </form>
            </body>
            </html>
        """.trimIndent()
        val page = CardLossService.parseFormPage(html)
        assertEquals("20240001", page.idSerial)
        assertEquals("张三", page.userName)
        assertEquals("正常", page.statusText)
        assertEquals("FORM_OPENID", page.openId)
        assertEquals(CardLossService.CardAccountState.Normal, page.state)
    }

    @Test
    fun `解析已挂失状态`() {
        val html = """
            <form action="/losscard/CardsolutionHang">
              <input value="20240001" id="idserial" type="text">
              <input value="挂失" id="accstatusStr" type="text">
              <input value="OID" name="openid" type="hidden">
            </form>
        """.trimIndent()
        val page = CardLossService.parseFormPage(html)
        assertEquals(CardLossService.CardAccountState.Lost, page.state)
    }

    @Test
    fun `未认证与CAS页面抛出鉴权异常`() {
        try {
            CardLossService.parseFormPage("<div>失败原因：未认证的用户</div>")
            throw AssertionError("预期应抛出鉴权 ApiException")
        } catch (e: ApiException) {
            assertTrue(e.auth)
        }
        try {
            CardLossService.parseFormPage("http://ids.lit.edu.cn/authserver/login")
            throw AssertionError("预期应抛出鉴权 ApiException")
        } catch (e: ApiException) {
            assertTrue(e.auth)
        }
    }

    @Test
    fun `解析表单提交响应与错误码`() {
        val ok = CardLossService.parseSubmitResponse(200, null, "<p>挂失成功</p>", isLoss = true)
        assertEquals(true, ok.first)

        val dup = CardLossService.parseSubmitResponse(200, null, "<p>CORE50010 此卡已挂失</p>", isLoss = true)
        assertEquals(false, dup.first)
        assertEquals("此卡已挂失", dup.second)

        val needLoss = CardLossService.parseSubmitResponse(200, null, "<p>账户需要先挂失</p>", isLoss = false)
        assertEquals(false, needLoss.first)
        assertTrue(needLoss.second.contains("需要先挂失"))

        val redirectUnknown = CardLossService.parseSubmitResponse(302, "/home/openHomePage", "", isLoss = false)
        assertNull(redirectUnknown.first)

        val errRedirect = CardLossService.parseSubmitResponse(
            302,
            "/errorPage?message=%E6%8C%82%E5%A4%B1%E5%A4%B1%E8%B4%A5",
            "",
            isLoss = true,
        )
        assertFalse(errRedirect.first ?: true)
        assertEquals("挂失失败", errRedirect.second)
    }

    @Test
    fun `提交响应跳errorPage含未认证时抛鉴权异常`() {
        try {
            CardLossService.parseSubmitResponse(
                302,
                "/errorPage?message=%E6%9C%AA%E8%AE%A4%E8%AF%81%E7%9A%84%E7%94%A8%E6%88%B7",
                "",
                isLoss = true,
            )
            throw AssertionError("预期应抛出鉴权 ApiException")
        } catch (e: ApiException) {
            assertTrue(e.auth)
        }
    }
}
