package com.luolit.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 校园卡卡片的文案。
 *
 * 这些字符串是用户唯一能判断「这个数字是不是现在的」的线索，所以每条分支都要钉住：
 * 没读到过、当天读到、跨天读到、失效后「上次读到」。
 */
class CardPanelTextTest {

    private fun millis(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        LocalDateTime.of(y, mo, d, h, mi).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun card(at: Long, error: String? = null, bound: Boolean = true) = CardUi(
        bound = bound,
        balance = "10.62",
        cardNo = "B24000001",
        name = "李小明",
        department = "B240416",
        validUntil = "2028-07-31",
        at = at,
        error = error,
    )

    @Test
    fun `没读到过时不留空`() {
        // 没有数字也没有时间：这是「刚绑定、还没拉到」，不是「余额 0」
        assertEquals("还没读到过余额", cardTimeLabel(CardUi(bound = true), now = millis(2026, 11, 11, 21, 30)))
    }

    @Test
    fun `有数字却没有时间时不自相矛盾`() {
        // 金额在、时间缺（老数据/手工改过偏好）：不能说「还没读到过余额」
        val label = cardTimeLabel(card(at = 0L), now = millis(2026, 11, 11, 21, 30))
        assertEquals("读取时间未知", label)
    }

    @Test
    fun `当天只显示时刻`() {
        val at = millis(2026, 11, 11, 21, 23)
        assertEquals("21:23 读到", cardTimeLabel(card(at), now = millis(2026, 11, 11, 22, 0)))
    }

    @Test
    fun `跨天补上日期`() {
        val at = millis(2026, 11, 11, 21, 23)
        assertEquals("11月11日 21:23 读到", cardTimeLabel(card(at), now = millis(2026, 11, 13, 8, 0)))
    }

    @Test
    fun `失效时改成上次读到`() {
        val at = millis(2026, 11, 11, 21, 23)
        val label = cardTimeLabel(card(at, error = "校园卡登录已失效，请重新绑定"), now = millis(2026, 11, 11, 21, 40))
        assertEquals("上次读到 21:23", label)
    }

    @Test
    fun `副行把卡号和时间连起来`() {
        val at = millis(2026, 11, 11, 21, 23)
        // now 必须显式给：默认取系统当前时间，一到午夜这条断言就会因为「跨天补日期」而变红
        assertEquals(
            "卡号 B24000001 · 21:23 读到",
            cardCaption(card(at), now = millis(2026, 11, 11, 22, 0)),
        )
    }

    @Test
    fun `没有卡号时副行只剩时间`() {
        val at = millis(2026, 11, 11, 21, 23)
        val noCardNo = card(at).copy(cardNo = "")
        assertEquals("21:23 读到", cardCaption(noCardNo, now = millis(2026, 11, 11, 22, 0)))
    }

    @Test
    fun `失效时副行只说状态和时间`() {
        // 卡号要留出位置给「上次读到」——那才是用户此刻唯一想知道的
        val at = millis(2026, 11, 11, 21, 23)
        val caption = cardCaption(
            card(at, error = "校园卡登录已失效，请重新绑定"),
            now = millis(2026, 11, 11, 21, 40),
        )
        assertEquals("登录已失效 · 上次读到 21:23", caption)
    }

    @Test
    fun `设置页那行只带部门和有效期`() {
        // 姓名在「账户」那块已经写过了，这里重复一次只会把这一行挤成两行
        val detail = cardDetailLabel(card(at = millis(2026, 11, 11, 21, 23)))
        assertEquals("部门 B240416 · 有效期至 2028-07-31", detail)
    }

    @Test
    fun `信息全空时也有话说`() {
        assertEquals("已绑定校园卡", cardDetailLabel(CardUi(bound = true)))
    }

    @Test
    fun `有余额才算有数字`() {
        assertTrue(CardUi(bound = true, balance = "10.62").hasBalance)
        assertTrue(!CardUi(bound = true).hasBalance)
    }
}
