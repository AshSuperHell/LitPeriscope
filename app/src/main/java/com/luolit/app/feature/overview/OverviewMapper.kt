package com.luolit.app.feature.overview

import com.luolit.app.core.data.chaoxing.ChaoxingHomework
import com.luolit.app.core.data.chaoxing.ChaoxingService
import com.luolit.app.core.model.CourseColor
import com.luolit.app.core.model.Exam
import com.luolit.app.core.model.Lesson
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.TermCode
import com.luolit.app.core.model.Week
import com.luolit.app.model.RefreshMark
import com.luolit.app.core.model.mdLabel
import com.luolit.app.core.model.weekdayLabelOfIso
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/**
 * 六条数据流 + 卡片排布 + 此刻 → 概览页 UI 状态。
 *
 * 只算「这一页要显示什么」，不碰网络、不碰磁盘、不碰 Android。
 * 时间全部从参数进来（[today] / [nowMinute] / [nowMillis]），否则「正在上课」「还剩多久」
 * 「上次读到几点」这三类东西在单测里根本断言不了。
 *
 * ## 为什么把「有没有内容」算在 mapper 里
 *
 * 卡片排布（[OverviewLayout]）只说「用户想不想要这张卡」，不说「这张卡现在有没有东西可显示」。
 * 两个条件都满足才渲染：用户开着「校园卡」但没绑卡时，首页不该摆一张写着「绑定后可见」的空壳
 * —— 绑定入口在设置里，首页摆空壳只会让人以为加载失败。
 *
 * 唯一的例外是课程状态卡：只要**有快照**它就永远有话可说（哪怕「今天没有课」），
 * 所以有快照时它总是渲染。没有快照时整页都很空，交给页面的空态去说明原因 ——
 * 把「还没读到数据」画成「今天没有课」会让人真的以为今天没课。
 */
fun overviewUiStateOf(
    snapshot: Snapshot?,
    layout: OverviewLayout,
    nameMode: com.luolit.app.model.NameMode,
    nickname: String,
    card: com.luolit.app.model.CardUiState,
    power: com.luolit.app.model.PowerUiState,
    bath: com.luolit.app.model.BathUiState,
    checkin: com.luolit.app.model.CheckinUiState,
    manualExams: List<Exam>,
    homeworks: List<ChaoxingHomework> = emptyList(),
    ignoredHomeworkIds: Set<String> = emptySet(),
    isLoading: Boolean = false,
    isRefreshing: Boolean = false,
    readOnly: Boolean = false,
    expired: Boolean = false,
    refreshMark: RefreshMark = RefreshMark.None,
    refreshReason: String? = null,
    today: LocalDate = LocalDate.now(),
    nowMinute: Int = nowMinuteOf(),
    nowMillis: Long = System.currentTimeMillis(),
): OverviewUiState {
    val data = snapshot?.data
    val weeks = data?.weeks.orEmpty()
    val todayIso = today.toString()
    // 今天在哪一周：优先按「今天落在哪一周」，教务的 currentWeek 周末会提前跳变
    val week = weeks.firstOrNull { w -> w.days.any { it.date == todayIso } }
        ?: weeks.firstOrNull { it.no == data?.currentWeek }
        ?: weeks.firstOrNull()
    val lessons = week?.lessonsOn(todayIso).orEmpty()

    val built = buildCards(
        weeks = weeks,
        lessons = lessons,
        week = week,
        snapshot = snapshot,
        card = card,
        power = power,
        bath = bath,
        checkin = checkin,
        manualExams = manualExams,
        homeworks = homeworks,
        ignoredHomeworkIds = ignoredHomeworkIds,
        today = today,
        nowMinute = nowMinute,
        nowMillis = nowMillis,
    )

    // 按用户排布逐格取：排布里有、且这一格确实有内容的才画。
    // 用 mapNotNull 而不是先过滤再排序 —— 排布里的隐藏项已经不在 visible 里了，
    // 这里只负责把「没数据」那一格丢掉，位置关系仍由 layout.visible 决定。
    val bySection = built.associateBy { it.section }
    val cards = layout.visible.mapNotNull { bySection[it] }

    return OverviewUiState(
        greeting = "${greetingOf(nowMinute / 60)}，${overviewName(nameMode, nickname, snapshot?.user?.name)}",
        dateLabel = dateLabelOf(today),
        cards = cards,
        isLoading = isLoading,
        isRefreshing = isRefreshing,
        readOnly = readOnly,
        expired = expired,
        refreshNotice = refreshNoticeOf(refreshMark, refreshReason),
        hasSnapshot = snapshot != null,
    )
}

