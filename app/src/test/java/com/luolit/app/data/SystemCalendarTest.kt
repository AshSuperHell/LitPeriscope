package com.luolit.app.data

import com.luolit.app.data.campus.calendarOccurrence
import com.luolit.app.model.TimeSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class SystemCalendarTest {
    @Test
    fun `全天日程使用 UTC 日期并排除午夜结束日`() {
        val first = LocalDate.parse("2026-12-11").toEpochDay()
        val event = calendarOccurrence(
            1, millis("2026-12-11T00:00:00Z"), millis("2026-12-13T00:00:00Z"),
            "会议", true, "", ZoneId.of("America/Los_Angeles"),
        )
        assertEquals(listOf(first, first + 1), event.occurrenceDays().toList())
        assertTrue(event.slotOn(first).allDay)
    }

    @Test
    fun `跨午夜的首尾两天各保留当地时段`() {
        val first = LocalDate.parse("2026-12-11").toEpochDay()
        val event = calendarOccurrence(
            2, millis("2026-12-11T15:30:00Z"), millis("2026-12-12T00:15:00Z"),
            "值班", false, "", ZoneId.of("Asia/Shanghai"),
        )
        assertEquals(TimeSlot("23:30", "23:59"), event.slotOn(first))
        assertEquals(TimeSlot("00:00", "08:15"), event.slotOn(first + 1))
    }

    private fun millis(timestamp: String) = Instant.parse(timestamp).toEpochMilli()
}
