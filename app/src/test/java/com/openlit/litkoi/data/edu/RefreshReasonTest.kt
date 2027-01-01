package com.openlit.litkoi.data.edu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

//刷新胶囊上的结论必须是短句。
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
        //同一个事实在两个地方用两种说法，用户会以为是两件事。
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