/**
 * [RefreshMark] + 原因 → 概览页那条提示。
 *
 * `None` 不显示任何东西（首屏进来就是这个状态，不该有横幅）；`Ok` 也只给一句短的，
 * 因为它紧跟着下拉动作出现，用户已经知道自己在刷新。
 *
 * 原因由 `EduController.refresh` 算好（见 `refreshReasonLabel`），这里不重复判断
 * 「为什么失败」—— 那需要知道 jw / card 各自的授权结果，mapper 拿不到那些细节。
 */
private fun refreshNoticeOf(mark: RefreshMark, reason: String?): RefreshNotice? {
    val text = reason?.trim().orEmpty().ifBlank { null }
    return when (mark) {
        RefreshMark.None -> null
        // 成功时标题已经说完，第二行留空
        RefreshMark.Ok -> RefreshNotice("已更新", null, RefreshNotice.Tone.Ok)
        RefreshMark.Notice -> RefreshNotice(
            "没有更新",
            text ?: "没有可用账户",
            RefreshNotice.Tone.Notice,
        )
        // 一半成功：标题不能写「刷新失败」（课表确实是新的），也不能写「已更新」
        // （余额还停在旧数字上）。标题只说「更新了一部分」，哪个账户没成由副标题交代。
        RefreshMark.Partial -> RefreshNotice(
            "更新了一部分",
            text ?: "部分账户未更新",
            RefreshNotice.Tone.Notice,
        )
        RefreshMark.Warn -> RefreshNotice(
            "刷新失败",
            text ?: "请检查网络后重试",
            RefreshNotice.Tone.Warn,
        )
    }
}

/**
 * 生成全部**有内容**的卡片，顺序按枚举（真正的顺序由调用方按排布重排）。
 *
 * 拆出来是为了让「哪些卡有内容」这一条规则集中在一处：八种卡各自的进入条件
 * 都在这里，看一遍就知道首页会长什么样。
 */
