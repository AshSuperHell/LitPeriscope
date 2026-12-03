package com.luolit.app.ui

import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val WEEKDAY = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val MONTH_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")

fun LocalDate.mdLabel(): String = format(MONTH_DAY)

fun weekdayLabel(index: Int): String = WEEKDAY.getOrElse(index) { "" }
