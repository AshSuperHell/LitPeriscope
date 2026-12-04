package com.luolit.app.core.model

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 日期与「周几」的文案。
 *
 * 放在 `core:model` 而不是某个页面里：**课表、考试、概览三个页面都要用同一套说法**。
 * 早先三个 mapper 各自抄了一份 `WEEKDAYS` 列表，取值口径还不统一（有的从 0 起、
 * 有的从 1 起），改动时漏一处就会出现「课表写周三、考试卡写周二」。
 */

private val WEEKDAYS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private val MONTH_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")

/** 「9月7日」 */
fun LocalDate.mdLabel(): String = format(MONTH_DAY)

/**
 * 传 **0..6 下标**取「周一」…「周日」。
 *
 * 越界给空串而不是抛异常：脏数据（手工改过的偏好、接口多给一天）不该让整张卡崩掉。
 */
fun weekdayLabel(index: Int): String = WEEKDAYS.getOrElse(index) { "" }

/** 传 **ISO 星期序号**（1 = 周一 … 7 = 周日）取「周一」。 */
fun weekdayLabelOfIso(isoDay: Int): String = WEEKDAYS.getOrElse(isoDay - 1) { "" }