package com.openlit.litkoi.feature.overview

import com.openlit.litkoi.core.data.chaoxing.ChaoxingHomework
import com.openlit.litkoi.core.data.chaoxing.ChaoxingService
import com.openlit.litkoi.core.model.CourseColor
import com.openlit.litkoi.core.model.Exam
import com.openlit.litkoi.core.model.Lesson
import com.openlit.litkoi.core.model.ScheduleWeeks
import com.openlit.litkoi.core.model.Snapshot
import com.openlit.litkoi.core.model.TermCode
import com.openlit.litkoi.core.model.Week
import com.openlit.litkoi.model.RefreshMark
import com.openlit.litkoi.core.model.mdLabel
import com.openlit.litkoi.core.model.weekdayLabelOfIso
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

//时间全部从参数进来（today / nowMinute / nowMillis），否则「正在上课」「还剩多久」 「上次读到几点」这三类东西在单测里根本断言不了。
//唯一的例外是课程状态卡：只要有快照它就永远有话可说（哪怕「今天没有课」），所以有快照时它总是渲染。
fun overviewUiStateOf(
    snapshot: Snapshot?,
    layout: OverviewLayout,
    nameMode: com.openlit.litkoi.model.NameMode,
    nickname: String,
    card: com.openlit.litkoi.model.CardUiState,
    power: com.openlit.litkoi.model.PowerUiState,
    bath: com.openlit.litkoi.model.BathUiState,
    checkin: com.openlit.litkoi.model.CheckinUiState,
    attendance: com.openlit.litkoi.model.AttendanceUiState = com.openlit.litkoi.model.AttendanceUiState(),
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
    val weeks = ScheduleWeeks.pad(data?.weeks.orEmpty())
    val todayIso = today.toString()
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
        attendance = attendance,
        manualExams = manualExams,
        homeworks = homeworks,
        ignoredHomeworkIds = ignoredHomeworkIds,
        today = today,
        nowMinute = nowMinute,
        nowMillis = nowMillis,
    )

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