private fun buildCards(
    weeks: List<Week>,
    lessons: List<Lesson>,
    week: Week?,
    snapshot: Snapshot?,
    card: com.luolit.app.model.CardUiState,
    power: com.luolit.app.model.PowerUiState,
    bath: com.luolit.app.model.BathUiState,
    checkin: com.luolit.app.model.CheckinUiState,
    manualExams: List<Exam>,
    homeworks: List<ChaoxingHomework>,
    ignoredHomeworkIds: Set<String>,
    today: LocalDate,
    nowMinute: Int,
    nowMillis: Long,
): List<OverviewCardUi> {
    val out = ArrayList<OverviewCardUi>(OverviewSection.entries.size)
    val allExams = com.luolit.app.core.data.jw.ManualExam.merge(
        snapshot?.data?.exams.orEmpty(),
        manualExams,
    )
    val todayIso = today.toString()

    // 课程状态：**有快照才画**。
    //
    // 这里曾经无条件画，于是全新安装（没有快照）时首页写着「今天没有课 ·
    // 本学期没有更晚的课了」—— 把「没读到数据」说成了「没有课」，是这个页面
    // 最容易骗到人的一句话。没有快照时留白更诚实，由页面给空态。
    if (snapshot != null) {
        // 当天的考试也进时间轴：它实实在在占掉一段时间，和课排在同一根轴上
        out += buildTimeline(
            lessons = lessons,
            weeks = weeks,
            allExams = allExams,
            today = today,
            nowMinute = nowMinute,
        )
    }

    // 校园卡：绑过卡、或者曾经读到过余额。两者都没有 = 没数据，不摆空壳
    if (card.bound || card.hasBalance) {
        out += buildBalance(card = card)
    }

    // 电费：读到过读数才画
    if (power.hasData) {
        out += buildPower(power = power)
    }

    // 澡堂：只有「手上有一个待用订单」才值得占首页一格。
    // 没订单时这张卡只能说「去预约」，那是澡堂页的事
    bath.activeOrder?.let {
        out += buildBath(bath = bath, today = today, nowMinute = nowMinute)
    }

    // 查寝：绑过且读到过状态才画
    if (checkin.bound && checkin.loaded) {
        out += buildCheckin(checkin)
    }

    // 考试倒计时：「还没考完」的最近几场，一场都没有时整块不出现
    val exams = upcomingExams(
        exams = allExams,
        today = today,
        now = nowMinute,
    )
    if (exams.isNotEmpty()) {
        out += buildExams(exams = exams, today = today, nowMinute = nowMinute)
    }

    // 待完成作业：本学期未提交且未截止（含未设期限），排除已忽略，最早截止排最上面；没有时整块不出现
    val termCourses = weeks
        .flatMap { it.lessons }
        .map { it.course.trim() }
        .filter { it.isNotBlank() }
        .distinct()
    val pendingHomeworks = ChaoxingService.activePendingHomeworks(homeworks, termCourses)
        .filter { it.id !in ignoredHomeworkIds }
    if (pendingHomeworks.isNotEmpty()) {
        out += buildHomeworkCard(pendingHomeworks)
    }

    // 学期进度：没有周次数据时整块不出现
    semesterProgress(weeks, snapshot?.data?.currentWeek ?: 0, today)?.let { progress ->
        out += OverviewCardUi.Semester(
            progress = progress,
            shortTerm = shortTermLabel(snapshot?.data?.term?.label.orEmpty()),
            loads = weekLoads(weeks),
        )
    }

    // 这一周：没有当前周就不画（开学前、放假后都可能没有）
    if (week != null) {
        out += buildThisWeek(week = week, today = today)
    }

    return out
}

// ---------------------------------------------------------------------------
// 课程状态卡
// ---------------------------------------------------------------------------

