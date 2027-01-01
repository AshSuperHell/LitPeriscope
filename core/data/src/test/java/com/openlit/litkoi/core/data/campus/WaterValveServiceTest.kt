package com.openlit.litkoi.core.data.campus

import com.openlit.litkoi.core.data.net.ApiException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WaterValveServiceTest {

    @Test
    fun `六位纯数字设备号校验`() {
        assertTrue(WaterValveService.isValidPoscode("123456"))
        assertTrue(WaterValveService.isValidPoscode(" 000999 "))
        assertFalse(WaterValveService.isValidPoscode("12345"))
        assertFalse(WaterValveService.isValidPoscode("1234567"))
        assertFalse(WaterValveService.isValidPoscode("12a456"))
        assertFalse(WaterValveService.isValidPoscode(""))
    }

    @Test
    fun `解析绑定设备列表并去重过滤空值`() {
        val raw = """
            {
              "success": true,
              "resultData": {
                "result": "000000",
                "data": [
                  {"poscode": "123456"},
                  {"poscode": "654321"},
                  {"poscode": "123456"},
                  {"poscode": "  "}
                ]
              }
            }
        """.trimIndent()
        val list = WaterValveService.parseBoundDevices(raw)
        assertEquals(listOf("123456", "654321"), list.map { it.poscode })
    }

    @Test
    fun `绑定设备返回校园网门禁时抛出非鉴权异常`() {
        try {
            WaterValveService.parseBoundDevices("<html>请使用微信客户端访问</html>")
            throw AssertionError("预期应抛出 ApiException")
        } catch (e: ApiException) {
            assertFalse(e.auth)
            assertTrue(e.message.orEmpty().contains("校园网"))
        }
    }

    @Test
    fun `绑定设备返回资源受限或跳CAS时抛出鉴权异常`() {
        try {
            WaterValveService.parseBoundDevices("""{"success":false,"message":"资源受限，页面丢失!"}""")
            throw AssertionError("预期应抛出鉴权 ApiException")
        } catch (e: ApiException) {
            assertTrue(e.auth)
        }
        try {
            WaterValveService.parseBoundDevices("https://ids.lit.edu.cn/authserver/login")
            throw AssertionError("预期应抛出鉴权 ApiException")
        } catch (e: ApiException) {
            assertTrue(e.auth)
        }
    }

    @Test
    fun `解析开阀成功与失败结果`() {
        val okRaw = """{"success":true,"resultData":{"result":"000000","data":{"openappid":"app-42"}}}"""
        val ok = WaterValveService.parseOpenValveResult(okRaw)
        assertTrue(ok.ok)
        assertEquals("app-42", ok.openAppId)

        val failRaw = """{"success":true,"resultData":{"result":"WATER10003"}}"""
        val fail = WaterValveService.parseOpenValveResult(failRaw)
        assertFalse(fail.ok)
        assertEquals("WATER10003", fail.code)
        assertEquals("设备状态异常", fail.message)
    }

    @Test
    fun `关阀返回WATER10005视作已在机器端关水`() {
        val raw = """{"success":true,"resultData":{"result":"WATER10005"}}"""
        val res = WaterValveService.parseEndUseResult(raw)
        assertTrue(res.ok)
        assertTrue(res.alreadyClosed)
        assertTrue(res.message.contains("机器端关闭"))
    }

    @Test
    fun `关阀正常成功与其他错误区分`() {
        val ok = WaterValveService.parseEndUseResult("""{"success":true,"resultData":{"result":"000000"}}""")
        assertTrue(ok.ok)
        assertFalse(ok.alreadyClosed)

        val err = WaterValveService.parseEndUseResult("""{"success":true,"resultData":{"result":"WATER10003"}}""")
        assertFalse(err.ok)
        assertFalse(err.alreadyClosed)
        assertTrue(err.message.contains("设备状态异常"))
    }

    @Test
    fun `解析绑定与解绑结果`() {
        val bindOk = WaterValveService.parseBindResult(
            """{"success":true,"resultData":{"result":"000000","message":"绑定成功"}}""",
            isUnbind = false,
        )
        assertTrue(bindOk.ok)
        assertEquals("绑定成功", bindOk.message)

        val unbindFail = WaterValveService.parseBindResult(
            """{"success":true,"resultData":{"result":"CORE20259"}}""",
            isUnbind = true,
        )
        assertFalse(unbindFail.ok)
        assertEquals("设备信息不存在", unbindFail.message)
    }

    @Test
    fun `提取openappid属性顺序无关`() {
        assertEquals("abc123", WaterValveService.parseOpenAppIdFromHtml("""<input type="hidden" id="openappid" value="abc123">"""))
        assertEquals("xyz789", WaterValveService.parseOpenAppIdFromHtml("""<input value='xyz789' id='openappid' type='hidden'/>"""))
        assertEquals("", WaterValveService.parseOpenAppIdFromHtml("""<input id="other" value="1">"""))
    }
}
