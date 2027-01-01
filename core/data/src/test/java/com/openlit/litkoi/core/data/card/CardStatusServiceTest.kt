package com.openlit.litkoi.core.data.card

import com.openlit.litkoi.core.data.net.ApiException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardStatusServiceTest {

    @Test
    fun `解析卡状态表单页面`() {
        val html = """
            <html><body>
              <input id="openid" value="TOP_OPENID" type="hidden">
              <input id="idserial" name="idserial" value="20240001" readonly type="text">
              <input id="username" name="username" value="张三" readonly type="text">
              <input id="accstatusStr" name="accstatusStr" value="正常" readonly type="text">
              <input name="openid" value="FORM_OPENID" type="hidden">
            </body></html>
        """.trimIndent()
        val page = CardStatusService.parseFormPage(html)
        assertEquals("20240001", page.idSerial)
        assertEquals("张三", page.userName)
        assertEquals("正常", page.statusText)
        assertEquals("FORM_OPENID", page.openId)
        assertEquals(CardStatusService.CardAccountState.Normal, page.state)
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
        val page = CardStatusService.parseFormPage(html)
        assertEquals(CardStatusService.CardAccountState.Lost, page.state)
    }

    @Test
    fun `未认证与CAS页面抛出鉴权异常`() {
        try {
            CardStatusService.parseFormPage("<div>失败原因：未认证的用户</div>")
            throw AssertionError("预期应抛出鉴权 ApiException")
        } catch (e: ApiException) {
            assertTrue(e.auth)
        }
        try {
            CardStatusService.parseFormPage("http://ids.lit.edu.cn/authserver/login")
            throw AssertionError("预期应抛出鉴权 ApiException")
        } catch (e: ApiException) {
            assertTrue(e.auth)
        }
    }
}