private fun refreshNoticeOf(mark: RefreshMark, reason: String?): RefreshNotice? {
    val text = reason?.trim().orEmpty().ifBlank { null }
    return when (mark) {
        RefreshMark.None -> null
        RefreshMark.Ok -> RefreshNotice("已更新", null, RefreshNotice.Tone.Ok)
        RefreshMark.Notice -> RefreshNotice(
            "没有更新",
            text ?: "没有可用账户",
            RefreshNotice.Tone.Notice,
        )
        //一半成功：标题不能写「刷新失败」（课表确实是新的），也不能写「已更新」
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

private fun buildCards(
    weeks: List<Week>,
    lessons: List<Lesson>,
    week: Week?,
    snapshot: Snapshot?,
    card: com.openlit.litkoi.model.CardUiState,
    power: com.openlit.litkoi.model.PowerUiState,
    bath: com.openlit.litkoi.model.BathUiState,
    checkin: com.openlit.litkoi.model.CheckinUiState,
    attendance: com.openlit.litkoi.model.AttendanceUiState,
    manualExams: List<Exam>,
    homeworks: List<ChaoxingHomework>,
    ignoredHomeworkIds: Set<String>,
    today: LocalDate,
    nowMinute: Int,
    nowMillis: Long,
): List<OverviewCardUi> {
    val out = ArrayList<OverviewCardUi>(OverviewSection.entries.size)
    val allExams = com.openlit.litkoi.core.data.jw.ManualExam.merge(
        snapshot?.data?.exams.orEmpty(),
        manualExams,
    )
    val todayIso = today.toString()

    if (snapshot != null) {
        out += buildTimeline(
            lessons = lessons,
            weeks = weeks,
            allExams = allExams,
            today = today,
            nowMinute = nowMinute,
        )
    }

    if (card.bound || card.hasBalance) {
        out += buildBalance(card = card)
    }

    if (power.hasData) {
        out += buildPower(power = power)
    }

    //没订单时这张卡只能说「去预约」，那是澡堂页的事
    bath.activeOrder?.let {
        out += buildBath(bath = bath, today = today, nowMinute = nowMinute)
    }

    if ((checkin.bound && checkin.loaded) || (attendance.bound && attendance.loaded)) {
        out += buildCheckin(checkin, attendance)
    }

    val exams = upcomingExams(
        exams = allExams,
        today = today,
        now = nowMinute,
    )
    if (exams.isNotEmpty()) {
        out += buildExams(exams = exams, today = today, nowMinute = nowMinute)
    }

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

    semesterProgress(weeks, snapshot?.data?.currentWeek ?: 0, today)?.let { progress ->
        out += OverviewCardUi.Semester(
            progress = progress,
            shortTerm = shortTermLabel(snapshot?.data?.term?.label.orEmpty()),
            loads = weekLoads(weeks),
        )
    }

    if (week != null) {
        out += buildThisWeek(week = week, today = today)
    }

    return out
}


private fun buildTimeline(
    lessons: List<Lesson>,
    weeks: List<Week>,
    allExams: List<Exam>,
    today: LocalDate,
    nowMinute: Int,
): OverviewCardUi.Timeline {
    val headline = headlineOf(lessons, nowMinute)
    val free = headline.tone != 0
    val todayIso = today.toString()
    val todayExams = allExams.filter {
        it.date == todayIso && it.startTime.isNotBlank() && it.endTime.isNotBlank()
    }
    val remainingTodayExams = todayExams.filter { it.endMinute > nowMinute }
    val futureExams = allExams.filter {
        it.date > todayIso && it.startTime.isNotBlank() && it.endTime.isNotBlank()
    }
    val showToday = !free || remainingTodayExams.isNotEmpty()
    val nextDay = if (!showToday) nextClassDay(weeks, today, nowMinute) else null
    //只有考试、没有课的日子也要能成为「下次安排」，否则手动加的明天考试会消失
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
            free && remainingTodayExams.isNotEmpty() -> "今天还有 ${remainingTodayExams.size} 场考试"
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

//正在进行的课/考试自己承载「此刻」，不再额外插一行，否则会读成 「这节已经下课了、现在是课间」，把最要紧的事实说反。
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


private fun buildBalance(
    card: com.openlit.litkoi.model.CardUiState,
): OverviewCardUi.Balance {
    return OverviewCardUi.Balance(
        balance = card.balance,
        holder = card.name,
        detail = card.cardNo,
        staleLabel = card.at.takeIf { it > 0L }?.let { staleOf(it) }.orEmpty(),
        busy = card.busy,
        //网络超时或自动重登冷却（bound 仍为 true）不要把整张卡标红成「登录已失效」
        failed = !card.bound && card.error != null && card.hasBalance,
        //那等于在错误的地方放一个假按钮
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


private fun buildPower(
    power: com.openlit.litkoi.model.PowerUiState,
): OverviewCardUi.Power {
    val room = listOf(power.building, power.room)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" ")
    val forecast = when {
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
        canRecharge = power.canRecharge && power.error == null,
        recharging = power.recharging,
        usage = power.recentUsage
            .map { OverviewCardUi.PowerUsagePointUi(it.date, it.kwh) }
            .sortedBy { it.date },
    )
}


private fun buildBath(
    bath: com.openlit.litkoi.model.BathUiState,
    today: LocalDate,
    nowMinute: Int,
): OverviewCardUi.Bath {
    val order = bath.activeOrder
    val orderDay = order?.orderDate?.trim()?.take(10)?.let {
        runCatching { LocalDate.parse(it) }.getOrNull()
    }
    val crossDay = orderDay != null && orderDay != today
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

//不能用 Lesson.minutesOf 判 <= 0：00:00 的分钟数就是 0，全天预约会被误判成脏数据。
private fun leftMinutesOf(begin: String, end: String, nowMinute: Int): Int? {
    val from = parseStrictMinute(begin) ?: return null
    val to = parseStrictMinute(end) ?: return null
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


private fun buildCheckin(
    checkin: com.openlit.litkoi.model.CheckinUiState,
    attendance: com.openlit.litkoi.model.AttendanceUiState,
): OverviewCardUi.Checkin {
    val distance = checkin.distanceMeters?.let { meters ->
        val name = checkin.nearestName.ifBlank { "签到点" }
        "距 $name $meters 米"
    }.orEmpty()
    val attendanceText = if (attendance.bound && attendance.loaded) {
        when {
            attendance.tasks.isEmpty() -> "今日无任务"
            attendance.tasks.any { it.canSign } -> "待签到"
            attendance.tasks.all { it.signed || !it.todayNeeded || it.finished || it.blockedByLeave } ->
                if (attendance.tasks.any { it.signed }) "已签到" else "无需签到"
            attendance.tasks.any { it.signed } -> "部分已签"
            else -> attendance.tasks.first().let { task ->
                when {
                    task.finished -> "任务已结束"
                    task.signed -> "已签到"
                    !task.todayNeeded -> "今日无需签到"
                    !task.inWindow -> "未到时段"
                    else -> "待签到"
                }
            }
        }
    } else {
        ""
    }
    val attendanceAt = attendance.tasks.firstOrNull { it.signed }?.signedAt.orEmpty()
    return OverviewCardUi.Checkin(
        statusText = if (checkin.bound && checkin.loaded) {
            checkin.statusText.ifBlank { if (checkin.hasQd || checkin.isZcgs) "已签到" else "今天还没签到" }
        } else {
            ""
        },
        signed = checkin.bound && checkin.loaded && (checkin.hasQd || checkin.isZcgs),
        signedAt = checkin.qdsj,
        distance = distance,
        attendanceStatusText = attendanceText,
        attendanceSigned = attendance.tasks.any { it.signed },
        attendanceAt = attendanceAt,
    )
}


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

private fun examPlaceOf(exam: Exam): String =
    listOf(exam.place, exam.seat).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "考场待定" }


private val SLOT_RANGES = listOf(1..2, 3..4, 5..6, 7..12)

private fun buildThisWeek(week: Week, today: LocalDate): OverviewCardUi.ThisWeek {
    val todayIso = today.toString()
    val from = runCatching { LocalDate.parse(week.monday).mdLabel() }.getOrDefault(week.monday)
    val to = runCatching { LocalDate.parse(week.sunday).mdLabel() }.getOrDefault(week.sunday)
    val days = (0..6).map { offset ->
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
                    initial = if (hits.size > 1) hits.first().course.take(1) else "",
                )
            },
        )
    }
    return OverviewCardUi.ThisWeek(range = "$from – $to", days = days)
}

private fun weekdayCharOf(index: Int): String = WEEKDAY_CHARS.getOrElse(index) { "" }

private val WEEKDAY_CHARS = listOf("一", "二", "三", "四", "五", "六", "日")


private fun staleOf(millis: Long): String {
    val time = try {
        LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
    } catch (e: Exception) {
        return ""
    }
    val clock = "%d:%02d".format(time.hour, time.minute)
    return "上次读到 ${time.monthValue}月${time.dayOfMonth}日 $clock"
}