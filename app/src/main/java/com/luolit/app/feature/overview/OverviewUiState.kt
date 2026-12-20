package com.luolit.app.feature.overview

import com.luolit.app.core.model.CardTrade
import com.luolit.app.core.model.mdLabel
import com.luolit.app.core.model.weekdayLabelOfIso
import java.time.LocalDate

/**
 * 概览页的不可变 UI 状态。
 *
 * 和课表页一样：**页面不知道数据从哪来**。教务快照、校园卡、电费、澡堂、查寝、
 * 手动考试六条流在这里合成一份，页面只按 [cards] 的顺序逐张画。
 *
 * 卡片顺序与显隐来自 [OverviewLayout]（用户可在设置里改，见 M6）。这里额外把
 * 「这一张现在有没有内容」也算进「有没有这张卡」——**没数据的卡整张不出现**，
 * 而不是画一个空壳占住位置。
 */
data class OverviewUiState(
    /** 首行大字，如「晚上好，同学」。 */
    val greeting: String = "",
    /** 首行之后的副标题：今天的完整日期。 */
    val dateLabel: String = "",
    /** 按用户排布排好、且**有内容**的卡片，按顺序渲染。 */
    val cards: List<OverviewCardUi> = emptyList(),
    /** 正在首次加载（还没有任何快照）。 */
    val isLoading: Boolean = false,
    /** 下拉刷新 / 后台刷新进行中。 */
    val isRefreshing: Boolean = false,
    /** 没有可用登录态，正在看缓存。 */
    val readOnly: Boolean = false,
    /**
     * 只读的成因：true = 被服务端判失效，false = 从没登录或主动退出。
     * 两者都只读，但文案不同（「登录已失效」vs「未登录」），不能混成一句。
     */
    val expired: Boolean = false,
    /**
     * 刷新结果的提示条：成功 / 中性说明 / 故障。
     *
     * **没有 `error` 字段**，是有意的：`EduUiState.error` 描述的是「上一次刷新某个账户
     * 报了错」，它会一直留在状态里直到下次成功。拿它画常驻横幅，真机上出现过两种错话 ——
     * 课表已经刷成新的了、顶上还写「刷新失败」；校园卡过期的红字就在余额底下，
     * 顶上再说一遍只是噪音（见 [OverviewScreen] 里那段注释）。
     *
     * 这里只保留 [refreshNotice]：它是瞬时的，只回答「刚下拉完这一次怎么了」。
     * 长期事实由 [readOnly] 与各卡片自己的失败态承载。
     */
    val refreshNotice: RefreshNotice? = null,
    /**
     * 本机已经有一份教务快照。
     *
     * 页面靠它区分「确实没课」和「还没读到数据」：前者可以放心说「今天没有课」，
     * 后者只能请用户登录或刷新。首页把这两件事说成一件事最伤人 —— 早上打开
     * 看到「今天没有课」，人就不去上课了。
     */
    val hasSnapshot: Boolean = false,
) {
    /** 一张能画的卡都没有 —— 页面要给一句解释，而不是白屏。 */
    val isEmpty: Boolean get() = cards.isEmpty() && !isLoading
}

/**
 * 刷新结果提示条。
 *
 * 三档语气对应三种事实，不能合并成一个 `error`：
 *  - [Ok] 刷新成功，一闪而过；
 *  - [Notice] 中性说明，用户没做错任何事（主动退出后下拉、某个账户没登录被跳过）；
 *  - [Warn] 真出问题了（登录态被服务端判失效、网络故障）。
 *
 * **[title] 与 [text] 分开**：同一种语气下，标题要说的事不一定一样。中性说明有两种
 * ——「一个账户都没登录，什么都没更新」和「课表更新了、余额没更新」。把标题判断
 * 留在页面里，页面就得知道「这次到底成功了几成」，那是业务知识，不该漏到 UI 层。
 */
data class RefreshNotice(
    /** 第一行结论，如「已更新」「更新了一部分」。 */
    val title: String,
    /** 第二行的具体说明；null 表示不需要（成功时标题已经说完了）。 */
    val text: String?,
    val tone: Tone,
) {
    enum class Tone { Ok, Notice, Warn }
}

/**
 * 一张可渲染的卡。
 *
 * [section] 决定它属于排布里的哪一格；每个 payload 只对应自己的 section。
 * 用 sealed 而不是「一个大 state 类 + 到处判空」：编译器保证 `when` 不漏分支，
 * 加新卡时也不会忘了在页面里补一段。
 *
 * [OverviewSection.Power] 对应「寝室电费」；该枚举曾叫 `Grades`，旧偏好里的名字
 * 由 [OverviewLayout.parse] 迁移，页面上不再有成绩卡。
 */
