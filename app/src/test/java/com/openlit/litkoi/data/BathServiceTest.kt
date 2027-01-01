package com.openlit.litkoi.data

import com.openlit.litkoi.core.data.campus.BathAutoCancelPolicy
import com.openlit.litkoi.core.data.campus.BathService
import com.openlit.litkoi.data.Store
import com.openlit.litkoi.data.campus.BathController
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
    fun `跨天仍留在有效列表的订单保留展示并优先当日订单`() {
        val crossDayRaw = """
            {
              "result": "000000",
              "bantime": {"girl": "9:00-9:01", "boy": "9:00-9:01"},
              "mysex": "1",
              "boilingRoom": "1005",
              "currTime": "192300",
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
        val crossDay = BathService.parseBathroomList(
            rawJson = crossDayRaw,
            today = LocalDate.of(2026, 12, 3),
            now = LocalDateTime.of(2026, 12, 3, 19, 23),
        )
        assertNotNull("跨天仍留在有效订单列表里的码不应被误杀", crossDay.activeOrder)
        assertEquals("661365", crossDay.activeOrder!!.verificationCode)

        //同时存在跨天旧单与当日有效单时，优先展示当日单；带秒 currTime 也不得误判全天时段过期
        val bothRaw = """
            {
              "result": "000000",
              "currTime": "23:59:00",
              "data": {
                "orderbathroomlist": [
                  {
                    "orderno": 1,
                    "bathroomcode": "109",
                    "bathroomname": "开元校区第二浴池",
                    "orderdatetime": "2026-11-26 18:23:57",
                    "orderbegintime": "00:00",
                    "orderendtime": "23:59",
                    "verificationcodestr": "111111"
                  },
                  {
                    "orderno": 2,
                    "bathroomcode": "109",
                    "bathroomname": "开元校区第二浴池",
                    "orderdatetime": "2026-12-03 18:00:00",
                    "orderbegintime": "00:00",
                    "orderendtime": "23:59",
                    "verificationcodestr": "222222"
                  }
                ],
                "bathroomlist": [],
                "orderbathroomhislist": []
              }
            }
        """.trimIndent()
        val both = BathService.parseBathroomList(
            rawJson = bothRaw,
            today = LocalDate.of(2026, 12, 3),
            now = LocalDateTime.of(2026, 12, 3, 23, 59),
        )
        assertEquals("222222", both.activeOrder?.verificationCode)

        val revokedRaw = """
            {
              "result": "000000",
              "currTime": "1219",
              "data": {
                "orderbathroomlist": [
                  {
                    "orderno": 3,
                    "bathroomcode": "109",
                    "bathroomname": "开元校区第二浴池",
                    "orderdatetime": "2026-12-03 10:00:00",
                    "orderbegintime": "00:00",
                    "orderendtime": "23:59",
                    "verificationcodestr": "333333",
                    "revokestr": "已取消"
                  }
                ],
                "bathroomlist": [],
                "orderbathroomhislist": []
              }
            }
        """.trimIndent()
        assertNull(
            BathService.parseBathroomList(
                rawJson = revokedRaw,
                today = LocalDate.of(2026, 12, 3),
                now = LocalDateTime.of(2026, 12, 3, 12, 19),
            ).activeOrder,
        )
    }

    @Test
    fun `解析剩余喷头与预约撤销返回`() {
        assertEquals(
            128,
            BathService.parseTerminalCount("""{"success":true,"resultData":{"result":"000000","data":{"number":128}}}"""),
        )
        val okOrder = BathService.parseOrderResult("""{"success":true,"resultData":{"result":"000000","data":{"verificationcode":"123456"}}}""")
        assertTrue(okOrder.ok)
        assertEquals("000000", okOrder.code)
        assertEquals("123456", okOrder.verificationCode)

        val dupOrder = BathService.parseOrderResult("""{"success":true,"resultData":{"result":"WATER10007"}}""")
        assertFalse(dupOrder.ok)
        assertEquals("WATER10007", dupOrder.code)
        assertTrue(dupOrder.message.contains("已有用水码"))

        val (revOk, _) = BathService.parseRevokeResult("""{"success":true,"resultData":{"result":"000000"}}""")
        assertTrue(revOk)
    }

    @Test
    fun `冷启动读取澡堂缓存时保留跨天有效用水码`() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val store = Store(ctx)
        store.clearBath()
        store.bathActiveCode = "661365"
        store.bathActiveRoom = "开元校区第二浴池"
        store.bathActiveRoomCode = "109"
        store.bathActiveSlot = "00:00 - 23:59"
        store.bathActiveDate = "2026-11-26"
        store.bathActiveOrderNo = "67242076"

        val state = BathController.read(store)
        val active = state.activeOrder
        assertNotNull(active)
        assertEquals("661365", active?.verificationCode)
        assertEquals("2026-11-26", active?.orderDate)

        store.clearBath()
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

    @Test
    fun `服务端刷新为空时本地保留预约码并标记 retained 仅在显式允许时清空`() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val store = Store(ctx)
        store.clearBath()

        val initial = BathService.ActiveOrder(
            orderNo = "ORD-100",
            bathroomCode = "109",
            bathroomName = "开元校区第二浴池",
            orderDate = "2026-12-18",
            beginTime = "18:00",
            endTime = "19:00",
            verificationCode = "836412",
            verificationType = "六位预约码",
        )
        BathController.resolveAndPersistActiveOrder(store, initial, allowClearCached = false, revealDismissed = false)
        assertFalse(store.bathLocalRetained)

        val retained = BathController.resolveAndPersistActiveOrder(store, null, allowClearCached = false, revealDismissed = false)
        assertNotNull(retained)
        assertEquals("836412", retained?.verificationCode)
        assertTrue(store.bathLocalRetained)

        val cleared = BathController.resolveAndPersistActiveOrder(store, null, allowClearCached = true, revealDismissed = false)
        assertEquals(null, cleared)
        assertEquals("", store.bathActiveCode)
        assertFalse(store.bathLocalRetained)

        store.clearBath()
    }

    @Test
    fun `退订异常本地隐藏的订单刷新不再弹回 直到 revealDismissed 或服务端消失`() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val store = Store(ctx)
        store.clearBath()

        val active = BathService.ActiveOrder(
            orderNo = "ORD-200",
            bathroomCode = "109",
            bathroomName = "开元校区第二浴池",
            orderDate = "2026-12-18",
            beginTime = "18:00",
            endTime = "19:00",
            verificationCode = "112233",
            verificationType = "六位预约码",
        )
        store.bathDismissedOrderNo = "ORD-200"

        val hidden = BathController.resolveAndPersistActiveOrder(store, active, allowClearCached = false, revealDismissed = false)
        assertEquals(null, hidden)
        assertEquals("", store.bathActiveCode)
        assertEquals("ORD-200", store.bathDismissedOrderNo)

        val revealed = BathController.resolveAndPersistActiveOrder(store, active, allowClearCached = false, revealDismissed = true)
        assertNotNull(revealed)
        assertEquals("112233", revealed?.verificationCode)
        assertEquals("", store.bathDismissedOrderNo)

        store.bathActiveCode = ""
        store.bathDismissedOrderNo = "ORD-200"
        BathController.resolveAndPersistActiveOrder(store, null, allowClearCached = false, revealDismissed = false)
        assertEquals("", store.bathDismissedOrderNo)

        store.clearBath()
    }

    @Test
    fun `自动取消运行态按订单键同单保留换单重置并在 clearBath 清空`() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val store = Store(ctx)
        store.clearBath()

        val first = BathService.ActiveOrder(
            orderNo = "ORD-301",
            bathroomCode = "109",
            bathroomName = "开元校区第二浴池",
            orderDate = "2026-12-29 18:00:00",
            beginTime = "00:00",
            endTime = "23:59",
            verificationCode = "123456",
            verificationType = "六位预约码",
        )
        BathController.resolveAndPersistActiveOrder(store, first, allowClearCached = false, revealDismissed = false)
        store.bathAutoCancelMatchedCount = 1
        store.bathAutoCancelDetectedAt = 1_700_000_000_000L
        store.bathAutoCancelStatus = "countdown"

        //同单刷新保留运行态。
        BathController.resolveAndPersistActiveOrder(store, first, allowClearCached = false, revealDismissed = false)
        assertEquals(1, store.bathAutoCancelMatchedCount)
        assertEquals(1_700_000_000_000L, store.bathAutoCancelDetectedAt)
        assertEquals("countdown", store.bathAutoCancelStatus)

        //换单刷新重置运行态。
        val second = first.copy(orderNo = "ORD-302", verificationCode = "654321")
        BathController.resolveAndPersistActiveOrder(store, second, allowClearCached = false, revealDismissed = false)
        assertEquals("ORD-302", store.bathAutoCancelOrderKey)
        assertEquals(0, store.bathAutoCancelMatchedCount)
        assertEquals(0L, store.bathAutoCancelDetectedAt)
        assertEquals("", store.bathAutoCancelStatus)

        store.preference.bathAutoCancelMode = BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN.key
        store.preference.bathAutoCancelMinutes = 60
        store.preference.bathAutoCancelShowerMinutes = 20
        store.preference.bathAutoCancelGuideSeen = true
        val orderState = BathController.read(store)
        assertEquals(BathAutoCancelPolicy.Mode.ORDER_COUNTDOWN, orderState.autoCancelMode)
        assertEquals(60, orderState.autoCancelMinutes)
        assertTrue(orderState.autoCancelGuideSeen)
        assertEquals(store.bathActiveOrderAt, orderState.activeOrderAt)
        assertTrue(orderState.activeOrderAt > 0L)

        store.preference.bathAutoCancelMode = BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN.key
        val showerState = BathController.read(store)
        assertEquals(BathAutoCancelPolicy.Mode.SHOWER_COUNTDOWN, showerState.autoCancelMode)
        assertEquals(20, showerState.autoCancelMinutes)

        store.clearBath()
        store.preference.resetSessionScoped()
        store.preference.bathAutoCancelGuideSeen = false
        assertEquals("", store.bathAutoCancelOrderKey)
        assertEquals(0L, store.bathActiveOrderAt)
    }
}
