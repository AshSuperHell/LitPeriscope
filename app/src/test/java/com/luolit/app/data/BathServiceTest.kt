package com.luolit.app.data

import com.luolit.app.core.data.campus.BathService
import com.luolit.app.data.Store
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BathServiceTest {

    @Test
    fun `校园网改写用水服务时要认成网络问题而不是登录失效`() {
        // 校园 Wi-Fi 下服务端回的就是这一句；切移动数据立刻恢复，跟 cookie/openid 无关
        assertTrue(BathService.isNetworkGate("""{"message":"请使用微信客户端访问","success":false}"""))
        assertTrue(
            BathService.isNetworkGate(
                """<div class="bdba"><p class="fl c2">失败原因：</p><p class="fr">请使用微信客户端访问</p></div>""",
            ),
        )
        assertFalse(
            "正常的业务回包不能误判成网络问题",
            BathService.isNetworkGate("""{"result":"000000","data":{"bathroomlist":[]}}"""),
        )
    }

    @Test
    fun `学校全天配置下 bantime 为 9-00 到 9-01 不会误切碎全天时段`() {
        val slots = BathService.computeSlots(
            orderDate = LocalDate.of(2026, 12, 3),
            groupMinutes = 1439,
            delayMinutes = 0,
            openTime = "00:00",
            closeTime = "23:59",
            banTime = "9:00-9:01",
            now = LocalDateTime.of(2026, 12, 3, 12, 20),
        )
        assertEquals(listOf("00:00 - 23:59"), slots)
    }

    @Test
    fun `30 分钟分时段配置可按 banTime 避让并过滤过期时段`() {
        val slots = BathService.computeSlots(
            orderDate = LocalDate.of(2026, 12, 3),
            groupMinutes = 30,
            delayMinutes = 5,
            openTime = "07:00",
            closeTime = "22:00",
            banTime = "12:00-13:00",
            now = LocalDateTime.of(2026, 12, 3, 18, 40),
        )
        assertFalse(slots.any { it.startsWith("12:") })
        assertTrue(slots.first().startsWith("18:30"))
    }

    @Test
    fun `解析真机结构 getBathroomList 过滤开水房且保留跨性别可用浴室`() {
        val raw = """
            {
              "result": "000000",
              "bantime": {"girl": "9:00-9:01", "boy": "9:00-9:01"},
              "mysex": "1",
              "boilingRoom": "1005",
              "currTime": "1219",
              "grouptime": {"delay": 0, "girl": 1439, "boy": 1439},
              "data": {
                "orderbathroomlist": [
                  {
                    "orderno": 67242076,
                    "bathroomcode": "109",
                    "bathroomname": "开元校区第二浴池",
                    "orderdatetime": "2026-12-03 12:10:00",
                    "orderbegintime": "00:00",
                    "orderendtime": "23:59",
                    "verificationcode": "661365",
                    "verificationcodestr": "661365",
                    "verificationtypestr": "六位预约码"
                  }
                ],
                "bathroomlist": [
                  {"bathroomcode": "109", "bathroomname": "开元校区第二浴池", "sex": "0", "businessopentime": "00:00", "businessclosetime": "23:59"},
                  {"bathroomcode": "102", "bathroomname": "开元校区男浴", "sex": "1", "businessopentime": "00:00", "businessclosetime": "23:59"},
                  {"bathroomcode": "1005", "bathroomname": "开水房", "sex": "1", "businessopentime": "00:00", "businessclosetime": "23:59"}
                ],
                "orderbathroomhislist": [
                  {"bathroomname": "开元校区第二浴池", "revokestr": "已使用", "orderdatetime": "2026-12-02 16:57:28", "orderbegintime": "00:00", "orderendtime": "23:59", "verificationcodestr": "773159"}
                ]
              }
            }
        """.trimIndent()

        val overview = BathService.parseBathroomList(
            rawJson = raw,
            today = LocalDate.of(2026, 12, 3),
            now = LocalDateTime.of(2026, 12, 3, 12, 19),
        )
        assertEquals(2, overview.bathrooms.size)
        assertEquals("109", overview.bathrooms[0].code)
        assertEquals(listOf("00:00 - 23:59"), overview.bathrooms[0].slots)
        assertNotNull(overview.activeOrder)
        assertEquals("67242076", overview.activeOrder!!.orderNo)
        assertEquals("661365", overview.activeOrder!!.verificationCode)
        assertEquals(1, overview.history.size)
        assertEquals("773159", overview.history[0].verificationCode)
    }

    @Test
    fun `非当天有效订单不作为当日激活码展示`() {
        val raw = """
            {
              "result": "000000",
              "bantime": {"girl": "9:00-9:01", "boy": "9:00-9:01"},
              "mysex": "1",
              "boilingRoom": "1005",
              "currTime": "1219",
              "grouptime": {"delay": 0, "girl": 1439, "boy": 1439},
              "data": {
                "orderbathroomlist": [
                  {
                    "orderno": 67242076,
                    "bathroomcode": "109",
                    "bathroomname": "开元校区第二浴池",
                    "orderdatetime": "2026-11-26 18:23:57",
                    "orderbegintime": "00:00",
                    "orderendtime": "23:59",
                    "verificationcodestr": "661365"
                  }
                ],
                "bathroomlist": [],
                "orderbathroomhislist": []
              }
            }
        """.trimIndent()
        val overview = BathService.parseBathroomList(
            rawJson = raw,
            today = LocalDate.of(2026, 12, 3),
            now = LocalDateTime.of(2026, 12, 3, 12, 19),
        )
        assertNull(overview.activeOrder)
    }

    @Test
    fun `解析剩余喷头与预约撤销返回`() {
        assertEquals(
            128,
            BathService.parseTerminalCount("""{"success":true,"resultData":{"result":"000000","data":{"number":128}}}"""),
        )
        val okOrder = BathService.parseOrderResult("""{"success":true,"resultData":{"result":"000000","data":{"verificationcode":"123456"}}}""")
        assertTrue(okOrder.ok)
        assertEquals("123456", okOrder.verificationCode)

        val dupOrder = BathService.parseOrderResult("""{"success":true,"resultData":{"result":"WATER10007"}}""")
        assertFalse(dupOrder.ok)
        assertTrue(dupOrder.message.contains("已有用水码"))

        val (revOk, _) = BathService.parseRevokeResult("""{"success":true,"resultData":{"result":"000000"}}""")
        assertTrue(revOk)
    }

    @Test
    fun `默认浴室配置可持久化并在 clearBath 时清空`() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val store = Store(ctx)
        store.clearBath()
        assertEquals("", store.bathDefaultCode)

        store.bathDefaultCode = "109"
        assertEquals("109", Store(ctx).bathDefaultCode)

        store.clearBath()
        assertEquals("", Store(ctx).bathDefaultCode)
    }
}
