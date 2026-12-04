package com.luolit.app.core.data.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.luolit.app.core.data.card.CardApi

/**
 * 校园卡首页解析。
 *
 * 样本来自真机抓到的一校通首页（2026-11 那次），只截了与余额相关的片段：
 * 隐藏域 `#cardbal` 是给页面 JS 自己刷新用的钩子，可见文字是给人看的，
 * 两条都测 —— 学校换模板时先坏的一定是可见文字那条。
 */
class CardApiTest {

    private val homeHtml = """
        <div class="card">
            <span style="font-size: x-large;margin-left:-25px" name="showbalanceid">余额：10.62  元</span><br>
            <span style="font-size: small;margin-left:10px">姓名：李小明</span><br>
            <span style="font-size: small;margin-left:10px">卡号：B24000001</span><br>
            <span style="font-size: small;margin-left:10px">部门：B240416</span>
            <span style="font-size: x-small;margin-left:130px">有效期：2028-07-31</span>
        </div>
        <input id="cardbal" type="hidden" value="10.62">
    """.trimIndent()

    @Test
    fun `从隐藏域读出余额与卡信息`() {
        val info = CardApi.parse(homeHtml)!!
        assertEquals("10.62", info.balance)
        assertEquals("李小明", info.name)
        assertEquals("B24000001", info.cardNo)
        assertEquals("B240416", info.department)
        assertEquals("2028-07-31", info.validUntil)
    }

    @Test
    fun `隐藏域没了还能退回可见文字`() {
        val html = """
            <span name="showbalanceid">余额：7.5  元</span>
        """.trimIndent()
        assertEquals("7.50", CardApi.parse(html)?.balance)
    }

    @Test
    fun `余额统一补两位小数`() {
        assertEquals("10.60", CardApi.parse("""<input id="cardbal" value="10.6">""")?.balance)
        assertEquals("0.00", CardApi.parse("""<input id="cardbal" value="0">""")?.balance)
    }

    @Test
    fun `全角冒号与多余空格都吃得下`() {
        val info = CardApi.parse("""<span>余额：  ¥ 10.62</span>""")
        assertEquals("10.62", info?.balance)
    }

    @Test
    fun `页面没有余额就不是首页`() {
        // 登录页 / 错误页都会走到这里：不能当成「余额 0 元」
        assertNull(CardApi.parse("""<title>统一身份认证</title>"""))
        assertNull(CardApi.parse(""))
    }

    @Test
    fun `只有余额没有卡信息也能用`() {
        val info = CardApi.parse("""<input id="cardbal" value="3.2">""")!!
        assertEquals("3.20", info.balance)
        assertEquals("", info.name)
        assertEquals("", info.cardNo)
    }

    @Test
    fun `停留在CAS登录页不算登录成功`() {
        // CAS 的 service 参数里就带着 homesso，只看「URL 含 homesso」会误判成已登录
        val cas = "http://ids.lit.edu.cn/authserver/login" +
            "?service=http%3A%2F%2Fecard.lit.edu.cn%2Fhomesso%2FopenHomePage"
        assertFalse(CardApi.isLoggedInUrl(cas))
        assertTrue(CardApi.isLoggedInUrl("http://ecard.lit.edu.cn/homesso/openHomePage"))
        assertFalse(CardApi.isLoggedInUrl(null))
        assertFalse(CardApi.isLoggedInUrl(""))
    }

    @Test
    fun `从首页提取用水服务的 96 位 openid 而非 32 位隐藏域 openid`() {
        val html = """
            <input id="openid" value="fc872502d60694c4ff96b5672f1de407" type="hidden">
            <input id="cardbal" type="hidden" value="9.51">
            <a href="/waterpage/waterHomePage?openid=883FF5B1B65D2660FF521F0F313D81934156276CDE342DB62DF46066F9989886BAEB4E4925EBC32C01AD7A828C17C73B&amp;displayflag=1&amp;id=16">用水服务</a>
        """.trimIndent()
        val info = CardApi.parse(html)!!
        assertEquals("9.51", info.balance)
        assertEquals(
            "883FF5B1B65D2660FF521F0F313D81934156276CDE342DB62DF46066F9989886BAEB4E4925EBC32C01AD7A828C17C73B",
            info.waterOpenId,
        )
    }

    @Test
    fun `cookie里要有JSESSIONID`() {
        assertTrue(CardApi.hasSession("JSESSIONID=9D6DC5CF; other=1"))
        assertFalse(CardApi.hasSession(""))
        assertFalse(CardApi.hasSession(null))
        assertFalse(CardApi.hasSession("other=1"))
    }
}