private fun buildTimeline(
    lessons: List<Lesson>,
    weeks: List<Week>,
    allExams: List<Exam>,
    today: LocalDate,
    nowMinute: Int,
): OverviewCardUi.Timeline {
    val headline = headlineOf(lessons, nowMinute)
    // tone 1 = 今天的课上完了，2 = 今天没课。两种都是「此刻彻底空闲」
    val free = headline.tone != 0
    val todayIso = today.toString()
    val todayExams = allExams.filter {
        it.date == todayIso && it.startTime.isNotBlank() && it.endTime.isNotBlank()
    }
    // 已结束的考试不再算「今天还有」，也绝不进今天的时间轴计数与节点：
    // 只考完一场、下午还有课时，旧逻辑仍把这场算进「今天」的考试数，考完还显示还有考试。
    val remainingTodayExams = todayExams.filter { it.endMinute > nowMinute }
    val futureExams = allExams.filter {
        it.date > todayIso && it.startTime.isNotBlank() && it.endTime.isNotBlank()
    }
    // 有空档但今天还有未结束的考试时，展开要看「今天」：考试是今天的事，
    // 切到「下次上课」会把它藏掉；全部考完后直接切回下次安排。
    val showToday = !free || remainingTodayExams.isNotEmpty()
    val nextDay = if (!showToday) nextClassDay(weeks, today, nowMinute) else null
    // 只有考试、没有课的日子也要能成为「下次安排」，否则手动加的明天考试会消失
    val nextExamDate = if (!showToday) futureExams.minOfOrNull { it.date } else null
    val nextDate = listOfNotNull(nextDay?.date?.toString(), nextExamDate).minOrNull()
    val nextLessons = when {
        nextDate == null -> emptyList()
        nextDay?.date?.toString() == nextDate -> nextDay.lessons
        else -> emptyList()
    }
    val nextExams = if (nextDate == null) emptyList() else futureExams.filter { it.date == nextDate }
    val entries = timelineOf(lessons, nowMinute)
    val hasOngoing = entries.any { it.phase == LessonPhase.Ongoing }

    // 折叠态的强调色：正在上/下一节那门课的颜色；空闲时没有颜色可用
    val colorIndex = if (free) {
        -1
    } else {
        entries.firstOrNull { it.phase != LessonPhase.Done }
            ?.let { CourseColor.indexOf(it.lesson.course) } ?: -1
    }

    val panelTitle: String
    val panelMeta: String
    val nodes: List<TimelineNodeUi>
    var moreHint = ""
    if (showToday) {
        panelTitle = "今天"
        panelMeta = buildList {
            if (lessons.isNotEmpty()) add("${lessons.size} 节")
            if (remainingTodayExams.isNotEmpty()) add("${remainingTodayExams.size} 场考试")
        }.joinToString(" · ").ifBlank { "没有排课" }
        nodes = todayNodes(lessons = lessons, exams = remainingTodayExams, now = nowMinute)
    } else {
        panelTitle = when {
            nextDate == null -> "下次上课"
            nextLessons.isEmpty() -> "下次考试"
            else -> "下次上课"
        }
        if (nextDate == null) {
            panelMeta = "本学期没有更晚的安排"
            nodes = emptyList()
        } else {
            val date = LocalDate.parse(nextDate)
            panelMeta = buildList {
                add(nextDayLabel(date, today))
                if (nextLessons.isNotEmpty()) add("共 ${nextLessons.size} 节")
                if (nextExams.isNotEmpty()) add("${nextExams.size} 场考试")
            }.joinToString(" · ")
            // 最多铺 6 项：再多就把概览撑得很长，剩下的去课表页看
            val all = nextLessons.map { lesson ->
                lesson.toNode(phase = LessonPhase.Upcoming, pill = null, footer = null)
            } + nextExams.map { it.toNode(nowMinute, upcomingOnly = true) }
            nodes = all.sortedBy { it.startMinute }.take(NEXT_PANEL_LIMIT)
            val hidden = all.size - NEXT_PANEL_LIMIT
            if (hidden > 0) moreHint = "…还有 $hidden 项，去课表看"
        }
    }

    return OverviewCardUi.Timeline(
        headline = headline,
        hint = when {
            // 空闲但今天还有未结束的考试：别让提示只指向「下次上课」，考试就在今天
            free && remainingTodayExams.isNotEmpty() -> "今天还有 ${remainingTodayExams.size} 场考试"
            // 下一次安排是考试日（那天没课）：把考试名和时间放在提示里
            free && nextLessons.isEmpty() && nextExams.isNotEmpty() -> {
                val exam = nextExams.minByOrNull { it.startMinute }!!
                "${exam.course} · ${shortDayLabel(LocalDate.parse(exam.date), today)} ${exam.startTime}"
            }
            free -> nextHint(nextDay, today)
            else -> headline.detail
        },
        colorIndex = colorIndex,
        hasOngoing = hasOngoing,
        panelTitle = panelTitle,
        panelMeta = panelMeta,
        nodes = nodes,
        moreHint = moreHint,
        axisNowMinute = if (showToday) nowMinute else null,
    )
}

/**
 * 今天的时间轴：课程与考试按开始时间混排，空闲时在正确的时刻插一行「现在」。
 *
 * 正在进行的课/考试自己承载「此刻」，不再额外插一行 —— 否则会读成
 * 「这节已经下课了、现在是课间」，把最要紧的事实说反。
 */