sealed interface OverviewCardUi {
    val section: OverviewSection

    /** 课程状态：正在上课 / 下一节 / 今天的课已上完 / 今天没课。 */
    data class Timeline(
        val headline: StatusHeadline,
        /** 折叠态第二行的说明。FREE 时是「下次什么时候有课」。 */
        val hint: String,
        /** 当前/下一节的课程色下标；-1 表示用次要色（FREE 或没课）。 */
        val colorIndex: Int,
        val hasOngoing: Boolean,
        /** 展开区标题与说明（「今天」/「下次上课」）。 */
        val panelTitle: String,
        val panelMeta: String,
        /** 展开后要画的节点。FREE 且本学期没有更晚的课时为空。 */
        val nodes: List<TimelineNodeUi>,
        /** 超过 5 节时折叠提示的后半句，如「…还有 3 节，去课表看」；空串表示不提示。 */
        val moreHint: String = "",
        /** 今天的时间轴才有「现在」指针；下次上课不画。 */
        val axisNowMinute: Int? = null,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Timeline
    }

    /** 校园卡余额。 */
    data class Balance(
        val balance: String,
        val holder: String,
        /** 卡号一行。 */
        val detail: String,
        /** 「上次读到 21:23」；没有读到过则为空串。 */
        val staleLabel: String,
        val busy: Boolean,
        /** 最近一次失败：数字压暗并提示重新绑定。 */
        val failed: Boolean,
        /** 能不能充值。未绑定 / 卡信息不全时为 false，这时卡片上没有充值按钮。 */
        val canRecharge: Boolean = false,
        /** 正在下单。按钮转圈并禁用，避免连点下两次单。 */
        val recharging: Boolean = false,
        /** 消费流水（仅本机缓存，上拉详情弹层后按需拉取）。 */
        val trades: List<CardTrade> = emptyList(),
        val tradesAt: Long = 0L,
        val tradesDays: Int = 0,
        val tradesBusy: Boolean = false,
        val tradesError: String? = null,
        /** 实时卡状态（如「正常」「挂失」）。 */
        val cardStatus: String = "",
        val statusBusy: Boolean = false,
        val statusError: String? = null,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Card
    }

    /** 寝室电费。 */
    data class Power(
        /** 「3 号楼 412」，两个都没有时为空串。 */
        val room: String,
        val kwh: String,
        val money: String,
        /** 「预计还能用 12 天」，没有预测时为「样本还不够」。 */
        val forecast: String,
        val staleLabel: String,
        val busy: Boolean,
        /** 能不能充值。没读到房间列表时为 false。 */
        val canRecharge: Boolean = false,
        val recharging: Boolean = false,
        /** 最近每日用电，按日期从早到晚；点开卡片画折线图用。 */
        val usage: List<PowerUsagePointUi> = emptyList(),
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Power
    }

    /** 每日用电的一个点。 */
    data class PowerUsagePointUi(
        /** `2026-12-05`。 */
        val date: String,
        val kwh: Double,
    )

    /** 澡堂用水码。只显示「当前有一条待用订单」，没有订单这张卡不出现。 */
    data class Bath(
        val code: String,
        /** 「3 号楼 · 12 号位」 */
        val place: String,
        /** 「14:00–14:30」 */
        val timeRange: String,
        /** 「还剩 42 分钟」；已过期则为空串。 */
        val remaining: String,
        /** 该浴室该时段的空闲位；null = 还没查到。 */
        val freeTerminals: Int?,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Bath
    }

    /** 智能查寝。没绑定或没签到过就不出现 —— 首页不摆「去绑定」。 */
    data class Checkin(
        val statusText: String,
        val signed: Boolean,
        /** 签到时刻，没签为空串。 */
        val signedAt: String,
        /** 「距 3 号楼 120 米」；没有定位时为空串。 */
        val distance: String,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Checkin
    }

    /** 考试倒计时。一场待考都没有时不出现。 */
    data class Exams(
        val next: ExamCountdownUi,
        val rest: List<ExamCountdownUi>,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Exams
    }

    /** 待完成作业（截止日期内且未提交）。没有待完成时不出现。 */
    data class Homework(
        val next: HomeworkCountdownUi,
        val rest: List<HomeworkCountdownUi>,
        val totalCount: Int,
        val urgentCount: Int,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Homework
    }

