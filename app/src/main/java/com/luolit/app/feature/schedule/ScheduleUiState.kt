package com.luolit.app.feature.schedule

/**
 * 课表展示模式。
 *
 * - [Week]：整周课表网格（智能 5/7 列，周末无课自动收起为 5 列，按真实时间压缩空档排布）。
 * - [Day]：单日长条时间轴（顶部周一至周日日期条 + 下方所选单日的长条卡片）。
 */
enum class ScheduleViewMode(val key: String) {
    Week("week"),
    Day("day"),
    ;

    companion object {
        fun of(key: String?): ScheduleViewMode = when (key?.trim()?.lowercase()) {
            "day" -> Day
            else -> Week
        }
    }
}

/**
 * 课表页的不可变 UI 状态。
 *
 * 页面不需要知道 Lesson 是教务哪次请求来的，也不用管周次的边界，
 * 那些都在 [scheduleUiStateOf] 里算完了。
 */
data class ScheduleUiState(
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    /** 没有可用登录态，正在看缓存。 */
    val readOnly: Boolean = false,
    /** 学期名，如「2026-2027 学年第一学期」；没有数据时为空串。 */
    val termLabel: String = "",
    /** 周次选项，按教学周顺序。空列表 = 没有课表。 */
    val weeks: List<ScheduleWeekUi> = emptyList(),
    /** 当前显示第几周（[weeks] 的下标）。 */
    val weekIndex: Int = 0,
    /** 当前这一周的日期范围，如「9月1日 – 9月7日」。 */
    val weekRange: String = "",
    /** 当前这一周的月份标签，如「12月」（周网格左上角显示）。 */
    val monthLabel: String = "",
    /** 这一周的每一天。整周没课时也保留 7 天，让用户看清是放假而不是数据丢了。 */
    val days: List<ScheduleDayUi> = emptyList(),
    /** 这一周共有几节课。 */
    val lessonCount: Int = 0,
    /** 是否是「本周」（判断要不要显示「回到本周」）。 */
    val isCurrentWeek: Boolean = false,
    /** 当前展示模式（整周网格 / 单日长条）。 */
    val viewMode: ScheduleViewMode = ScheduleViewMode.Week,
    /** 此刻的分钟数（0..1439），用于在周网格的「今天」列画当前时刻线；< 0 表示不画。 */
    val nowMinute: Int = -1,
    val error: String? = null,
) {
    /**
     * 周网格实际展示的列：智能 5/7 列。
     * 周六或周日有课时展开为 7 列；周末均无课时自动收起为 5 列（周一至周五），格子更宽更易读。
     */
    val visibleGridDays: List<ScheduleDayUi>
        get() {
            if (days.size <= 5) return days
            val hasWeekendLessons = days.any { it.weekday >= 6 && it.lessons.isNotEmpty() }
            return if (hasWeekendLessons) days else days.take(5)
        }
}

/** 周次下拉里的一项。 */
data class ScheduleWeekUi(
    val index: Int,
    val no: Int,
    /** 「9月1日 – 9月7日」 */
    val range: String,
    /** 「12 节 · 8 门」 */
    val detail: String,
    /** 「本周」/「含今天」，都没有时为空串。 */
    val badge: String,
)

/** 某一天。 */
data class ScheduleDayUi(
    val date: String,
    /** 周几，1 = 周一。 */
    val weekday: Int,
    /** 「周一」 */
    val weekdayLabel: String,
    /** 「9月1日」 */
    val dateLabel: String,
    val isToday: Boolean,
    val lessons: List<ScheduleLessonUi>,
    /** 「一」..「日」，用于周网格表头与日视图日期条。 */
    val shortWeekday: String = weekdayLabel.removePrefix("周"),
    /** 当月第几天，如「7」，用于周网格表头与日视图日期条。 */
    val dayOfMonth: String = "",
) {
    val isEmpty: Boolean get() = lessons.isEmpty()
}

/**
 * 一节课。
 *
 * 展示要用的都在这儿算好，页面不碰 [com.luolit.app.core.model.Lesson] 的格式细节：
 * 时间怎么显示、节次怎么写、教室怎么精简、算不算「正在上」。
 */
data class ScheduleLessonUi(
    val course: String,
    val teacher: String,
    val place: String,
    /** 「09:00」 */
    val startTime: String,
    /** 「10:40」 */
    val endTime: String,
    /** 「01-02 节」 */
    val sectionLabel: String,
    /** 页面里的第几节起（用于午休分界与时间轴刻度）。 */
    val startSection: Int,
    /** 这一天里它是不是正在上。 */
    val ongoing: Boolean,
    /** 这一天里它是不是已经上完了。 */
    val done: Boolean,
    /** 课程色的稳定下标，页面据此取色。 */
    val colorIndex: Int,
    /** 开始时刻（从 00:00 起的分钟数）。 */
    val startMinute: Int = 0,
    /** 结束时刻（从 00:00 起的分钟数）。 */
    val endMinute: Int = 0,
    /** 网格紧凑卡片用的精简地点，如「@XC207」。 */
    val shortPlace: String = "",
    /** 从上课地点拆出的校区名，如「开元校区」；拆不出来时为空串。 */
    val campus: String = "",
    /** 所属教学周序号（0 表示未知）。 */
    val weekNumber: Int = 0,
)
