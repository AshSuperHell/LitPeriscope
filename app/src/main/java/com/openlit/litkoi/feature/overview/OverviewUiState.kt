package com.openlit.litkoi.feature.overview

import com.openlit.litkoi.core.model.CardTrade
import com.openlit.litkoi.core.model.mdLabel
import com.openlit.litkoi.core.model.weekdayLabelOfIso
import java.time.LocalDate

data class OverviewUiState(
    val greeting: String = "",
    val dateLabel: String = "",
    val cards: List<OverviewCardUi> = emptyList(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val readOnly: Boolean = false,
    //两者都只读，但文案不同（「登录已失效」vs「未登录」），不能混成一句。
    val expired: Boolean = false,
    val refreshNotice: RefreshNotice? = null,
    //页面靠它区分「确实没课」和「还没读到数据」：前者可以放心说「今天没有课」，后者只能请用户登录或刷新。
    val hasSnapshot: Boolean = false,
) {
    val isEmpty: Boolean get() = cards.isEmpty() && !isLoading
}

//三档语气对应三种事实，不能合并成一个 error
data class RefreshNotice(
    val title: String,
    val text: String?,
    val tone: Tone,
) {
    enum class Tone { Ok, Notice, Warn }
}

//用 sealed 而不是「一个大 state 类 + 到处判空」：编译器保证 when 不漏分支，加新卡时也不会忘了在页面里补一段。
sealed interface OverviewCardUi {
    val section: OverviewSection

    data class Timeline(
        val headline: StatusHeadline,
        val hint: String,
        val colorIndex: Int,
        val hasOngoing: Boolean,
        val panelTitle: String,
        val panelMeta: String,
        val nodes: List<TimelineNodeUi>,
        val moreHint: String = "",
        val axisNowMinute: Int? = null,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Timeline
    }

    data class Balance(
        val balance: String,
        val holder: String,
        val detail: String,
        val staleLabel: String,
        val busy: Boolean,
        val failed: Boolean,
        val canRecharge: Boolean = false,
        //按钮转圈并禁用，避免连点下两次单。
        val recharging: Boolean = false,
        val trades: List<CardTrade> = emptyList(),
        val tradesAt: Long = 0L,
        val tradesDays: Int = 0,
        val tradesBusy: Boolean = false,
        val tradesError: String? = null,
        val cardStatus: String = "",
        val statusBusy: Boolean = false,
        val statusError: String? = null,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Card
    }

    data class Power(
        val room: String,
        val kwh: String,
        val money: String,
        val forecast: String,
        val staleLabel: String,
        val busy: Boolean,
        val canRecharge: Boolean = false,
        val recharging: Boolean = false,
        val usage: List<PowerUsagePointUi> = emptyList(),
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Power
    }

    data class PowerUsagePointUi(
        val date: String,
        val kwh: Double,
    )

    data class Bath(
        val code: String,
        val place: String,
        val timeRange: String,
        val remaining: String,
        val freeTerminals: Int?,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Bath
    }

    data class Checkin(
        val statusText: String,
        val signed: Boolean,
        val signedAt: String,
        val distance: String,
        val attendanceStatusText: String = "",
        val attendanceSigned: Boolean = false,
        val attendanceAt: String = "",
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Checkin
    }

    data class Exams(
        val next: ExamCountdownUi,
        val rest: List<ExamCountdownUi>,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Exams
    }

    data class Homework(
        val next: HomeworkCountdownUi,
        val rest: List<HomeworkCountdownUi>,
        val totalCount: Int,
        val urgentCount: Int,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Homework
    }

    data class Semester(
        val progress: SemesterProgress,
        val shortTerm: String,
        val loads: List<WeekLoad>,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Semester
    }

    data class ThisWeek(
        val range: String,
        val days: List<WeekDayUi>,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.ThisWeek
    }
}

sealed interface TimelineNodeUi {
    data class Lesson(
        val startTime: String,
        val endTime: String,
        val startMinute: Int = 0,
        val endMinute: Int = 0,
        val course: String,
        val sectionLabel: String,
        val place: String,
        val phase: LessonPhase,
        val colorIndex: Int,
        val pill: String,
        val footer: String?,
        val isExam: Boolean = false,
    ) : TimelineNodeUi

    data class Now(
        val clock: String,
        val free: Boolean,
        val atMinute: Int = 0,
    ) : TimelineNodeUi
}

data class ExamCountdownUi(
    val course: String,
    val schedule: String,
    val place: String,
    val note: String,
    val big: String,
    val unit: String,
    val shortLabel: String,
    val running: Boolean,
)

data class HomeworkCountdownUi(
    val name: String,
    val course: String,
    val big: String,
    val unit: String,
    val shortLabel: String,
    val urgent: Boolean,
    val warn: Boolean,
)

data class WeekDayUi(
    val weekdayChar: String,
    val isToday: Boolean,
    val slots: List<WeekSlotUi>,
)

data class WeekSlotUi(
    val count: Int,
    val colorIndex: Int,
    val initial: String,
)

fun greetingOf(hour: Int): String = when (hour) {
    in 5..8 -> "早上好"
    in 9..11 -> "上午好"
    in 12..13 -> "中午好"
    in 14..17 -> "下午好"
    in 18..22 -> "晚上好"
    else -> "夜深了"
}

fun dateLabelOf(today: LocalDate): String = "${today.mdLabel()} ${weekdayLabelOfIso(today.dayOfWeek.value)}"