private fun todayNodes(
    lessons: List<Lesson>,
    exams: List<Exam>,
    now: Int,
): List<TimelineNodeUi> {
    val events = buildList {
        timelineOf(lessons, now).forEach { entry ->
            val lesson = entry.lesson
            val pill = when (entry.phase) {
                LessonPhase.Ongoing -> "上课中"
                LessonPhase.Done -> "已结束"
                LessonPhase.Upcoming -> deltaLabel(lesson.startMinute, now)
            }
            add(
                lesson.toNode(
                    phase = entry.phase,
                    pill = pill,
                    footer = if (entry.phase == LessonPhase.Ongoing) "现在 ${clockLabel(now)}" else null,
                ),
            )
        }
        exams.forEach { add(it.toNode(now)) }
    }.sortedBy { it.startMinute }

    if (events.any { it.phase == LessonPhase.Ongoing }) return events

    val free = events.none { now in it.startMinute..it.endMinute }
    val nowNode = TimelineNodeUi.Now(clock = clockLabel(now), free = free, atMinute = now)
    val out = ArrayList<TimelineNodeUi>(events.size + 1)
    var placed = false
    events.forEach { event ->
        if (!placed && now < event.startMinute) {
            out.add(nowNode)
            placed = true
        }
        out.add(event)
    }
    if (!placed) out.add(nowNode)
    return out
}

/** 展开区最多铺几项（课 + 考试）。 */
private const val NEXT_PANEL_LIMIT = 6

private fun Lesson.toNode(
    phase: LessonPhase,
    pill: String?,
    footer: String?,
): TimelineNodeUi.Lesson = TimelineNodeUi.Lesson(
    startTime = startTime,
    endTime = endTime,
    startMinute = startMinute,
    endMinute = endMinute,
    course = course,
    sectionLabel = sectionLabel,
    place = place,
    phase = phase,
    colorIndex = CourseColor.indexOf(course),
    pill = pill.orEmpty(),
    footer = footer,
)

/** 当天的一门考试：用警示色与斜纹画，不和课程混在一起。 */
private fun Exam.toNode(now: Int, upcomingOnly: Boolean = false): TimelineNodeUi.Lesson {
    val phase = when {
        upcomingOnly -> LessonPhase.Upcoming
        now > endMinute -> LessonPhase.Done
        now >= startMinute -> LessonPhase.Ongoing
        else -> LessonPhase.Upcoming
    }
    return TimelineNodeUi.Lesson(
        startTime = startTime,
        endTime = endTime,
        startMinute = startMinute,
        endMinute = endMinute,
        course = "考试 · $course",
        sectionLabel = note,
        place = listOf(place, seat).filter { it.isNotBlank() }.joinToString(" · "),
        phase = phase,
        colorIndex = 0,
        pill = when {
            upcomingOnly -> ""
            phase == LessonPhase.Ongoing -> "考试中"
            phase == LessonPhase.Done -> "已结束"
            else -> deltaLabel(startMinute, now)
        },
        footer = if (!upcomingOnly && phase == LessonPhase.Ongoing) "现在 ${clockLabel(now)}" else null,
        isExam = true,
    )
}

// ---------------------------------------------------------------------------
// 校园卡
// ---------------------------------------------------------------------------

