package com.luolit.app.feature.schedule

/**
 * 课表页的不可变 UI 状态。
 *
 * 只有一种形态：**按天分组 + 每天一条时间轴**。重构前的旧界面还有一套 7 列网格
 * （横屏/平板用），但那一套要按分钟比例摆卡片、要处理自动缩放和刻度碰撞，
 * 维护成本是竖屏这套的四五倍，而手机横屏看课表本来就不是主要场景 —— 这里不做。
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
    /** 这一周的每一天。整周没课时也保留 7 天，让用户看清是放假而不是数据丢了。 */
    val days: List<ScheduleDayUi> = emptyList(),
    /** 这一周共有几节课。 */
    val lessonCount: Int = 0,
    /** 是否是「本周」（判断要不要显示「回到本周」）。 */
    val isCurrentWeek: Boolean = false,
    val error: String? = null,
)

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
) {
    val isEmpty: Boolean get() = lessons.isEmpty()
}

/**
 * 一节课。
 *
 * 展示要用的都在这儿算好，页面不碰 [com.luolit.app.core.model.Lesson] 的格式细节：
 * 时间怎么显示、节次怎么写、教室要不要拆两行、算不算「正在上」。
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
    /** 页面里的第几节起（用于午休分界判断）。 */
    val startSection: Int,
    /** 这一天里它是不是正在上。 */
    val ongoing: Boolean,
    /** 这一天里它是不是已经上完了。 */
    val done: Boolean,
    /** 课程色的稳定下标，页面据此取色。 */
    val colorIndex: Int,
)