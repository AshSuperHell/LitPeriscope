package com.openlit.litkoi.core.data.jw

import java.time.LocalDate

object WeekAnchor {

    @JvmStatic
    fun mondayOf(day: LocalDate): LocalDate = day.minusDays((day.dayOfWeek.value - 1).toLong())

    @JvmStatic
    fun anchorMonday(day: LocalDate): LocalDate {
        val dow = day.dayOfWeek.value
        return if (dow >= 6) day.plusDays((8 - dow).toLong()) else mondayOf(day)
    }
}