    /** 学期进度。整学期没有周次数据时不出现。 */
    data class Semester(
        val progress: SemesterProgress,
        /** 「2026-2027-S1」 */
        val shortTerm: String,
        /** 每周课量，用于画竖条高度。 */
        val loads: List<WeekLoad>,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.Semester
    }

    /** 这一周的缩略网格。 */
    data class ThisWeek(
        /** 「9月7日 – 9月13日」 */
        val range: String,
        val days: List<WeekDayUi>,
    ) : OverviewCardUi {
        override val section: OverviewSection get() = OverviewSection.ThisWeek
    }
}

/** 时间轴上的一行。 */
sealed interface TimelineNodeUi {
    /** 一节课。展示要用的都在 mapper 里算好，页面不碰 [com.luolit.app.core.model.Lesson]。 */
    data class Lesson(
        val startTime: String,
        val endTime: String,
        /** 分钟坐标，用来按真实时长摆纵向位置。 */
        val startMinute: Int = 0,
        val endMinute: Int = 0,
        val course: String,
        val sectionLabel: String,
        val place: String,
        val phase: LessonPhase,
        val colorIndex: Int,
        /** 右侧胶囊文案：「上课中」/「已结束」/「25 分钟后」。 */
        val pill: String,
        /** 上课中那一行的页脚「现在 10:35」；其余为 null。 */
        val footer: String?,
        /** 当天的考试：用警示色与斜纹，不和课程混在一起。 */
        val isExam: Boolean = false,
    ) : TimelineNodeUi

    /** 此刻。[free] 表示课间 / 饭点 / 今天的课上完了。 */
    data class Now(
        val clock: String,
        val free: Boolean,
        /** 分钟坐标，用来把指针放在轴的准确位置。 */
        val atMinute: Int = 0,
    ) : TimelineNodeUi
}

/** 一场待考考试。 */
data class ExamCountdownUi(
    val course: String,
    /** 「11月17日 周二 · 09:00–11:00」 */
    val schedule: String,
    /** 「XD415 · 12 号」；都没有时为「考场待定」。 */
    val place: String,
    /** 备注（期中 / 期末 / 补考），没有则为空串。 */
    val note: String,
    /** 主卡上的大数字：「进行中」/「今天」/「5」 */
    val big: String,
    /** 大数字下面的小字：「天后」；进行中或今天为空串。 */
    val unit: String,
    /** 后续几场右侧的短标签：「明天」/「6 天后」。 */
    val shortLabel: String,
    val running: Boolean,
)

/** 一项待完成作业（严格只包含本学期内、未提交且仍在截止日期前的作业）。 */
data class HomeworkCountdownUi(
    val name: String,
    val course: String,
    /** 主卡上的大数字，例如「6」「2」「45」。 */
    val big: String,
    /** 大数字下的单位：「小时」「天」「分钟」。 */
    val unit: String,
    /** 后续几条右侧的短标签：「剩 2 天」。 */
    val shortLabel: String,
    val urgent: Boolean,
    val warn: Boolean,
)

/** 「这一周」网格里的一天。 */
data class WeekDayUi(
    /** 「一」…「日」：网格里只放一个字，整行 7 列才放得下。 */
    val weekdayChar: String,
    val isToday: Boolean,
    /** 4 个大节，每格一项。 */
    val slots: List<WeekSlotUi>,
)

/** 缩略网格里的一格。 */
data class WeekSlotUi(
    /** 这一格里有几门课。0 = 没课。 */
    val count: Int,
    /** 课程色的稳定下标，页面据此取色。没课时为 0、不参与取色。 */
    val colorIndex: Int,
    /** 一格多门课时显示的首字；只有一门时为空串（色块本身就够了）。 */
    val initial: String,
)

/**
 * 概览首行那个称呼上面的问候语。
 *
 * 按小时分段而不是「上午/下午」两段：晚上八点看到「下午好」比看到「晚上好」
 * 更别扭，而这行字是每天第一眼看到的东西。
 */
fun greetingOf(hour: Int): String = when (hour) {
    in 5..8 -> "早上好"
    in 9..11 -> "上午好"
    in 12..13 -> "中午好"
    in 14..17 -> "下午好"
    in 18..22 -> "晚上好"
    else -> "夜深了"
}

/** 副标题：今天的完整日期「9月7日 周一」。 */
fun dateLabelOf(today: LocalDate): String = "${today.mdLabel()} ${weekdayLabelOfIso(today.dayOfWeek.value)}"