private fun buildBalance(
    card: com.luolit.app.model.CardUiState,
): OverviewCardUi.Balance {
    return OverviewCardUi.Balance(
        balance = card.balance,
        // 半宽卡按「姓名 / 卡号」两行排；姓名空时才说「未绑定」。院系不再占位
        holder = card.name,
        detail = card.cardNo,
        staleLabel = card.at.takeIf { it > 0L }?.let { staleOf(it) }.orEmpty(),
        busy = card.busy,
        // 只有「登录态已失效（!bound）且伴随错误」才算登录已失效；
        // 网络超时或自动重登冷却（bound 仍为 true）不要把整张卡标红成「登录已失效」
        failed = !card.bound && card.error != null && card.hasBalance,
        // 会话失效时不显示充值按钮：点了也只会弹「请重新登录」，
        // 那等于在错误的地方放一个假按钮
        canRecharge = card.canRecharge && card.bound,
        recharging = card.recharging,
        trades = card.trades,
        tradesAt = card.tradesAt,
        tradesDays = card.tradesDays,
        tradesBusy = card.tradesBusy,
        tradesError = card.tradesError,
        cardStatus = card.cardStatus,
        statusBusy = card.statusBusy,
        statusError = card.statusError,
    )
}

// ---------------------------------------------------------------------------
// 电费
// ---------------------------------------------------------------------------

private fun buildPower(
    power: com.luolit.app.model.PowerUiState,
): OverviewCardUi.Power {
    // 「子衿学生公寓 子衿楼-222」：楼栋和房间号来自电费接口，两个都可能缺一个
    val room = listOf(power.building, power.room)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" ")
    val forecast = when {
        // 卡片只显示结论：括号里的日均用量是报表语言，不该挤在概览卡上
        power.forecastText.isNotBlank() -> power.forecastText.substringBefore("（").trim()
        power.daysLeft != null -> "预计还能用 ${power.daysLeft} 天"
        else -> ""
    }
    return OverviewCardUi.Power(
        room = room,
        kwh = power.kwh,
        money = power.money,
        forecast = forecast,
        staleLabel = power.at.takeIf { it > 0L }?.let { staleOf(it) }.orEmpty(),
        busy = power.busy,
        // 与余额卡同理：会话失效时不给按钮，否则点下去必然失败
        canRecharge = power.canRecharge && power.error == null,
        recharging = power.recharging,
        usage = power.recentUsage
            .map { OverviewCardUi.PowerUsagePointUi(it.date, it.kwh) }
            .sortedBy { it.date },
    )
}

// ---------------------------------------------------------------------------
// 澡堂
// ---------------------------------------------------------------------------

private fun buildBath(
    bath: com.luolit.app.model.BathUiState,
    today: LocalDate,
    nowMinute: Int,
): OverviewCardUi.Bath {
    val order = bath.activeOrder
    val orderDay = order?.orderDate?.trim()?.take(10)?.let {
        runCatching { LocalDate.parse(it) }.getOrNull()
    }
    val crossDay = orderDay != null && orderDay != today
    // 时段是「14:00-14:30」这种写法，展示时换成 en dash；拆不开就原样给
    val rawRange = order?.let { "${it.beginTime}–${it.endTime}" }.orEmpty()
    val range = if (orderDay != null && orderDay != today) {
        val dayText = if (orderDay == today.minusDays(1)) "昨天" else orderDay.mdLabel()
        listOf(dayText, rawRange).filter { it.isNotBlank() }.joinToString(" · ")
    } else {
        rawRange
    }
    val remaining = if (crossDay) {
        ""
    } else {
        order?.let { leftMinutesOf(it.beginTime, it.endTime, nowMinute) }?.let { left ->
            when {
                left <= 0 -> ""
                left >= 60 -> "还剩 ${left / 60} 小时 ${left % 60} 分"
                else -> "还剩 $left 分钟"
            }
        }.orEmpty()
    }
    val place = listOf(order?.bathroomName.orEmpty(), order?.bathroomCode.orEmpty())
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(" · ")
    return OverviewCardUi.Bath(
        code = order?.verificationCode.orEmpty(),
        place = place,
        timeRange = range,
        remaining = remaining,
        freeTerminals = bath.freeTerminals,
    )
}

