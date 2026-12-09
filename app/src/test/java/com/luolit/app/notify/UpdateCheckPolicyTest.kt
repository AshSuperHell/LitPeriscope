package com.luolit.app.notify

import java.time.LocalDateTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动检查更新的「9 点后、每天一次」规则。
 *
 * 打开应用会频繁触发；先过 [UpdateCheckPolicy.isDue] 再决定要不要发网络请求。
 */
class UpdateCheckPolicyTest {

    private val day = LocalDateTime.of(2026, 12, 9, 9, 0)

    @Test
    fun `9 点前不查，9 点整开始查`() {
        assertFalse(UpdateCheckPolicy.isDue("", day.withHour(8).withMinute(59)))
        assertTrue(UpdateCheckPolicy.isDue("", day))
        assertTrue(UpdateCheckPolicy.isDue("", day.withHour(15)))
    }

    @Test
    fun `同一天只查一次，第二天才重新到期`() {
        assertFalse(UpdateCheckPolicy.isDue("2026-12-09", day.withHour(18)))
        assertTrue(UpdateCheckPolicy.isDue("2026-12-08", day))
        assertTrue(UpdateCheckPolicy.isDue("2026-12-08", day.plusDays(1)))
    }

    @Test
    fun `today 用本地日期字符串`() {
        assertTrue(UpdateCheckPolicy.today(day) == "2026-12-09")
    }
}
