package com.luolit.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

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
}