/**
 * 订单还剩多少分钟。
 *
 * 用「结束时刻 - 现在」而不是「开始时刻 + 时长」：教务给的时段就是绝对的钟点，
 * 而且手机跨过零点、订单跨到第二天时，绝对钟点仍然算得对。
 * 不能用 `Lesson.minutesOf` 判 `<= 0`：`00:00` 的分钟数就是 `0`，全天预约会被误判成脏数据。
 */
private fun leftMinutesOf(begin: String, end: String, nowMinute: Int): Int? {
    val from = parseStrictMinute(begin) ?: return null
    val to = parseStrictMinute(end) ?: return null
    // 跨零点：结束时刻比开始小时说明过了一天
    val endAbs = if (to < from) to + 24 * 60 else to
    return (endAbs - nowMinute).coerceAtLeast(0)
}

private fun parseStrictMinute(hhmm: String): Int? {
    val parts = hhmm.trim().split(':')
    if (parts.size < 2) return null
    val h = parts[0].trim().toIntOrNull() ?: return null
    val m = parts[1].trim().toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    return h * 60 + m
}

// ---------------------------------------------------------------------------
// 查寝
// ---------------------------------------------------------------------------

private fun buildCheckin(checkin: com.luolit.app.model.CheckinUiState): OverviewCardUi.Checkin {
    val distance = checkin.distanceMeters?.let { meters ->
        val name = checkin.nearestName.ifBlank { "签到点" }
        "距 $name $meters 米"
    }.orEmpty()
    return OverviewCardUi.Checkin(
        statusText = checkin.statusText.ifBlank { if (checkin.hasQd || checkin.isZcgs) "已签到" else "今天还没签到" },
        signed = checkin.hasQd || checkin.isZcgs,
        signedAt = checkin.qdsj,
        distance = distance,
    )
}

// ---------------------------------------------------------------------------
// 考试倒计时
// ---------------------------------------------------------------------------

private fun buildExams(
    exams: List<ExamCountdown>,
    today: LocalDate,
    nowMinute: Int,
): OverviewCardUi.Exams {
    val first = exams.first()
    return OverviewCardUi.Exams(
        next = first.toExamUi(today, nowMinute),
        rest = exams.drop(1).map { it.toExamUi(today, nowMinute) },
    )
}

private fun buildHomeworkCard(pending: List<ChaoxingHomework>): OverviewCardUi.Homework {
    val mapped = pending.take(3).map { item ->
        val mins = item.remainMinutes
        val noDeadline = !item.hasDeadline
        val (big, unit) = when {
            noDeadline -> "—" to "未设期限"
            mins >= 24 * 60 -> "${mins / (24 * 60)}" to "天"
            mins >= 60 -> "${mins / 60}" to "小时"
            else -> "$mins" to "分钟"
        }
        HomeworkCountdownUi(
            name = item.name,
            course = item.course,
            big = big,
            unit = unit,
            shortLabel = item.pillText,
            urgent = item.isUrgent,
            warn = !noDeadline && !item.isUrgent && mins <= 3 * 24 * 60,
        )
    }
    return OverviewCardUi.Homework(
        next = mapped.first(),
        rest = mapped.drop(1),
        totalCount = pending.size,
        urgentCount = pending.count { it.isUrgent },
    )
}

private fun ExamCountdown.toExamUi(today: LocalDate, nowMinute: Int): ExamCountdownUi {
    val exam = this.exam
    val running = running(nowMinute)
    // 大数字：进行中说「进行中」，今天就考说「今天」，其余给天数
    val big = when {
        running -> "进行中"
        daysAhead == 0 -> "今天"
        else -> daysAhead.toString()
    }
    val unit = if (!running && daysAhead > 0) "天后" else ""
    val shortLabel = when {
        running -> "进行中"
        daysAhead == 0 -> "今天"
        daysAhead == 1 -> "明天"
        else -> "$daysAhead 天后"
    }
    return ExamCountdownUi(
        course = exam.course,
        schedule = examScheduleOf(exam),
        place = examPlaceOf(exam),
        note = exam.note,
        big = big,
        unit = unit,
        shortLabel = shortLabel,
        running = running,
    )
}

