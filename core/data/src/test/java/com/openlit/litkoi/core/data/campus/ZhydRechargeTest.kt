package com.openlit.litkoi.core.data.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.openlit.litkoi.core.data.campus.ZhydService

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ZhydRechargeTest {
    @Test
    fun `parses nested arrays and strings while preserving distinct devices in order`() {
        val html = """
            <script>
            this.infoList =
                [{"roomId":"18962","device":"【宿舍】子衿楼-221","buildName":"\u5B50衿学生公寓",
                  "room":"子衿楼-221","syl":"38.43","XTBZ":null,
                  "mx":[{"text":"brackets ] [ escaped quote \" and backslash \\", "nested":[1,2]}]},
                 {"roomId":18963,"device":"222","syl":27.5,"XTBZ":"电表 A&1","mx":[]},
                 {"roomId":"18962","device":"重复"},
                 {"roomId":""},{"roomId":"  "},{"roomId":null},{},
                 {"roomId":"18964","XTBZ":42},
                 {"roomId":"18965"}];
            this.other = [1];
            </script>
        """.trimIndent()

        assertEquals(
            listOf(
                ZhydService.PowerDevice("18962", "【宿舍】子衿楼-221", "子衿学生公寓", "子衿楼-221", "38.43"),
                ZhydService.PowerDevice("18963", "222", syl = "27.5", xtbz = "电表 A&1"),
                ZhydService.PowerDevice("18964", xtbz = "42"),
                ZhydService.PowerDevice("18965"),
            ),
            ZhydService.parseRechargeDevices(html),
        )
    }

    @Test
    fun `returns no devices without a complete JSON array`() {
        assertTrue(ZhydService.parseRechargeDevices("<html></html>").isEmpty())
        assertTrue(ZhydService.parseRechargeDevices("""this.infoList = [{"roomId":"18962"}""").isEmpty())
    }

    @Test
    fun `validates positive decimal amounts without a maximum`() {
        for (amount in listOf("1", " 010 ", "0.01", "10.5", "10.50", "9".repeat(400) + ".99")) {
            assertNull(amount, ZhydService.validateRechargeAmount(amount))
        }
        for (amount in listOf("", "  ", "0", "000.00", "-10", "+10", "10.001", "10.", "abc", "1e3")) {
            assertNotNull(amount, ZhydService.validateRechargeAmount(amount))
        }
        assertEquals("10", ZhydService.normalizeRechargeAmount(" 010 "))
        assertEquals("10.50", ZhydService.normalizeRechargeAmount(" 0010.50 "))
        assertEquals("0.01", ZhydService.normalizeRechargeAmount("000.01"))
    }

    @Test
    fun `builds the official pay URL with UTF-8 encoded parameters`() {
        val base = "http://zhyd.sec.lit.edu.cn/zhyd/zzgd/pay"
        val defaultUrl = "$base?orderAmount=10.50&XTBZ=null&roomId=18962"
        assertEquals(defaultUrl, ZhydService.buildPayUrl("10.50", "18962"))
        assertEquals(defaultUrl, ZhydService.buildPayUrl("10.50", "18962", ""))
        assertEquals(
            "$base?orderAmount=20&XTBZ=%E7%94%B5%E8%A1%A8+A%26%2B&roomId=18%2F962",
            ZhydService.buildPayUrl("20", "18/962", "电表 A&+"),
        )
    }
}
