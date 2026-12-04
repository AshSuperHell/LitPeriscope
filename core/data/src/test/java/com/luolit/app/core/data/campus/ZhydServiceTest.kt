package com.luolit.app.core.data.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import com.luolit.app.core.data.campus.ZhydService

/**
 * 智慧用电（寝室电费）页面解析测试。
 */
class ZhydServiceTest {

    @Test
    fun `解析标准电费页所有字段`() {
        val html = """
            <li class="mui-table-view-cell">绑定楼栋 <span class="mui-badge mui-badge-primary"> 子衿学生公寓 </span></li>
            <li class="mui-table-view-cell">绑定房间 <span class="mui-badge">子衿楼-220</span></li>
            <li class="mui-table-view-cell">剩余电量 <span class="mui-badge mui-badge-success"> 116.07 </span></li>
            <li class="mui-table-view-cell">剩余金额 <span class="mui-badge">65.00</span></li>
            <li class="mui-table-view-cell">剩余补助 <span class="mui-badge">10.00</span></li>
            <li class="mui-table-view-cell">剩余补助金额 <span class="mui-badge">5.50</span></li>
        """.trimIndent()

        val info = ZhydService.parse(html)
        assertNotNull(info)
        assertEquals("子衿学生公寓", info!!.building)
        assertEquals("子衿楼-220", info.room)
        assertEquals("116.07", info.kwh)
        assertEquals("65.00", info.money)
        assertEquals("10.00", info.subsidy)
        assertEquals("5.50", info.subsidyMoney)
    }

    @Test
    fun `缺少剩余电量时返回 null`() {
        val html = """<li class="mui-table-view-cell">绑定房间 <span class="mui-badge">子衿楼-220</span></li>"""
        assertNull(ZhydService.parse(html))
    }

    @Test
    fun `解析 ydmx 用电明细列表并标准化为上一天日期`() {
        val html = """
            <ul class="mui-table-view content-box">
              <div class="mui-scroll-wrapper"><div class="mui-scroll">
                <li class="mui-table-view-cell"> 2026/11/26 0:01:37 <span class="mui-badge mui-badge-primary">4.22</span> </li>
                <li class="mui-table-view-cell"> 2026/11/25 0:07:03 <span class="mui-badge mui-badge-primary">4.59</span> </li>
                <li class="mui-table-view-cell"> 2026/11/9 0:09:28 <span class="mui-badge mui-badge-primary">5.57</span> </li>
                <li class="mui-table-view-cell"> 2026/11/1 0:01:05 <span class="mui-badge mui-badge-primary">3.88</span> </li>
              </div></div>
            </ul>
        """.trimIndent()
        val list = ZhydService.parseDailyHistory(html)
        assertEquals(4, list.size)
        assertEquals(ZhydService.DailyUsage("2026-11-25", 4.22), list[0])
        assertEquals(ZhydService.DailyUsage("2026-11-24", 4.59), list[1])
        assertEquals(ZhydService.DailyUsage("2026-11-08", 5.57), list[2])
        assertEquals(ZhydService.DailyUsage("2026-10-31", 3.88), list[3])
    }
}
