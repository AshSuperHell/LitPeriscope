package com.luolit.app.data.edu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 刷新胶囊上的结论必须是短句。
 *
 * 胶囊展开时是「图标 + 一句话」向左伸展，字数一多就被省略号截断；曾被用户吐槽
 * 「弹出文字太长」的就是「教务登录已失效，请重新登录」这类整句。这里把口径钉住：
 * 只报「谁出问题了」，且**任何人都不超过 10 个字**。
 */
class RefreshReasonTest {

    @Test
    fun `只有教务失效 说教务`() {
        assertEquals(
            "教务登录已失效",
            refreshReasonLabel(jwFailed = true, cardFailed = false, jwAuthFailed = true, cardAuthFailed = false),
        )
    }

    @Test
    fun `只有统一身份失效 说统一身份`() {
        // 用「登录已失效」而不是「需登录」：余额卡上那行红字写的是「登录已失效」，
        // 同一个事实在两个地方用两种说法，用户会以为是两件事。
        assertEquals(
            "统一身份登录已失效",
            refreshReasonLabel(jwFailed = false, cardFailed = true, jwAuthFailed = false, cardAuthFailed = true),
        )
    }

    @Test
    fun `两个都失效 一句话说完`() {
        assertEquals(
            "两个账户都需重新登录",
            refreshReasonLabel(jwFailed = true, cardFailed = true, jwAuthFailed = true, cardAuthFailed = true),
        )
    }

    @Test
    fun `网络故障不能说成登录失效`() {
        // 把 502 说成「登录失效」会骗用户去重新输一次密码，白跑一趟。
        assertEquals(
            "教务刷新失败",
            refreshReasonLabel(jwFailed = true, cardFailed = false, jwAuthFailed = false, cardAuthFailed = false),
        )
        assertEquals(
            "统一身份刷新失败",
            refreshReasonLabel(jwFailed = false, cardFailed = true, jwAuthFailed = false, cardAuthFailed = false),
        )
    }

    @Test
    fun `两个都失败但都不是登录问题 说的是没刷新`() {
        // 一个 502 + 一个超时，两个账户都失败，但没有任何一个是「登录失效」——
        // 这时候说「登录已失效」会把人骗去重新输密码，而重登根本解决不了网络问题。
        assertEquals(
            "两个账户未刷新",
            refreshReasonLabel(jwFailed = true, cardFailed = true, jwAuthFailed = false, cardAuthFailed = false),
        )
        assertEquals(
            "两个账户未刷新",
            refreshReasonLabel(jwFailed = true, cardFailed = true, jwAuthFailed = true, cardAuthFailed = false),
        )
    }

    @Test
    fun `都成功时不说话`() {
        assertEquals(
            "",
            refreshReasonLabel(jwFailed = false, cardFailed = false, jwAuthFailed = false, cardAuthFailed = false),
        )
    }

    @Test
    fun `任何组合都不超过十个字`() {
        val all = listOf(false, true).flatMap { jw ->
            listOf(false, true).flatMap { card ->
                listOf(false, true).flatMap { jwAuth ->
                    listOf(false, true).map { cardAuth ->
                        refreshReasonLabel(jw, card, jwAuth, cardAuth)
                    }
                }
            }
        }
        all.filter { it.isNotEmpty() }.forEach {
            assertTrue("「$it」太长，胶囊放不下", it.length <= 10)
        }
    }
}
