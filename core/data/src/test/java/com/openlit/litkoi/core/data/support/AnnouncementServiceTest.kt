package com.openlit.litkoi.core.data.support

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnouncementServiceTest {

    @Test
    fun `公告地址指向仓库根目录的 ANNOUNCEMENT_md`() {
        assertTrue(AnnouncementService.API_URL.endsWith("/contents/ANNOUNCEMENT.md"))
    }

    @Test
    fun `读取公告会统一换行并去掉首尾空白`() = runTest {
        val text = AnnouncementService.fetch(fetcher = { "\r\n  第一行\r\n第二行  \r\n" })
        assertEquals("第一行\n第二行", text)
    }

    @Test
    fun `空文件按空串返回`() = runTest {
        assertEquals("", AnnouncementService.fetch(fetcher = { " \n " }))
    }
}