/** 「11月17日 周二 · 09:00–11:00」：用周几而不是相对说法，考期跨周时才看得准。 */
private fun examScheduleOf(exam: Exam): String {
    val date = try {
        LocalDate.parse(exam.date)
    } catch (e: DateTimeParseException) {
        null
    }
    val day = if (date == null) {
        exam.date.ifBlank { "日期未定" }
    } else {
        "${date.mdLabel()} ${weekdayLabelOfIso(date.dayOfWeek.value)}"
    }
    val span = if (exam.endTime.isBlank()) exam.startTime else "${exam.startTime}–${exam.endTime}"
    return if (span.isBlank()) day else "$day · $span"
}

/** 考场行：有座位号就带上，没有就只说地点，都没有说「待定」。 */
private fun examPlaceOf(exam: Exam): String =
    listOf(exam.place, exam.seat).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "考场待定" }

// ---------------------------------------------------------------------------
// 这一周
// ---------------------------------------------------------------------------

/**
 * 4 个大节的划分。
 *
 * 按**节次区间**而不是时间：午休边界因校区而异（有的 11:40 下课、有的 12:10），
 * 但「第 1-2 节是上午前段」在所有课表里都一样。
 * 最后一格 `7..12` 收得宽，因为晚课可能排到第 11、12 节。
 */
private val SLOT_RANGES = listOf(1..2, 3..4, 5..6, 7..12)

private fun buildThisWeek(week: Week, today: LocalDate): OverviewCardUi.ThisWeek {
    val todayIso = today.toString()
    val from = runCatching { LocalDate.parse(week.monday).mdLabel() }.getOrDefault(week.monday)
    val to = runCatching { LocalDate.parse(week.sunday).mdLabel() }.getOrDefault(week.sunday)
    val days = (0..6).map { offset ->
        // 用 week.monday 推算日期，而不是依赖 week.days 一定给满 7 天：
        // 教务偶尔少给一天，网格就塌成 6 列
        val date = runCatching { LocalDate.parse(week.monday).plusDays(offset.toLong()) }.getOrNull()
        val iso = date?.toString().orEmpty()
        val dayLessons = week.lessonsOn(iso)
        WeekDayUi(
            weekdayChar = weekdayCharOf(offset),
            isToday = iso == todayIso,
            slots = SLOT_RANGES.map { range ->
                val hits = dayLessons.filter { it.startSection in range }
                WeekSlotUi(
                    count = hits.size,
                    colorIndex = hits.firstOrNull()?.let { CourseColor.indexOf(it.course) } ?: 0,
                    // 一格只放一个色块时色块本身就说明「有课」，再叠字会糊；
                    // 一格挤了两门以上才需要首字来区分
                    initial = if (hits.size > 1) hits.first().course.take(1) else "",
                )
            },
        )
    }
    return OverviewCardUi.ThisWeek(range = "$from – $to", days = days)
}

/** 网格表头的单字：「一」…「日」。 */
private fun weekdayCharOf(index: Int): String = WEEKDAY_CHARS.getOrElse(index) { "" }

private val WEEKDAY_CHARS = listOf("一", "二", "三", "四", "五", "六", "日")

// ---------------------------------------------------------------------------
// 时刻
// ---------------------------------------------------------------------------

/**
 * 时间戳 → 「上次读到…」里的那个时刻。
 *
 * **始终带日期**。曾经同一天只给钟点，结果「上次读到 2:16」在今天下午看到时
 * 分不清是今天凌晨还是更早 —— 这行字存在的意义正是说明数据有多旧，日期不是噪音。
 */
private fun staleOf(millis: Long): String {
    val time = try {
        LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
    } catch (e: Exception) {
        return ""
    }
    val clock = "%d:%02d".format(time.hour, time.minute)
    return "上次读到 ${time.monthValue}月${time.dayOfMonth}日 $clock"
}