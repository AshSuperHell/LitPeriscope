package com.luolit.app.core.data.jw

import java.time.LocalDate

/**
 * 周次锚点的唯一实现。
 *
 * 三个地方要用「这周的周一」，规则还不完全一样，所以这里把规则显式拆成两个函数，
 * 而不是像以前那样各写一份 `minusDays(dow - 1)`：
 *  - [mondayOf]：纯粹的本周一，桌面小组件用（点卡片是按自然周翻的）
 *  - [anchorMonday]：周末自动跳到下周一，主界面用（周末看下周的安排）
 */
object WeekAnchor {

    /** 自然周的周一。 */
    @JvmStatic
    fun mondayOf(day: LocalDate): LocalDate = day.minusDays((day.dayOfWeek.value - 1).toLong())

    /** 主界面锚点：周六、周日算下一周。 */
    @JvmStatic
    fun anchorMonday(day: LocalDate): LocalDate {
        val dow = day.dayOfWeek.value
        return if (dow >= 6) day.plusDays((8 - dow).toLong()) else mondayOf(day)
    }
}
